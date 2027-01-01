package jp.nuits.echomuse.ui

import android.Manifest
import jp.nuits.echomuse.R
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ImageSpan
import android.text.style.ForegroundColorSpan
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import jp.nuits.echomuse.service.ChatAction
import jp.nuits.echomuse.service.ChatTargets
import jp.nuits.muse.protocol.CommandFailure
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import jp.nuits.echomuse.service.CallPhase
import jp.nuits.echomuse.service.CommandPermissions
import jp.nuits.echomuse.service.EchoMuseRuntime
import jp.nuits.echomuse.service.LocalCommandStatus
import jp.nuits.echomuse.service.EchoMuseService
import jp.nuits.echomuse.service.EchoMuseUiState
import jp.nuits.echomuse.service.ErrorSeverity
import jp.nuits.echomuse.service.MediaAccessService
import jp.nuits.echomuse.service.ScreenStage
import jp.nuits.echomuse.service.HomePowerInfo
import jp.nuits.echomuse.service.SpotifyNowPlaying
import jp.nuits.echomuse.service.LrclibLyricsClient
import jp.nuits.echomuse.service.LrclibResult
import jp.nuits.echomuse.service.LyricsDbClient
import jp.nuits.echomuse.service.LyricsDbResult
import jp.nuits.echomuse.service.formatWatts
import jp.nuits.echomuse.service.WeatherIcon
import jp.nuits.echomuse.service.WeatherInfo
import jp.nuits.echomuse.service.weatherIconFor
import jp.nuits.echomuse.service.WakeTest
import jp.nuits.muse.protocol.AvatarAssets
import jp.nuits.muse.protocol.GadgetStateStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

class PerimeterFrameView(context: android.content.Context) : View(context) {
    enum class SignalMode {
        OFF,
        CONNECTING,
        LISTENING,
        THINKING,
        SPEAKING,
        WARNING,
        ERROR,
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val strokeWidthPx = dp(9f)
    private var mode: SignalMode = SignalMode.OFF
    private var dimFactor: Float = 1f
    private var countdownEnd = 0L
    private val border = Path()
    private val remainingBorder = Path()
    private val measure = PathMeasure()
    private var phaseStartMs = System.currentTimeMillis()

    fun setCountdown(seconds: Int) {
        if (seconds == 0 && countdownEnd == 0L) return
        if (seconds > 0 && countdownEnd != 0L) return
        countdownEnd = if (seconds == 0) 0L else android.os.SystemClock.uptimeMillis() + seconds * 1000L
        invalidate()
    }

    fun setSignal(newMode: SignalMode, nightDim: Boolean) {
        val changed = mode != newMode || dimFactor != (if (nightDim) 0.55f else 1f)
        mode = newMode
        dimFactor = if (nightDim) 0.55f else 1f
        if (changed) {
            phaseStartMs = System.currentTimeMillis()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mode == SignalMode.OFF) return

        val now = System.currentTimeMillis()
        val t = (now - phaseStartMs) / 1000.0
        val half = strokeWidthPx / 2f
        rect.set(half, half, width - half, height - half)

        val baseColor = when (mode) {
            SignalMode.OFF -> return
            SignalMode.CONNECTING -> 0xFF38BDF8.toInt()
            SignalMode.LISTENING -> 0xFF00D4FF.toInt()
            SignalMode.THINKING -> 0xFFA78BFA.toInt()
            SignalMode.SPEAKING -> 0xFF34D399.toInt()
            SignalMode.WARNING -> 0xFFF59E0B.toInt()
            SignalMode.ERROR -> 0xFFEF4444.toInt()
        }

        val pulse = when (mode) {
            SignalMode.CONNECTING -> (0.45 + 0.55 * (0.5 + 0.5 * sin(t * 2 * PI / 1.4))).toFloat()
            SignalMode.SPEAKING -> (0.65 + 0.35 * (0.5 + 0.5 * sin(t * 2 * PI / 0.9))).toFloat()
            SignalMode.THINKING -> 0.55f
            else -> 0.95f
        }
        val alpha = (255 * pulse * dimFactor).toInt().coerceIn(40, 255)
        strokePaint.strokeWidth = strokeWidthPx
        strokePaint.color = (baseColor and 0x00FFFFFF) or (alpha shl 24)
        if (countdownEnd != 0L && mode == SignalMode.LISTENING) {
            val fraction = ((countdownEnd - android.os.SystemClock.uptimeMillis()) / 5000f).coerceIn(0f, 1f)
            border.rewind()
            border.addRoundRect(rect, dp(10f), dp(10f), Path.Direction.CW)
            measure.setPath(border, true)
            remainingBorder.rewind()
            measure.getSegment(0f, measure.length * fraction, remainingBorder, true)
            strokePaint.color = 0x40FFD38A
            canvas.drawPath(border, strokePaint)
            strokePaint.color = 0xFFFFD38A.toInt()
            canvas.drawPath(remainingBorder, strokePaint)
            if (fraction > 0f) postInvalidateDelayed(33L)
            return
        }
        canvas.drawRoundRect(rect, dp(10f), dp(10f), strokePaint)

        if (mode == SignalMode.THINKING) {
            val cycle = ((t % 1.2) / 1.2).toFloat()
            val pos = if (cycle < 0.5f) cycle * 2f else (1f - cycle) * 2f
            val bandW = width * 0.28f
            val left = pos * (width - bandW)
            sweepPaint.color = (0xFFC4B5FD.toInt() and 0x00FFFFFF) or ((240 * dimFactor).toInt() shl 24)
            canvas.drawRoundRect(left, 0f, left + bandW, strokeWidthPx * 1.15f, dp(4f), dp(4f), sweepPaint)
        }

        if (mode == SignalMode.CONNECTING || mode == SignalMode.THINKING || mode == SignalMode.SPEAKING) {
            postInvalidateDelayed(33L)
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

class StageVisualizerView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var phase: CallPhase = CallPhase.LISTENING
    private var smoothedLevel = 0.15f

    fun updateState(callPhase: CallPhase, micRms: Int) {
        phase = callPhase
        val norm = (micRms / 1800f).coerceIn(0.08f, 1.0f)
        smoothedLevel = smoothedLevel * 0.55f + norm * 0.45f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val t = System.currentTimeMillis() / 1000.0

        when (phase) {
            CallPhase.LISTENING -> {
                paint.color = Color.WHITE
                val barW = dp(9f)
                val gap = dp(9f)
                val maxH = dp(112f).coerceAtMost(height * 0.78f)
                val minH = dp(22f)
                val weights = floatArrayOf(0.55f, 0.85f, 1.0f, 0.82f, 0.52f)
                val totalW = weights.size * barW + (weights.size - 1) * gap
                var x = cx - totalW / 2f
                for (i in weights.indices) {
                    val wave = (0.85 + 0.15 * sin(t * 7.0 + i * 0.9)).toFloat()
                    val h = (minH + (maxH - minH) * smoothedLevel * weights[i] * wave).coerceIn(minH, maxH)
                    canvas.drawRoundRect(x, cy - h / 2f, x + barW, cy + h / 2f, barW / 2f, barW / 2f, paint)
                    x += barW + gap
                }
                postInvalidateDelayed(40L)
            }
            CallPhase.THINKING -> {
                val r = dp(12f)
                val gap = dp(34f)
                for (i in -1..1) {
                    val pulse = (0.35 + 0.65 * (0.5 + 0.5 * sin(t * 5.0 - i * 0.85))).toFloat()
                    val alpha = (255 * pulse).toInt().coerceIn(60, 255)
                    paint.color = (0xFFA78BFA.toInt() and 0x00FFFFFF) or (alpha shl 24)
                    val radius = r * (0.8f + 0.3f * pulse)
                    canvas.drawCircle(cx + i * gap, cy, radius, paint)
                }
                postInvalidateDelayed(40L)
            }
            else -> {
                val r = dp(24f)
                val pulse = (0.45 + 0.55 * (0.5 + 0.5 * sin(t * 4.0))).toFloat()
                paint.color = (0xFF38BDF8.toInt() and 0x00FFFFFF) or ((220 * pulse).toInt() shl 24)
                canvas.drawCircle(cx, cy, r * (0.85f + 0.2f * pulse), paint)
                postInvalidateDelayed(40L)
            }
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

class MainActivity : Activity() {
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clockJob: Job? = null

    private lateinit var rootFrame: FrameLayout
    private var commandBanner: TextView? = null
    private lateinit var perimeterView: PerimeterFrameView
    private lateinit var dimScrimView: View

    private lateinit var standbyContainer: FrameLayout
    private lateinit var suspendedPanel: FrameLayout
    private lateinit var callContainer: FrameLayout
    private lateinit var setupContainer: FrameLayout
    private lateinit var settingsOverlay: FrameLayout
    private lateinit var settingsList: FrameLayout

    private lateinit var micState: TextView
    private lateinit var talk: TextView
    private var renderedTalkAction: String? = null
    private lateinit var walk: StandbyMotion
    private lateinit var clockTextView: TextView
    private lateinit var dateTextView: TextView
    private var latestWeather: WeatherInfo? = null
    private var standbyDateRenderKey: String? = null
    private var slideshowDateRenderKey: String? = null
    private lateinit var pinnedNoticeView: TextView
    private lateinit var standbyClockContainer: FrameLayout
    private lateinit var spotifyCard: FrameLayout
    private lateinit var spotifyArtView: ImageView
    private lateinit var spotifyTitleView: TextView
    private lateinit var spotifyArtistView: TextView
    private lateinit var spotifyTimeView: TextView
    private lateinit var spotifyProgressFill: View
    private lateinit var spotifyDotView: View
    private lateinit var spotifyPrevBtn: TextView
    private lateinit var spotifyPlayBtn: TextView
    private lateinit var spotifyNextBtn: TextView
    private var spotifyControlsPlaying: Boolean? = null
    private var spotifyCompactApplied: Boolean? = null
    private var spotifyArtUrl: String? = null
    private var spotifyArtBitmap: Bitmap? = null
    private val spotifyArtExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var powerCard: FrameLayout
    private lateinit var powerWindowsView: TextView
    private lateinit var powerSteamView: TextView
    private lateinit var powerUbuntuView: TextView
    private lateinit var powerPs5View: TextView
    private lateinit var standbyNightBtn: TextView
    private lateinit var standbySlideshowBtn: TextView
    private lateinit var slideshowContainer: FrameLayout
    private lateinit var slideshowBgA: ImageView
    private lateinit var slideshowBgB: ImageView
    private lateinit var slideshowClockView: TextView
    private lateinit var slideshowDateView: TextView
    private lateinit var spotifyModeContainer: FrameLayout
    private lateinit var spotifyModeArt: ImageView
    private lateinit var spotifyModeBackdrop: ImageView
    private lateinit var spotifyModeTitle: TextView
    private lateinit var spotifyModeArtist: TextView
    private lateinit var spotifyModeTime: TextView
    private lateinit var spotifyModeFill: View
    private lateinit var spotifyModePlay: TextView
    private lateinit var lyricsToggle: TextView
    private lateinit var wordSyncToggle: TextView
    private var wordSyncEnabled = true
    private lateinit var lyricsScroll: ScrollView
    private lateinit var lyricsList: LinearLayout
    private lateinit var lyricsCreditView: TextView
    private var lyricsMessage: String? = null
    private var geniusFallbackTrack: SpotifyNowPlaying? = null
    private var spotifyMode = false
    private var spotifyModeLyricsLayout: Boolean? = null
    private var lyricsEnabled = true
    private var lyricsItemId: String? = null
    private var lyricsJob: Job? = null
    private var lyricLines = emptyList<LyricLine>()
    private var lyricViews = emptyList<TextView>()
    private var highlightedLyric = -2
    private var highlightedWord = -2
    private var completedWords = -1
    private var hasWordTiming = false
    private var slideshowMode = false
    private var slideshowFrontIsA = true
    private var slideshowHasPhoto = false
    private var slideshowGeneration = 0
    private var slideshowJob: Job? = null
    private val slideshowDeck = SlideshowDeck()
    private val slideshowExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var slideshowVideoView: TextureView
    private lateinit var slideshowVideoBtn: TextView
    private var slideshowVideoMode = false
    private var wallpaperPlayer: MediaPlayer? = null
    private var wallpaperSurface: Surface? = null
    private var wallpaperGeneration = 0
    private var wallpaperFetchInFlight = false
    private var wallpaperAdvanceJob: Job? = null
    private var wallpaperRetryJob: Job? = null
    private val videoWallpaperDeck = VideoWallpaperDeck()
    private lateinit var standbyPrimaryCard: FrameLayout
    private lateinit var standbyAvatarImage: ImageView
    private lateinit var standbyAvatarVideo: TextureView
    private lateinit var standbyPrimaryTitle: TextView

    private lateinit var callHeaderText: TextView
    private lateinit var callLiveVideoView: TextureView
    private lateinit var callLiveVideoCover: View
    private lateinit var callAvatarImage: ImageView
    private lateinit var stageVisualizer: StageVisualizerView
    private lateinit var captionScrollView: ScrollView
    private lateinit var captionTextView: TextView
    private lateinit var jumpLatestBtn: TextView
    private lateinit var bargeInBtn: TextView
    private lateinit var callName: TextView
    private lateinit var callMode: TextView

    private var loadedStillKey: String? = null
    private var loadedStillBitmap: Bitmap? = null
    private lateinit var callAvatarVideo: TextureView
    private var clipPlayer: MediaPlayer? = null
    private var clipTarget: TextureView? = null
    private var playingClip: File? = null
    private var playingAssets: AvatarAssets? = null
    // Bundled custom avatar (Seia pixel art); overrides the Muse-synced avatar when present.
    private var localAvatar: LocalAvatarAssets.Files? = null
    private var localAvatarAssets: AvatarAssets? = null
    // Standby idle motion rotation, linked to night mode, Spotify playback and time of day.
    private val idleRotator = IdleMotionRotator()
    private val idleRotationHandler = Handler(Looper.getMainLooper())
    private val idleRotationTick = Runnable { onIdleRotationTick() }
    private var pendingClipPlayer: MediaPlayer? = null
    private var pendingClipFile: File? = null
    private var clipSwapGeneration = 0
    private var resumed = false
    private var callLiveSurface: Surface? = null
    private var lastLiveVideoW: Int = 0
    private var lastLiveVideoH: Int = 0

    private lateinit var setupStepHeader: TextView
    private lateinit var setupCloseBtn: TextView
    private lateinit var setupTitle: TextView
    private lateinit var setupStatus: TextView
    private lateinit var setupPrimaryBtn: TextView
    private lateinit var setupSecondaryBtn: TextView
    private lateinit var setupHelpTitle: TextView
    private lateinit var setupHelp: TextView

    private lateinit var tokenStatus: TextView
    private lateinit var pairStatus: TextView
    private lateinit var wakeSwitch: android.widget.Switch
    private lateinit var chatButton: TextView
    private lateinit var chatLabel: TextView
    private var chatDialog: AlertDialog? = null
    private lateinit var callLimitButton: TextView
    private lateinit var modeButtons: List<TextView>
    private lateinit var sensitivityRow: LinearLayout
    private lateinit var sensitivityValue: TextView
    private lateinit var tuning: WakeTuning
    private val presets = mapOf(
        WakeTest.LOW to R.string.settings_sensitivity_low,
        WakeTest.DEFAULT to R.string.settings_sensitivity_default,
        WakeTest.HIGH to R.string.settings_sensitivity_high,
    )

    private var userScrolledUp = false
    private var lastAutoScrollResetJob: Job? = null
    private var lastRenderedTranscript = ""

    companion object {
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private const val REQ_PERMISSIONS = 2001
        private const val SLIDESHOW_INTERVAL_MS = 15_000L
        private const val SLIDESHOW_FADE_MS = 800L
        private const val WALLPAPER_TAG = "EchoMuseWallpaper"
        private const val TAG_IDLE_ROTATION = "EchoMuseIdleMotion"
        private const val TAG_AMBIENT_LIGHT = "EchoMuseAmbientLight"
        private const val WALLPAPER_RETRY_MS = 5_000L
        private const val WALLPAPER_ERROR_RETRY_MS = 2_000L
        private const val SLIDESHOW_TAG = "EchoMuseSlideshow"
        private const val SWIPE_MIN_DISTANCE_PX = 80f
        private const val SWIPE_DEBOUNCE_MS = 300L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureScreenUnlockedAndAwake()
        localAvatar = LocalAvatarAssets.load(this)
        localAvatarAssets = localAvatar?.toAvatarAssets()

        EchoMuseRuntime.initialize(this)
        EchoMuseService.start(this)

        buildLayout()
        applyImmersiveFullscreen()
        window.decorView.post { applyImmersiveFullscreen() }
        requestRuntimePermissionsIfNeeded()

        uiScope.launch {
            EchoMuseRuntime.state.collect { st ->
                renderState(st)
            }
        }
        uiScope.launch {
            while (isActive) {
                val track = EchoMuseRuntime.state.value.spotifyNowPlaying
                if (resumed && spotifyMode && lyricsEnabled && hasWordTiming &&
                    ::spotifyModeContainer.isInitialized && spotifyModeContainer.isShown && track != null) {
                    val elapsed = if (track.isPlaying) (System.currentTimeMillis() - track.updatedAtMs).coerceAtLeast(0L) else 0L
                    updateLyricHighlight((track.progressMs + elapsed).coerceIn(0L, track.durationMs.coerceAtLeast(0L)))
                    delay(if (track.isPlaying) 50L else 250L)
                } else delay(500L)
            }
        }
        clockJob = uiScope.launch {
            while (isActive) {
                updateClockText()
                evaluateAmbientLight()
                refreshStandbyMotionContext()
                updateSpotifyProgress()
                walk.tick(!spotifyMode && standbyContainer.isShown && hasWindowFocus() && settingsOverlay.visibility != View.VISIBLE &&
                    !(slideshowMode && slideshowContainer.isShown),
                    EchoMuseRuntime.state.value.nightDimEnabled)
                delay(1000L)
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        ensureScreenUnlockedAndAwake()
        applyImmersiveFullscreen()
    }

    private fun ensureScreenUnlockedAndAwake() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        startAmbientLightSensing()
        renderState(EchoMuseRuntime.state.value)
        if (slideshowMode) {
            if (slideshowVideoMode) syncWallpaperVideo() else startSlideshowTimer(loadFirst = !slideshowHasPhoto)
        }
        applyImmersiveFullscreen()
        EchoMuseRuntime.refreshPermissions()
        val permissions = EchoMuseRuntime.commandPermissions
        permissions.openSettings = ::openCommandSettings
        val command = permissions.takeOnReturn() ?: return
        uiScope.launch {
            val message = withContext(Dispatchers.IO) {
                command.retry(SystemClock.elapsedRealtime(), this@MainActivity) { name, params, owner ->
                    EchoMuseRuntime.executeDeviceCommand(name, params, owner)
                }
            }
            showCommandResult(message)
        }
    }

    private fun openCommandSettings(command: CommandPermissions.Pending): Boolean {
        val intent = if (command.brightness) {
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(this, MediaAccessService::class.java).flattenToString(),
            )
        }
        return try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun showCommandResult(message: String) {
        commandBanner?.let { rootFrame.removeView(it) }
        val banner = label(message, 23, true).apply {
            setTextColor(ink)
            background = roundedBg(mint, 25f)
            setPadding(24, 12, 24, 12)
            maxWidth = 864
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        commandBanner = banner
        val layout = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        layout.bottomMargin = 32
        rootFrame.addView(banner, layout)
        banner.postDelayed({
            if (commandBanner === banner) {
                rootFrame.removeView(banner)
                commandBanner = null
            }
        }, 5_000L)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::settingsOverlay.isInitialized && settingsOverlay.visibility == View.VISIBLE) {
            if (tuning.visibility == View.VISIBLE) EchoMuseRuntime.endWakeTuning()
            else settingsOverlay.visibility = View.GONE
            return
        }
        val st = EchoMuseRuntime.state.value
        when (st.effectiveStage) {
            ScreenStage.CALL -> {
                EchoMuseRuntime.hangupCall("back_button")
                return
            }
            ScreenStage.SETUP -> {
                if (st.setupOverrideStep != null && st.hasSdkToken && st.isPaired) {
                    EchoMuseRuntime.openSetupStep(null)
                    return
                }
            }
            ScreenStage.STANDBY -> {
                if (spotifyMode) {
                    setSpotifyMode(false)
                    return
                }
                // Ignore Back on STANDBY so the resident display never leaves the screen.
                return
            }
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onPause() {
        stopAmbientLightSensing()
        if (EchoMuseRuntime.state.value.wakeTuning) EchoMuseRuntime.endWakeTuning()
        EchoMuseRuntime.commandPermissions.openSettings = null
        resumed = false
        super.onPause()
        walk.stop()
        stopIdleRotation()
        releaseClip()
        stopSlideshowTimer()
        releaseWallpaperVideo()
    }

    override fun onDestroy() {
        stopIdleRotation()
        releaseClip()
        EchoMuseRuntime.attachVideoSurface(null)
        callLiveSurface?.release()
        callLiveSurface = null
        clockJob?.cancel()
        spotifyArtExecutor.shutdownNow()
        stopSlideshowTimer()
        releaseWallpaperVideo()
        slideshowExecutor.shutdownNow()
        chatDialog?.dismiss()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun applyImmersiveFullscreen() {
        window.insetsController?.let { ctrl ->
            ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun requestRuntimePermissionsIfNeeded() {
        val required = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        val needed = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), REQ_PERMISSIONS)
        } else {
            EchoMuseRuntime.refreshPermissions()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        EchoMuseRuntime.refreshPermissions()
    }

    private fun buildLayout() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(0xFF11172E.toInt())
        }

        standbyContainer = buildStandbyLayout()
        callContainer = buildCallLayout()
        setupContainer = buildSetupLayout()
        suspendedPanel = buildSuspendedLayout()
        slideshowContainer = buildSlideshowLayout()
        lyricsEnabled = getSharedPreferences("spotify_mode", MODE_PRIVATE).getBoolean("lyrics", true)
        wordSyncEnabled = getSharedPreferences("spotify_mode", MODE_PRIVATE).getBoolean("word_sync", true)
        spotifyModeContainer = buildSpotifyModeLayout()
        settingsList = buildSettingsList()
        tuning = WakeTuning()
        settingsOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            addView(settingsList, MATCH_PARENT, MATCH_PARENT)
            addView(tuning, MATCH_PARENT, MATCH_PARENT)
        }

        perimeterView = PerimeterFrameView(this)
        dimScrimView = View(this).apply {
            setBackgroundColor(0x66000000)
            visibility = View.GONE
            isClickable = false
        }

        rootFrame.addView(standbyContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(suspendedPanel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(slideshowContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(spotifyModeContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(callContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(setupContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(settingsOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(perimeterView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(dimScrimView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        setContentView(rootFrame)
        updateClockText()
    }

    private val mint = 0xFF9AF4E3.toInt()
    private val ink = 0xFF072E36.toInt()

    private fun label(value: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        includeFontPadding = false
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun TextView.icon(id: Int, size: Int, color: Int = Color.WHITE) {
        val image = getDrawable(id)!!.mutate()
        image.setTint(color)
        image.setBounds(0, 0, size, size)
        compoundDrawablePadding = 10
        setCompoundDrawables(image, null, null, null)
    }

    // Pixel coordinates match the fixed 960x480 Echo Show panel.
    private fun FrameLayout.place(view: View, x: Int, y: Int, w: Int, h: Int) {
        addView(view, FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y })
    }

    private fun roundButton(id: Int, description: String, action: () -> Unit) = label("", 1).apply {
        background = roundedBg(0x12FFFFFF, 27f, 0x2BFFFFFF, 1)
        icon(id, 26)
        setPadding(14, 0, 14, 0)
        contentDescription = description
        setOnClickListener { action() }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) walk.touch(true)
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            walk.touch(false)
        }
        return handled
    }

    private fun buildSuspendedLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        addView(ImageView(context).apply {
            setImageResource(R.drawable.lake)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, MATCH_PARENT, MATCH_PARENT)
        addView(View(context).apply { setBackgroundColor(0xB509152D.toInt()) }, MATCH_PARENT, MATCH_PARENT)
        place(label(getString(R.string.app_name), 24, true).apply {
            icon(R.drawable.ic_wave, 34, mint)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 1
        }, 36, 24, 240, 54)
        place(roundButton(R.drawable.ic_music_note, getString(R.string.cd_spotify_mode)) {
            setSpotifyMode(true)
        }, 730, 24, 54, 54)
        place(roundButton(R.drawable.ic_slideshow, getString(R.string.cd_slideshow_mode)) {
            setSlideshowMode(true)
        }, 798, 24, 54, 54)
        place(roundButton(R.drawable.ic_gear, getString(R.string.cd_settings)) {
            renderSettings(EchoMuseRuntime.state.value)
            settingsOverlay.visibility = View.VISIBLE
        }, 866, 24, 54, 54)
        place(label(getString(R.string.suspended_title), 46, true), 0, 91, 960, 66)
        place(label(getString(R.string.suspended_subtitle), 30), 0, 170, 960, 54)
        place(label("muse.ai", 88, true).apply { setTextColor(mint) }, 0, 230, 960, 114)
        place(label(getString(R.string.suspended_footer), 24), 0, 383, 960, 48)
    }

    private fun buildStandbyLayout() = FrameLayout(this).apply {
        val lake = ImageView(context).apply {
            setImageResource(R.drawable.lake)
            scaleType = ImageView.ScaleType.FIT_XY
            translationX = 55f
        }
        place(lake, -67, -34, 1094, 548)
        val shade = View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x000A1536, 0x9E0A1536.toInt(), 0xBB0B1639.toInt()))
            alpha = 0f
        }
        place(shade, 240, 0, 720, 480)
        val panel = FrameLayout(context).apply { clipChildren = false }
        addView(panel, MATCH_PARENT, MATCH_PARENT)
        val brand = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            chatLabel = label(getString(R.string.app_name), 24, true).apply {
                icon(R.drawable.ic_wave, 34, mint)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(chatLabel, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            micState = label("", 17, true).apply { setPadding(12, 0, 0, 0) }
            addView(micState)
        }
        panel.place(brand, 40, 28, 194, 54)
        standbyNightBtn = roundButton(R.drawable.ic_moon, getString(R.string.cd_night_mode)) { toggleNightModeManually() }
        panel.place(standbyNightBtn, 242, 28, 54, 54)
        standbySlideshowBtn = roundButton(R.drawable.ic_slideshow, getString(R.string.cd_slideshow_mode)) {
            setSlideshowMode(!slideshowMode)
        }
        panel.place(standbySlideshowBtn, 306, 28, 54, 54)
        val spotifyModeBtn = roundButton(R.drawable.ic_music_note, getString(R.string.cd_spotify_mode)) {
            setSpotifyMode(true)
        }
        panel.place(spotifyModeBtn, 370, 28, 54, 54)
        val gear = roundButton(R.drawable.ic_gear, getString(R.string.cd_settings)) {
            walk.stop()
            renderSettings(EchoMuseRuntime.state.value)
            settingsOverlay.visibility = View.VISIBLE
        }
        panel.place(gear, 434, 28, 54, 54)
        val clock = FrameLayout(context).apply {
            clockTextView = label("", 144).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                letterSpacing = -0.04f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }
            place(clockTextView, 0, 0, 420, 170)
            dateTextView = label("", 26).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            place(dateTextView, 9, 157, 426, 42)
            pinnedNoticeView = label("", 17).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            place(pinnedNoticeView, 9, 200, 426, 56)
            spotifyCard = FrameLayout(context).apply {
                visibility = View.GONE
                background = roundedBg(0x780D1528, 18f, 0x33FFFFFF, dp(1))
                outlineProvider = roundedOutline(18f)
                clipToOutline = true
            }
            place(spotifyCard, 4, 146, 432, 106)
            spotifyArtView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = roundedBg(0x33FFFFFF, 12f)
                outlineProvider = roundedOutline(12f)
                clipToOutline = true
            }
            spotifyCard.place(spotifyArtView, 12, 17, 72, 72)
            spotifyDotView = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF1DB954.toInt())
                }
            }
            spotifyCard.place(spotifyDotView, 94, 18, 8, 8)
            spotifyTitleView = label("", 17, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            spotifyCard.place(spotifyTitleView, 110, 10, 310, 24)
            spotifyArtistView = label("", 13).apply {
                setTextColor(0xFFD4DDF0.toInt())
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            spotifyCard.place(spotifyArtistView, 94, 35, 214, 20)
            spotifyTimeView = label("", 12).apply {
                setTextColor(0xFFB8C6E0.toInt())
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                maxLines = 1
            }
            spotifyCard.place(spotifyTimeView, 312, 35, 108, 20)
            spotifyCard.place(View(context).apply { background = roundedBg(0x33FFFFFF, 3f) }, 94, 59, 326, 5)
            spotifyProgressFill = View(context).apply { background = roundedBg(0xFF1DB954.toInt(), 3f) }
            spotifyCard.place(spotifyProgressFill, 94, 59, 0, 5)
            // Plain text media symbols (no emoji presentation) so Android 11 renders them crisply.
            spotifyPrevBtn = spotifyControlButton("|\u25C0", "\u524d\u306e\u66f2") { EchoMuseRuntime.spotifyPrevious() }
            spotifyCard.place(spotifyPrevBtn, 118, 70, 72, 28)
            spotifyPlayBtn = spotifyControlButton("\u275A\u275A", "\u518d\u751f\u30fb\u4e00\u6642\u505c\u6b62") { EchoMuseRuntime.spotifyTogglePlayPause() }
            spotifyCard.place(spotifyPlayBtn, 215, 70, 84, 28)
            spotifyNextBtn = spotifyControlButton("\u25B6|", "\u6b21\u306e\u66f2") { EchoMuseRuntime.spotifyNext() }
            spotifyCard.place(spotifyNextBtn, 324, 70, 72, 28)
        }
        standbyClockContainer = clock
        panel.place(clock, 35, 105, 440, 256)
        clock.pivotY = 105f
        clock.pivotX = 172f
        val portrait = FrameLayout(context).apply {
            background = roundedBg(0x17FFFFFF, 224f)
        }
        panel.place(portrait, 496, 16, 448, 448)
        val rim = View(context).apply { background = roundedBg(0x75FFFFFF, 214f) }
        portrait.place(rim, 10, 10, 428, 428)
        standbyPrimaryCard = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                    kotlin.math.hypot(event.x - width / 2f, event.y - height / 2f) > width / 2f) return false
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            background = roundedBg(Color.WHITE, 210f)
            outlineProvider = roundedOutline(210f)
            clipToOutline = true
            contentDescription = getString(R.string.cd_talk_with_muse)
        }
        portrait.place(standbyPrimaryCard, 14, 14, 420, 420)
        standbyAvatarImage = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        standbyPrimaryCard.place(standbyAvatarImage, 19, 38, 382, 382)
        standbyAvatarVideo = avatarVideo()
        standbyPrimaryCard.place(standbyAvatarVideo, 19, 38, 382, 382)
        standbyPrimaryTitle = label("", 23, true).apply {
            setTextColor(ink)
            setPadding(44, 0, 44, 0)
        }
        standbyPrimaryCard.addView(standbyPrimaryTitle, MATCH_PARENT, MATCH_PARENT)
        talk = label("", 17, true).apply {
            setTextColor(ink)
            maxLines = 1
            maxWidth = 438
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { standbyPrimaryCard.performClick() }
        }
        renderedTalkAction = null
        // Icon-only circle, or an expanded pill when a status message is needed.
        panel.place(talk, 40, 372, 54, 54)
        // Home Assistant power card (Windows / Steam Machine / Ubuntu / PS5), beside the mic button.
        // Hidden until home_assistant_config.json is configured and a sensor value arrives.
        powerCard = FrameLayout(context).apply {
            visibility = View.GONE
            background = roundedBg(0x780D1528, 18f, 0x33FFFFFF, dp(1))
            outlineProvider = roundedOutline(18f)
            clipToOutline = true
            contentDescription = "Home Assistant power"
        }
        panel.place(powerCard, 110, 372, 365, 54)
        fun powerColumn(title: String, x: Int): TextView {
            val titleView = label(title, 11).apply {
                setTextColor(0xFFB8C6E0.toInt())
                maxLines = 1
            }
            powerCard.place(titleView, x, 6, 91, 16)
            val valueView = label("-- W", 18, true).apply { maxLines = 1 }
            powerCard.place(valueView, x, 22, 91, 26)
            return valueView
        }
        powerWindowsView = powerColumn("Windows", 0)
        powerSteamView = powerColumn("Steam", 91)
        powerUbuntuView = powerColumn("Ubuntu", 182)
        powerPs5View = powerColumn("PS5", 273)
        walk = StandbyMotion(panel, lake, shade, portrait, clock, talk, powerCard,
            listOf(gear, spotifyModeBtn, standbySlideshowBtn, standbyNightBtn, brand))
    }

    // Full-screen photo slideshow overlay inside standbyContainer, so call / setup / settings stay on top.
    private fun buildSlideshowLayout(): FrameLayout {
        slideshowContainer = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                trackSlideshowSwipe(ev)
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            isClickable = true
        }
        slideshowBgA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        slideshowBgB = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
        }
        slideshowContainer.addView(slideshowBgA, MATCH_PARENT, MATCH_PARENT)
        slideshowContainer.addView(slideshowBgB, MATCH_PARENT, MATCH_PARENT)
        slideshowVideoView = TextureView(this).apply {
            visibility = View.GONE
            isOpaque = false
            val view = this
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    syncWallpaperVideo()
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                    wallpaperPlayer?.let { applyAspectFillMatrix(view, it.videoWidth, it.videoHeight) }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releaseWallpaperVideo()
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        slideshowContainer.addView(slideshowVideoView, MATCH_PARENT, MATCH_PARENT)
        slideshowContainer.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00000000, 0x33000000, 0x99000000.toInt()))
        }, MATCH_PARENT, MATCH_PARENT)
        slideshowClockView = label("", 128).apply {
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            letterSpacing = -0.04f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setShadowLayer(8f, 0f, 3f, 0x99000000.toInt())
        }
        slideshowContainer.place(slideshowClockView, 42, 268, 440, 150)
        slideshowDateView = label("", 26).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(6f, 0f, 2f, 0x99000000.toInt())
        }
        slideshowContainer.place(slideshowDateView, 48, 410, 440, 44)
        val exitBtn = roundButton(R.drawable.ic_slideshow, getString(R.string.cd_exit_slideshow)) {
            setSlideshowMode(false)
        }.apply { alpha = 0.45f }
        slideshowContainer.place(exitBtn, 882, 24, 54, 54)
        slideshowVideoBtn = roundButton(R.drawable.ic_video_wallpaper, getString(R.string.cd_video_slideshow_mode)) {
            setSlideshowVideoMode(!slideshowVideoMode)
        }
        slideshowContainer.place(slideshowVideoBtn, 814, 24, 54, 54)
        slideshowContainer.place(roundButton(R.drawable.ic_music_note, getString(R.string.cd_spotify_mode)) {
            setSpotifyMode(true)
        }, 746, 24, 54, 54)
        updateSlideshowVideoButton()
        return slideshowContainer
    }

    private fun setSlideshowMode(enabled: Boolean) {
        if (!::slideshowContainer.isInitialized || slideshowMode == enabled) return
        slideshowMode = enabled
        if (enabled) {
            walk.stop()
            releaseClip()
            attachSpotifyCard(true)
            slideshowContainer.visibility = View.VISIBLE
            updateClockText()
            renderSpotifyCard(EchoMuseRuntime.state.value)
            slideshowHasPhoto = false
            if (slideshowVideoMode) syncWallpaperVideo() else startSlideshowTimer(loadFirst = true)
        } else {
            slideshowGeneration++
            stopSlideshowTimer()
            releaseWallpaperVideo()
            slideshowBgA.animate().cancel()
            slideshowBgB.animate().cancel()
            attachSpotifyCard(false)
            slideshowContainer.visibility = View.GONE
            renderState(EchoMuseRuntime.state.value)
        }
    }

    private fun wallpaperWanted(): Boolean =
        slideshowMode && slideshowVideoMode && resumed && !isDestroyed &&
            ::slideshowContainer.isInitialized && slideshowContainer.visibility == View.VISIBLE &&
            EchoMuseRuntime.state.value.effectiveStage == ScreenStage.STANDBY

    private fun setSlideshowVideoMode(enabled: Boolean) {
        if (!::slideshowVideoView.isInitialized || slideshowVideoMode == enabled) return
        slideshowVideoMode = enabled
        updateSlideshowVideoButton()
        if (enabled) {
            slideshowGeneration++
            stopSlideshowTimer()
            slideshowBgA.animate().cancel()
            slideshowBgB.animate().cancel()
            slideshowBgA.visibility = View.GONE
            slideshowBgB.visibility = View.GONE
            slideshowVideoView.visibility = View.VISIBLE
            // Re-scan the server list on each entry so SMB additions/removals are picked up.
            videoWallpaperDeck.setVideos(emptyList())
            syncWallpaperVideo()
        } else {
            releaseWallpaperVideo()
            slideshowVideoView.visibility = View.GONE
            slideshowBgA.visibility = View.VISIBLE
            slideshowBgB.visibility = View.VISIBLE
            if (slideshowMode) startSlideshowTimer(loadFirst = !slideshowHasPhoto)
        }
    }

    private fun updateSlideshowVideoButton() {
        if (!::slideshowVideoBtn.isInitialized) return
        if (slideshowVideoMode) {
            slideshowVideoBtn.alpha = 0.85f
            slideshowVideoBtn.background = roundedBg(0x33FFFFFF, 27f, 0xCCFFFFFF.toInt(), 2)
            slideshowVideoBtn.contentDescription = getString(R.string.cd_photo_slideshow_mode)
        } else {
            slideshowVideoBtn.alpha = 0.45f
            slideshowVideoBtn.background = roundedBg(0x12FFFFFF, 27f, 0x2BFFFFFF, 1)
            slideshowVideoBtn.contentDescription = getString(R.string.cd_video_slideshow_mode)
        }
    }

    /** Start video wallpaper playback if it should be running and is not already running or loading. */
    private fun syncWallpaperVideo() {
        if (!slideshowVideoMode || !::slideshowVideoView.isInitialized) return
        if (!wallpaperWanted()) return
        if (wallpaperPlayer != null || wallpaperFetchInFlight || wallpaperRetryJob?.isActive == true) return
        if (slideshowVideoView.surfaceTexture == null) return
        releaseClip()
        if (videoWallpaperDeck.size == 0) fetchWallpaperList() else playNextWallpaperVideo()
    }

    private fun fetchWallpaperList() {
        if (wallpaperFetchInFlight) return
        wallpaperFetchInFlight = true
        val generation = wallpaperGeneration
        slideshowExecutor.execute {
            val urls = try {
                val conn = URL("$VIDEO_WALLPAPER_BASE_URL/api/videos").openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 5_000
                    conn.readTimeout = 8_000
                    conn.useCaches = false
                    if (conn.responseCode == 200) {
                        parseVideoListJson(VIDEO_WALLPAPER_BASE_URL, conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    } else {
                        emptyList()
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                Log.w(WALLPAPER_TAG, "video list fetch failed: " + e.message)
                emptyList()
            }
            runOnUiThread {
                wallpaperFetchInFlight = false
                if (generation != wallpaperGeneration || !wallpaperWanted()) {
                    // The request was superseded (e.g. left and re-entered video mode); restart if still wanted.
                    if (wallpaperWanted()) slideshowVideoView.post { syncWallpaperVideo() }
                    return@runOnUiThread
                }
                videoWallpaperDeck.setVideos(urls)
                if (urls.isEmpty()) {
                    Log.w(WALLPAPER_TAG, "no wallpaper videos available; retrying")
                    scheduleWallpaperRetry(WALLPAPER_RETRY_MS)
                } else {
                    Log.i(WALLPAPER_TAG, "loaded " + urls.size + " wallpaper videos")
                    playNextWallpaperVideo()
                }
            }
        }
    }

    private fun scheduleWallpaperRetry(delayMs: Long) {
        wallpaperRetryJob?.cancel()
        wallpaperRetryJob = uiScope.launch {
            delay(delayMs)
            wallpaperRetryJob = null
            if (!wallpaperWanted()) return@launch
            if (videoWallpaperDeck.size == 0) fetchWallpaperList() else playNextWallpaperVideo()
        }
    }

    private fun playNextWallpaperVideo() {
        playWallpaperVideo(backwards = false)
    }

    private fun playWallpaperVideo(backwards: Boolean) {
        if (!wallpaperWanted()) return
        val texture = slideshowVideoView.surfaceTexture ?: return
        val url = (if (backwards) videoWallpaperDeck.previous() else videoWallpaperDeck.next()) ?: run {
            if (!backwards) scheduleWallpaperRetry(WALLPAPER_RETRY_MS)
            return
        }
        releaseClip()
        releaseWallpaperPlayer()
        val generation = wallpaperGeneration
        val player = MediaPlayer()
        wallpaperPlayer = player
        try {
            player.setDataSource(url)
            val surface = Surface(texture)
            wallpaperSurface = surface
            player.setSurface(surface)
            player.setVolume(0f, 0f)
            player.setOnVideoSizeChangedListener { mp, w, h ->
                if (mp === wallpaperPlayer) applyAspectFillMatrix(slideshowVideoView, w, h)
            }
            player.setOnPreparedListener { mp ->
                if (mp !== wallpaperPlayer || generation != wallpaperGeneration) return@setOnPreparedListener
                val duration = try { mp.duration } catch (_: Exception) { 0 }
                mp.isLooping = VideoWallpaperTiming.shouldLoop(duration)
                applyAspectFillMatrix(slideshowVideoView, mp.videoWidth, mp.videoHeight)
                mp.start()
                Log.i(WALLPAPER_TAG, "playing wallpaper video duration=" + duration + "ms" + if (backwards) " (previous)" else "")
                VideoWallpaperTiming.advanceAfterMs(duration)?.let { after ->
                    wallpaperAdvanceJob?.cancel()
                    wallpaperAdvanceJob = uiScope.launch {
                        delay(after)
                        if (generation == wallpaperGeneration && mp === wallpaperPlayer) playNextWallpaperVideo()
                    }
                }
            }
            player.setOnCompletionListener { mp ->
                if (mp === wallpaperPlayer && generation == wallpaperGeneration) playNextWallpaperVideo()
            }
            player.setOnErrorListener { mp, what, extra ->
                if (mp === wallpaperPlayer) {
                    Log.w(WALLPAPER_TAG, "wallpaper video error what=" + what + " extra=" + extra + "; advancing")
                    releaseWallpaperPlayer()
                    scheduleWallpaperRetry(WALLPAPER_ERROR_RETRY_MS)
                }
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            Log.w(WALLPAPER_TAG, "wallpaper video failed to start: " + e.message)
            releaseWallpaperPlayer()
            scheduleWallpaperRetry(WALLPAPER_ERROR_RETRY_MS)
        }
    }

    private fun releaseWallpaperPlayer() {
        wallpaperAdvanceJob?.cancel()
        wallpaperAdvanceJob = null
        val player = wallpaperPlayer
        wallpaperPlayer = null
        if (player != null) {
            try {
                player.setSurface(null)
            } catch (_: Exception) {
            }
            player.release()
        }
        wallpaperSurface?.release()
        wallpaperSurface = null
    }

    /** Stop video wallpaper playback and any pending fetch retry. */
    private fun releaseWallpaperVideo() {
        wallpaperGeneration++
        wallpaperRetryJob?.cancel()
        wallpaperRetryJob = null
        releaseWallpaperPlayer()
    }

    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swipeTracking = false
    private var lastSwipeAtMs = 0L

    /**
     * Observes touches dispatched through the slideshow overlay (children still receive them normally,
     * so the exit / video buttons and Spotify controls keep working) and detects horizontal swipes:
     * left = next, right = previous.
     */
    private fun trackSlideshowSwipe(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeDownX = ev.x
                swipeDownY = ev.y
                swipeTracking = slideshowMode && slideshowContainer.visibility == View.VISIBLE
            }
            MotionEvent.ACTION_UP -> {
                if (!swipeTracking) return
                swipeTracking = false
                val dx = ev.x - swipeDownX
                val dy = ev.y - swipeDownY
                if (kotlin.math.abs(dx) >= SWIPE_MIN_DISTANCE_PX && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f) {
                    onSlideshowSwipe(next = dx < 0)
                }
            }
            MotionEvent.ACTION_CANCEL -> swipeTracking = false
        }
    }

    private fun onSlideshowSwipe(next: Boolean) {
        if (!slideshowMode || !resumed || slideshowContainer.visibility != View.VISIBLE) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSwipeAtMs < SWIPE_DEBOUNCE_MS) return
        lastSwipeAtMs = now
        if (slideshowVideoMode) {
            if (!wallpaperWanted()) return
            if (videoWallpaperDeck.size == 0) return
            if (!next && videoWallpaperDeck.previous() == null) {
                Log.i(WALLPAPER_TAG, "swipe right: already at the oldest video")
                return
            }
            if (!next) {
                // previous() moved the cursor back; step forward once so playWallpaperVideo(previous) lands on it.
                videoWallpaperDeck.next()
            }
            wallpaperRetryJob?.cancel()
            wallpaperRetryJob = null
            Log.i(WALLPAPER_TAG, if (next) "swipe left: next video" else "swipe right: previous video")
            playWallpaperVideo(backwards = !next)
        } else {
            if (!next && slideshowDeck.previous() == null) {
                Log.i(SLIDESHOW_TAG, "swipe right: already at the oldest photo")
                return
            }
            if (!next) slideshowDeck.next()
            Log.i(SLIDESHOW_TAG, if (next) "swipe left: next photo" else "swipe right: previous photo")
            // Invalidate in-flight decodes, then restart the 15 s auto-advance timer from now.
            slideshowGeneration++
            val generation = slideshowGeneration
            stopSlideshowTimer()
            loadSlideshowPhoto(generation, animate = slideshowHasPhoto, reload = false, backwards = !next)
            slideshowJob = uiScope.launch {
                while (isActive) {
                    delay(SLIDESHOW_INTERVAL_MS)
                    if (slideshowMode && resumed && !slideshowVideoMode) {
                        loadSlideshowPhoto(generation, animate = slideshowHasPhoto, reload = false)
                    }
                }
            }
        }
    }

    private fun attachSpotifyCard(inSlideshow: Boolean) {
        if (!::spotifyCard.isInitialized || !::standbyClockContainer.isInitialized || !::slideshowContainer.isInitialized) return
        val target: FrameLayout = if (inSlideshow) slideshowContainer else standbyClockContainer
        if (spotifyCard.parent !== target) {
            (spotifyCard.parent as? android.view.ViewGroup)?.removeView(spotifyCard)
            if (inSlideshow) {
                target.place(spotifyCard, 500, 348, 432, 106)
            } else {
                target.place(spotifyCard, 4, 146, 432, 106)
            }
        }
    }

    private fun startSlideshowTimer(loadFirst: Boolean) {
        stopSlideshowTimer()
        val generation = slideshowGeneration
        slideshowJob = uiScope.launch {
            if (loadFirst) loadSlideshowPhoto(generation, animate = false, reload = true)
            while (isActive) {
                delay(SLIDESHOW_INTERVAL_MS)
                if (slideshowMode && resumed) loadSlideshowPhoto(generation, animate = slideshowHasPhoto, reload = false)
            }
        }
    }

    private fun stopSlideshowTimer() {
        slideshowJob?.cancel()
        slideshowJob = null
    }

    private fun loadSlideshowPhoto(generation: Int, animate: Boolean, reload: Boolean, backwards: Boolean = false) {
        val dir = getExternalFilesDir("slideshow")
        slideshowExecutor.execute {
            if (reload) slideshowDeck.reload(dir)
            var bitmap: Bitmap? = null
            var shown: File? = null
            // Skip undecodable files instead of stalling the slideshow.
            repeat(slideshowDeck.size.coerceAtLeast(1)) {
                if (bitmap != null) return@repeat
                val file = (if (backwards) slideshowDeck.previous() else slideshowDeck.next()) ?: return@repeat
                bitmap = SlideshowDeck.decode(file)
                if (bitmap != null) shown = file
            }
            if (backwards && bitmap == null) {
                // Nothing older could be decoded: stay on the current photo.
                val current = slideshowDeck.current()
                if (current != null) {
                    bitmap = SlideshowDeck.decode(current)
                    shown = current
                }
            }
            val decoded = bitmap
            runOnUiThread {
                if (decoded == null) return@runOnUiThread
                if (generation != slideshowGeneration || !slideshowMode || isDestroyed) {
                    decoded.recycle()
                    return@runOnUiThread
                }
                showSlideshowBitmap(decoded, animate)
                Log.i(SLIDESHOW_TAG, "showing photo " + (shown?.name ?: "?") + if (backwards) " (previous)" else "")
            }
        }
    }

    private fun showSlideshowBitmap(bitmap: Bitmap, animate: Boolean) {
        val front = if (slideshowFrontIsA) slideshowBgA else slideshowBgB
        val back = if (slideshowFrontIsA) slideshowBgB else slideshowBgA
        front.animate().cancel()
        back.animate().cancel()
        if (!animate || !slideshowHasPhoto) {
            front.setImageBitmap(bitmap)
            front.alpha = 1f
            back.alpha = 0f
            back.setImageDrawable(null)
        } else {
            back.setImageBitmap(bitmap)
            back.alpha = 0f
            back.animate().alpha(1f).setDuration(SLIDESHOW_FADE_MS).start()
            front.animate().alpha(0f).setDuration(SLIDESHOW_FADE_MS).withEndAction {
                if (front.alpha == 0f) front.setImageDrawable(null)
            }.start()
            slideshowFrontIsA = !slideshowFrontIsA
        }
        slideshowHasPhoto = true
    }

    private fun buildCallLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        setBackgroundColor(0xFF11172E.toInt())
        callName = label("", 24, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            icon(R.drawable.ic_wave, 34, mint)
        }
        place(callName, 484, 28, 236, 54)
        callMode = label("", 18).apply {
            setTextColor(0xFFB4C1DF.toInt())
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
        }
        place(callMode, 724, 28, 196, 54)
        val orb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 396f
            setGradientCenter(.65f, .28f)
            colors = intArrayOf(0xFFD3FFF7.toInt(), 0xFF47C9D6.toInt(), 0xFF6158C7.toInt(), 0xFFFFABAF.toInt())
        }
        val callBodyFrame = FrameLayout(context).apply {
            outlineProvider = roundedOutline(210f)
            clipToOutline = true
        }
        place(callBodyFrame, 30, 30, 420, 420)
        callLiveVideoView = TextureView(context).apply {
            visibility = View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    callLiveSurface?.release()
                    val surf = Surface(st)
                    callLiveSurface = surf
                    EchoMuseRuntime.attachVideoSurface(surf)
                    if (lastLiveVideoW > 0 && lastLiveVideoH > 0) {
                        applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                    if (lastLiveVideoW > 0 && lastLiveVideoH > 0) {
                        applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
                    }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    EchoMuseRuntime.attachVideoSurface(null)
                    callLiveSurface?.release()
                    callLiveSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        val videoBackdrop = View(context).apply { setBackgroundColor(Color.WHITE) }
        callBodyFrame.addView(videoBackdrop, MATCH_PARENT, MATCH_PARENT)
        callBodyFrame.place(callLiveVideoView, 35, 35, 350, 350)
        callLiveVideoCover = View(context).apply { setBackgroundColor(Color.WHITE) }
        callBodyFrame.addView(callLiveVideoCover, MATCH_PARENT, MATCH_PARENT)
        callAvatarImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.WHITE)
        }
        callBodyFrame.place(callAvatarImage, 19, 38, 382, 382)
        callAvatarVideo = avatarVideo()
        callBodyFrame.place(callAvatarVideo, 19, 38, 382, 382)
        stageVisualizer = StageVisualizerView(context).apply { background = orb }
        callBodyFrame.addView(stageVisualizer, MATCH_PARENT, MATCH_PARENT)
        callHeaderText = label("", 23, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(mint)
        }
        place(callHeaderText, 484, 88, 436, 58)
        captionScrollView = ScrollView(context).apply {
            setPadding(0, 6, 0, 6)
            isVerticalScrollBarEnabled = true
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_MOVE || ev.action == MotionEvent.ACTION_DOWN) {
                    userScrolledUp = true
                    jumpLatestBtn.visibility = View.VISIBLE
                    scheduleAutoScrollResume()
                }
                false
            }
            captionTextView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setLineSpacing(dp(6).toFloat(), 1.15f)
                setTextColor(0xFFFFFFFF.toInt())
            }
            addView(captionTextView, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        place(captionScrollView, 484, 146, 436, 220)
        jumpLatestBtn = TextView(context).apply {
            text = getString(R.string.call_jump_latest)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF0B0E14.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = roundedBg(0xFF38BDF8.toInt(), dp(20).toFloat())
            visibility = View.GONE
            setOnClickListener {
                userScrolledUp = false
                visibility = View.GONE
                captionScrollView.post { captionScrollView.fullScroll(View.FOCUS_DOWN) }
            }
        }
        place(jumpLatestBtn, 739, 308, 176, 54)
        bargeInBtn = label(getString(R.string.call_barge_in), 22, true).apply {
            setTextColor(ink)
            background = roundedBg(mint, 32f)
            setOnClickListener {
                if (EchoMuseRuntime.state.value.callPhase == CallPhase.SPEAKING) EchoMuseRuntime.bargeInCall()
            }
        }
        place(bargeInBtn, 484, 382, 190, 64)
        val hangup = label(getString(R.string.call_hangup), 23, true).apply {
            background = roundedBg(0xFFFA686D.toInt(), 32f)
            setTextColor(0xFF240D14.toInt())
            icon(R.drawable.ic_phone, 26, 0xFF240D14.toInt())
            setPadding(30, 0, 30, 0)
            setOnClickListener { EchoMuseRuntime.hangupCall() }
        }
        place(hangup, 766, 382, 154, 64)
    }

    private fun buildSetupLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        setupStepHeader = label("", 30, true).apply { gravity = Gravity.CENTER_VERTICAL }
        place(setupStepHeader, 40, 28, 750, 54)
        setupCloseBtn = roundButton(R.drawable.ic_close, getString(R.string.cd_back_to_standby)) { EchoMuseRuntime.openSetupStep(null) }
        place(setupCloseBtn, 866, 28, 54, 54)
        setupTitle = label("", 26, true)
        place(setupTitle, 40, 94, 880, 44)
        setupStatus = label("", 20).apply { setTextColor(mint) }
        place(setupStatus, 40, 140, 880, 74)
        setupHelpTitle = label("", 20, true)
        place(setupHelpTitle, 40, 218, 880, 36)
        setupHelp = label("", 19).apply {
            setTextColor(0xFFD4DAEF.toInt())
            setLineSpacing(6f, 1f)
        }
        place(setupHelp, 40, 256, 880, 108)
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        setupSecondaryBtn = label("", 20, true).apply {
            background = roundedBg(0x12FFFFFF, 30f, 0x2BFFFFFF, 1)
            setPadding(26, 0, 26, 0)
        }
        actions.addView(setupSecondaryBtn, LinearLayout.LayoutParams(WRAP_CONTENT, 60).apply { marginEnd = 16 })
        setupPrimaryBtn = label("", 20, true).apply {
            setTextColor(ink)
            setPadding(30, 0, 30, 0)
        }
        actions.addView(setupPrimaryBtn, WRAP_CONTENT, 60)
        place(actions, 40, 380, 880, 60)
    }

    private fun settingsButtonBackground() = roundedBg(0xFF415576.toInt(), 24f, 0xFF7389A9.toInt(), 2)
    private fun settingsPanel() = FrameLayout(this).apply { background = roundedBg(0xFF253555.toInt(), 22f) }

    private fun buildSettingsList() = FrameLayout(this).apply {
        setBackgroundColor(0xFF0B1123.toInt())
        isClickable = true
        place(label(getString(R.string.settings_title), 30, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }, 40, 11, 400, 54)
        place(roundButton(R.drawable.ic_close, getString(R.string.cd_close)) {
            settingsOverlay.visibility = View.GONE
        }.apply { background = roundedBg(0xFF314161.toInt(), 27f) }, 866, 11, 54, 54)
        fun group(title: Int, image: Int, y: Int): FrameLayout {
            val panel = settingsPanel()
            panel.place(label(getString(title), 24, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(mint)
                icon(image, 32, mint)
                compoundDrawablePadding = 12
            }, 20, 0, 208, 120)
            place(panel, 20, y, 920, 120)
            return panel
        }
        fun FrameLayout.row(title: Int, index: Int): LinearLayout {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(label(getString(title), 22).apply { gravity = Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(0, 56, 1f))
            place(line, 240, 4 + index * 56, 660, 56)
            return line
        }
        fun LinearLayout.option(name: String, action: () -> Unit): TextView {
            val button = label(name, 19, true).apply {
                setPadding(24, 0, 24, 0)
                background = settingsButtonBackground()
                setOnClickListener { action() }
            }
            addView(button, LinearLayout.LayoutParams(WRAP_CONTENT, 48).apply { marginStart = 14 })
            return button
        }
        val conversation = group(R.string.settings_group_chat, R.drawable.ic_chat, 76)
        chatButton = conversation.row(R.string.settings_row_chat, 0).option("") { showChatPicker() }.apply {
            minWidth = 128
            maxWidth = 416
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val modes = conversation.row(R.string.settings_row_call_mode, 1)
        modeButtons = listOf(getString(R.string.settings_mode_voice), getString(R.string.settings_mode_video)).mapIndexed { index, name ->
            modes.option(name) {
                if (EchoMuseRuntime.state.value.videoCallEnabled != (index == 1)) EchoMuseRuntime.toggleVideoCallMode()
            }
        }
        callLimitButton = modes.option("") { showCallLimit() }
        val wake = group(R.string.settings_group_wake, R.drawable.ic_wave, 208)
        wakeSwitch = android.widget.Switch(context).apply {
            contentDescription = getString(R.string.cd_wake_listening)
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(mint, Color.LTGRAY))
            trackTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(0xFF338881.toInt(), 0xFF65718B.toInt()))
            switchMinWidth = 70
            setOnClickListener { EchoMuseRuntime.setWakeWordEnabled(isChecked) }
        }
        wake.row(R.string.settings_row_wake, 0).addView(wakeSwitch, 80, 56)
        sensitivityRow = wake.row(R.string.settings_row_sensitivity, 1)
        sensitivityValue = label("", 19, true).apply {
            minWidth = 128
            setPadding(24, 0, 14, 0)
            background = settingsButtonBackground()
            val chevron = getDrawable(R.drawable.ic_next)!!.mutate().apply {
                setTint(mint)
                setBounds(0, 0, 26, 26)
            }
            compoundDrawablePadding = 12
            setCompoundDrawables(null, null, chevron, null)
        }
        sensitivityRow.addView(sensitivityValue, WRAP_CONTENT, 48)
        sensitivityRow.setOnClickListener {
            if (!EchoMuseRuntime.beginWakeTuning()) {
                Toast.makeText(context, R.string.tune_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        val connection = group(R.string.settings_group_link, R.drawable.ic_link, 340)
        val pairing = connection.row(R.string.settings_row_pairing, 0)
        pairStatus = label("", 18).apply {
            setTextColor(0xFFDFE9FF.toInt())
            maxWidth = 212
            maxLines = 2
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            ellipsize = TextUtils.TruncateAt.END
        }
        pairing.addView(pairStatus)
        pairing.option(getString(R.string.settings_action_repair)) {
            settingsOverlay.visibility = View.GONE
            EchoMuseRuntime.openSetupStep(2)
        }.minWidth = 166
        val token = connection.row(R.string.settings_row_token, 1)
        tokenStatus = label("", 18).apply { setTextColor(0xFFDFE9FF.toInt()) }
        token.addView(tokenStatus)
        token.option(getString(R.string.settings_action_change)) {
            settingsOverlay.visibility = View.GONE
            showTokenInputDialog()
        }.minWidth = 166
    }

    private inner class WakeTuning : FrameLayout(this@MainActivity) {
        private val secondary = 0xFFDFE9FF.toInt()
        private val amber = 0xFFFFCF87.toInt()
        private var draft = WakeTest.DEFAULT
        private val status = label("", 25, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        private val hint = caption()
        private val score = label("", 26, true)
        private val thresholdTitle = caption(Gravity.END)
        private val threshold = label("", 27, true)
        private val chart = WakeScoreChart(context)
        private val raw = caption(Gravity.END)
        private val current = label("", 26, true)
        private val note = caption()
        private val save = button(getString(R.string.tune_save)) { EchoMuseRuntime.endWakeTuning(draft) }
        private val test = button("") { EchoMuseRuntime.startWakeTest(draft) }
        private val choices = presets.mapValues { (cutoff, title) ->
            button(getString(title)) { changeTo(cutoff) }
        }
        private val decrease = button("−", 30) { changeTo(draft - 1) }
        private val increase = button("+", 30) { changeTo(draft + 1) }

        private fun caption(align: Int = Gravity.START) = label("", 17).apply {
            gravity = align or Gravity.CENTER_VERTICAL
            setTextColor(secondary)
        }

        private fun button(title: String, size: Int = 20, action: () -> Unit) = label(title, size, true).apply {
            background = settingsButtonBackground()
            maxLines = 1
            setOnClickListener { action() }
        }

        init {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(0xFF0B1123.toInt())
            place(roundButton(R.drawable.ic_back, getString(R.string.tune_back)) {
                EchoMuseRuntime.endWakeTuning()
            }.apply { background = roundedBg(0xFF314161.toInt(), 27f) }, 40, 11, 54, 54)
            place(label(getString(R.string.tune_title), 30, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }, 112, 8, 650, 60)
            save.selectOption(true)
            place(save, 808, 12, 112, 52)

            val trial = settingsPanel()
            place(trial, 20, 76, 376, 236)
            trial.place(status, 20, 20, 336, 52)
            trial.place(hint, 20, 72, 336, 56)
            // Wrap the icon and translated text together, with equal space on both sides.
            test.icon(R.drawable.ic_mic, 26)
            test.setPadding(32, 0, 32, 0)
            trial.addView(test, FrameLayout.LayoutParams(WRAP_CONTENT, 58, Gravity.CENTER_HORIZONTAL).apply {
                topMargin = 149
            })

            val results = settingsPanel()
            place(results, 408, 76, 532, 236)
            results.place(caption().apply {
                text = getString(R.string.tune_score)
                setTextColor(mint)
            }, 20, 10, 94, 40)
            results.place(score, 114, 10, 100, 40)
            thresholdTitle.setTextColor(amber)
            results.place(thresholdTitle, 222, 10, 210, 40)
            results.place(threshold, 434, 10, 82, 40)
            results.place(chart, 20, 55, 492, 129)
            results.place(caption().apply { text = getString(R.string.tune_mean) }, 20, 189, 280, 36)
            results.place(raw, 300, 189, 212, 36)

            val adjustment = settingsPanel()
            place(adjustment, 20, 324, 920, 136)
            adjustment.place(label(getString(R.string.tune_sensitivity), 22, true).apply {
                setTextColor(mint)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }, 20, 18, 116, 56)
            choices.values.forEachIndexed { i, choice -> adjustment.place(choice, 144 + 108 * i, 20, 96, 52) }
            adjustment.place(label(getString(R.string.tune_threshold), 22, true).apply {
                setTextColor(mint)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }, 480, 18, 184, 56)
            decrease.contentDescription = getString(R.string.tune_decrease)
            increase.contentDescription = getString(R.string.tune_increase)
            adjustment.place(decrease, 684, 18, 56, 56)
            adjustment.place(current, 740, 18, 104, 56)
            adjustment.place(increase, 844, 18, 56, 56)
            adjustment.place(note, 20, 82, 880, 44)
        }

        private fun TextView.enable(enabled: Boolean) {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.45f
        }

        private fun changeTo(cutoff: Int) {
            draft = cutoff
            render(EchoMuseRuntime.state.value)
        }

        fun render(st: EchoMuseUiState) {
            if (visibility != View.VISIBLE) {
                draft = st.wakeThreshold
                visibility = View.VISIBLE
            }
            val trial = st.wakeTest
            val running = trial?.running == true
            val settling = running && st.wakeTestSettling
            val failed = trial?.failed == true
            val result = trial?.takeUnless { running || failed }
            val changed = result != null && result.threshold != draft
            val color = if (failed || result?.detected == false) amber else mint
            status.setTextColor(color)
            status.setText(when {
                settling -> R.string.tune_preparing
                running -> R.string.tune_speak
                failed -> R.string.tune_failed
                result == null -> R.string.tune_ready
                result.detected -> R.string.tune_hit
                else -> R.string.tune_miss
            })
            status.icon(when {
                failed || result?.detected == false -> R.drawable.ic_missed
                result?.detected == true -> R.drawable.ic_detected
                else -> R.drawable.ic_mic
            }, 32, color)
            hint.setText(when {
                settling -> R.string.tune_preparing_hint
                failed -> R.string.tune_failed_hint
                changed -> R.string.tune_changed
                else -> R.string.tune_hint
            })
            test.setText(when {
                running -> R.string.tune_testing
                trial == null -> R.string.tune_start
                else -> R.string.tune_retry
            })
            val testedThreshold = result?.threshold ?: draft
            score.text = result?.let { String.format(Locale.ROOT, "%.4f", it.peakMean) } ?: "—"
            raw.text = getString(R.string.tune_raw, result?.let { String.format(Locale.ROOT, "%.3f", it.peakScore) } ?: "—")
            thresholdTitle.setText(if (changed) R.string.tune_previous else R.string.tune_threshold)
            threshold.text = formatThreshold(testedThreshold)
            chart.show(result?.means.orEmpty(), testedThreshold)
            current.text = formatThreshold(draft)
            choices.forEach { (level, choice) ->
                choice.selectOption(level == draft)
                choice.enable(!running)
            }
            test.enable(!running)
            save.enable(!running)
            decrease.enable(!running && draft > WakeTest.MIN_THRESHOLD)
            increase.enable(!running && draft < WakeTest.MAX_THRESHOLD)
            val sensitive = draft < WakeTest.HIGH
            note.setTextColor(if (sensitive) amber else secondary)
            note.icon(R.drawable.ic_info, 22, if (sensitive) amber else secondary)
            note.setText(if (sensitive) R.string.tune_warning else R.string.tune_note)
        }
    }

    private fun AlertDialog.Builder.showChatDialog(): AlertDialog =
        show().apply {
            chatDialog = this
            getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(mint)
            getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.WHITE)
            getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(mint)
            setOnDismissListener { if (chatDialog === it) chatDialog = null }
        }

    private fun showCallLimit() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            setText(EchoMuseRuntime.state.value.callLimitMinutes.toString())
            setSelectAllOnFocus(true)
        }
        val presets = LinearLayout(this)
        for (minutes in listOf(5, 10, 15, 30, 60)) {
            val button = label(getString(R.string.call_minutes, minutes), 18, true).apply {
                background = settingsButtonBackground()
                setOnClickListener {
                    input.setText(minutes.toString())
                    input.selectAll()
                }
            }
            presets.addView(button, LinearLayout.LayoutParams(0, 48, 1f).apply { marginEnd = 6 })
        }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.call_limit_title)
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 8, 24, 0)
                addView(presets, MATCH_PARENT, WRAP_CONTENT)
                addView(input, MATCH_PARENT, WRAP_CONTENT)
            })
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save, null)
            .showChatDialog()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val minutes = parseCallLimitMinutes(input.text.toString())
            if (minutes == null) {
                input.error = getString(R.string.call_limit_error)
                return@setOnClickListener
            }
            EchoMuseRuntime.setCallLimitMinutes(minutes)
            dialog.dismiss()
        }
    }

    private fun showChatPicker() {
        val state = EchoMuseRuntime.state.value
        val chats = state.chats ?: return
        val keys = listOf(ChatTargets.MAIN) + chats.threads.keys
        val mainLabel = getString(R.string.chat_main)
        val labels = (listOf(mainLabel) + chats.threads.keys.map {
            if (it == mainLabel) "$it (${getString(R.string.chat_side_label)})" else it
        }).toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.dialog_chat_picker_title))
            .setSingleChoiceItems(labels, keys.indexOf(chats.selected)) { dialog, index ->
                dialog.dismiss()
                applyChat(state.pairedOwnerKey, keys[index])
            }
            .setNeutralButton(getString(R.string.dialog_chat_new_button)) { _, _ -> showNewChat(state.pairedOwnerKey) }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .showChatDialog()
    }

    private fun showNewChat(owner: String) {
        val input = EditText(this).apply {
            hint = getString(R.string.dialog_new_chat_hint)
            setSingleLine()
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.dialog_new_chat_title))
            .setMessage(getString(R.string.dialog_new_chat_message, getString(R.string.chat_first_message)))
            .setView(FrameLayout(this).apply {
                setPadding(24, 8, 24, 0)
                addView(input, MATCH_PARENT, WRAP_CONTENT)
            })
            .setPositiveButton(getString(R.string.dialog_new_chat_confirm)) { _, _ -> applyChat(owner, input.text.toString(), ChatAction.CREATE_AND_SELECT) }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .showChatDialog()
    }

    private fun applyChat(owner: String, name: String, action: ChatAction = ChatAction.SELECT) {
        uiScope.launch {
            try {
                EchoMuseRuntime.changeChat(owner, name, action)
            } catch (e: CommandFailure) {
                Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showTokenInputDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val counterText = TextView(this).apply {
            text = getString(R.string.dialog_token_counter_initial)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(0xFF94A3B8.toInt())
        }
        val input = EditText(this).apply {
            hint = "mgst_..."
            setText("mgst_")
            setSelection(text.length)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val str = s?.toString()?.trim() ?: ""
                    val ok = GadgetStateStore.isValidSdkToken(str)
                    counterText.text = getString(
                        if (ok) R.string.dialog_token_counter_valid else R.string.dialog_token_counter_progress,
                        str.length,
                    )
                    counterText.setTextColor(if (ok) 0xFF34D399.toInt() else 0xFF94A3B8.toInt())
                }
            })
        }
        container.addView(counterText)
        container.addView(input)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.dialog_token_title))
            .setView(container)
            .setPositiveButton(getString(R.string.dialog_save)) { _, _ ->
                val res = EchoMuseRuntime.setSdkToken(input.text.toString())
                if (res.isFailure) {
                    val errMsg = when (val ex = res.exceptionOrNull()) {
                        is IllegalArgumentException, null -> getString(R.string.dialog_token_error_fallback)
                        else -> ex.message ?: getString(R.string.dialog_token_error_fallback)
                    }
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(getString(R.string.dialog_token_error_title))
                        .setMessage(errMsg)
                        .setPositiveButton(getString(R.string.dialog_retry_input)) { _, _ -> showTokenInputDialog() }
                        .setNegativeButton(getString(R.string.dialog_cancel), null)
                        .show()
                }
            }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .show()
    }

    private fun weatherIconRes(icon: WeatherIcon): Int = when (icon) {
        WeatherIcon.SUN -> R.drawable.ic_weather_sun
        WeatherIcon.MOON -> R.drawable.ic_weather_moon
        WeatherIcon.PARTLY_CLOUDY -> R.drawable.ic_weather_partly_cloudy
        WeatherIcon.CLOUD -> R.drawable.ic_weather_cloud
        WeatherIcon.FOG -> R.drawable.ic_weather_fog
        WeatherIcon.RAIN -> R.drawable.ic_weather_rain
        WeatherIcon.SNOW -> R.drawable.ic_weather_snow
        WeatherIcon.THUNDER -> R.drawable.ic_weather_thunder
    }

    /**
     * Date plus a weather icon and temperature, e.g. "12月31日 木曜日  [icon] 4°C".
     * The icon is sized from the view's current text size, so it follows the normal (26px),
     * Spotify-compact (20px) and slideshow (26px) date sizes. Date only until weather is fetched.
     */
    private fun dateWithWeather(dateText: String, view: TextView): CharSequence {
        val w = latestWeather ?: return dateText
        val drawable = getDrawable(weatherIconRes(weatherIconFor(w.weatherCode, w.isDay)))?.mutate()
            ?: return dateText + "  " + w.temperatureC + "°C"
        val size = (view.textSize * 1.15f).toInt().coerceAtLeast(1)
        drawable.setBounds(0, 0, size, size)
        val sb = SpannableStringBuilder(dateText)
        sb.append("   ")
        val start = sb.length
        sb.append("\uFFFC")
        sb.setSpan(ImageSpan(drawable, ImageSpan.ALIGN_CENTER), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(" " + w.temperatureC + "°C")
        return sb
    }

    /** Identifies what a date view currently shows, including the text size that scales the icon. */
    private fun dateRenderKey(dateText: String, view: TextView): String =
        dateText + "|" + (latestWeather?.let { it.weatherCode.toString() + "/" + it.isDay + "/" + it.temperatureC } ?: "-") +
            "|" + view.textSize

    private fun updateClockText() {
        if (!::clockTextView.isInitialized) return
        val now = LocalDateTime.now()
        val timeText = TIME_FMT.format(now)
        val dateText = DateTimeFormatter.ofPattern(getString(R.string.standby_date_pattern), Locale.getDefault()).format(now)
        if (clockTextView.text.toString() != timeText) {
            clockTextView.text = timeText
        }
        val standbyKey = dateRenderKey(dateText, dateTextView)
        if (standbyDateRenderKey != standbyKey) {
            standbyDateRenderKey = standbyKey
            dateTextView.text = dateWithWeather(dateText, dateTextView)
        }
        if (::slideshowClockView.isInitialized) {
            if (slideshowClockView.text.toString() != timeText) slideshowClockView.text = timeText
            val slideshowKey = dateRenderKey(dateText, slideshowDateView)
            if (slideshowDateRenderKey != slideshowKey) {
                slideshowDateRenderKey = slideshowKey
                slideshowDateView.text = dateWithWeather(dateText, slideshowDateView)
            }
        }
    }

    private fun scheduleAutoScrollResume() {
        lastAutoScrollResetJob?.cancel()
        lastAutoScrollResetJob = uiScope.launch {
            delay(4000L)
            userScrolledUp = false
            jumpLatestBtn.visibility = View.GONE
            captionScrollView.post { captionScrollView.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private var lastAppliedDimBrightness: Boolean? = null
    private var lastRenderedStage: ScreenStage? = null

    private fun renderState(st: EchoMuseUiState) {
        if (latestWeather != st.weather) {
            latestWeather = st.weather
            updateClockText()
        }
        val stage = st.effectiveStage
        // Idle motion rotation only runs on the normal standby screen with the bundled avatar.
        val standbyIdleRotationAllowed = stage == ScreenStage.STANDBY &&
            st.suspendedVmId == null &&
            !slideshowMode && !spotifyMode &&
            localAvatar != null &&
            st.errorSeverity == ErrorSeverity.NONE
        if (!standbyIdleRotationAllowed) stopIdleRotation()
        if (stage != ScreenStage.STANDBY || !st.isPaired) {
            chatDialog?.dismiss()
            settingsOverlay.visibility = View.GONE
            if (st.wakeTuning) EchoMuseRuntime.endWakeTuning()
        }
        if (stage != lastRenderedStage) {
            lastRenderedStage = stage
            applyImmersiveFullscreen()
            if (stage == ScreenStage.CALL) {
                userScrolledUp = false
                jumpLatestBtn.visibility = View.GONE
                lastLiveVideoW = 0
                lastLiveVideoH = 0
            }
        }
        val applyLowBrightness = st.nightDimEnabled && stage != ScreenStage.CALL
        dimScrimView.visibility = if (applyLowBrightness) View.VISIBLE else View.GONE
        if (lastAppliedDimBrightness != applyLowBrightness) {
            lastAppliedDimBrightness = applyLowBrightness
            val lp = window.attributes
            lp.screenBrightness = if (applyLowBrightness) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        }

        val sig = when {
            st.callPhase == CallPhase.CONNECTING || st.callPhase == CallPhase.WAKING_VM ->
                PerimeterFrameView.SignalMode.CONNECTING
            st.isSoundEffectPlayingInCall -> PerimeterFrameView.SignalMode.SPEAKING
            st.callPhase == CallPhase.LISTENING -> PerimeterFrameView.SignalMode.LISTENING
            st.callPhase == CallPhase.THINKING -> PerimeterFrameView.SignalMode.THINKING
            st.callPhase == CallPhase.SPEAKING -> PerimeterFrameView.SignalMode.SPEAKING
            st.errorSeverity == ErrorSeverity.AUTH_REQUIRED -> PerimeterFrameView.SignalMode.ERROR
            st.errorSeverity == ErrorSeverity.NETWORK_WARNING -> PerimeterFrameView.SignalMode.WARNING
            else -> PerimeterFrameView.SignalMode.OFF
        }
        perimeterView.setSignal(sig, applyLowBrightness)
        perimeterView.setCountdown(if (sig == PerimeterFrameView.SignalMode.LISTENING) st.hangupSeconds else 0)

        val showSuspended = stage == ScreenStage.STANDBY && st.suspendedVmId != null
        val showSlideshow = stage == ScreenStage.STANDBY && slideshowMode
        spotifyModeContainer.visibility = if (stage == ScreenStage.STANDBY && spotifyMode) View.VISIBLE else View.GONE
        if (stage == ScreenStage.STANDBY && spotifyMode) renderSpotifyMode(st.spotifyNowPlaying)
        suspendedPanel.visibility = if (showSuspended) View.VISIBLE else View.GONE
        standbyContainer.visibility = if (stage == ScreenStage.STANDBY && !showSuspended) View.VISIBLE else View.GONE
        slideshowContainer.visibility = if (showSlideshow) View.VISIBLE else View.GONE
        if (slideshowVideoMode) {
            if (showSlideshow) syncWallpaperVideo() else releaseWallpaperVideo()
        }
        callContainer.visibility = if (stage == ScreenStage.CALL) View.VISIBLE else View.GONE
        setupContainer.visibility = if (stage == ScreenStage.SETUP) View.VISIBLE else View.GONE

        if (stage != ScreenStage.STANDBY || showSuspended) walk.stop()
        // Live H.264 and avatar clips share the hardware decoder, so release the clip first.
        if (stage == ScreenStage.SETUP || (stage == ScreenStage.CALL && st.videoCallEnabled)) releaseClip()
        val customStill = localAvatarAssets?.takeIf {
            (stage == ScreenStage.STANDBY && !showSuspended && st.errorSeverity == ErrorSeverity.NONE) ||
                (stage == ScreenStage.CALL && !st.videoCallEnabled)
        }
        ensureStillBitmapLoaded(customStill ?: st.avatarAssets)

        when (stage) {
            ScreenStage.STANDBY -> if (!showSuspended) renderStandby(st) else { releaseClip(); if (slideshowMode) renderSpotifyCard(st) }
            ScreenStage.CALL -> renderCall(st)
            ScreenStage.SETUP -> renderSetup(st)
        }
        if (settingsOverlay.visibility == View.VISIBLE) renderSettings(st)
    }

    private fun renderStandby(st: EchoMuseUiState) {
        val label = when (val selected = st.chats?.selected) {
            ChatTargets.MAIN -> getString(R.string.app_name)
            null -> getString(R.string.standby_chat_load_error)
            else -> selected
        }
        if (chatLabel.text != label) chatLabel.text = label
        val muted = st.hardwareMicMuted
        val blocked = muted && st.errorSeverity == ErrorSeverity.NONE
        standbyPrimaryCard.isEnabled = !blocked
        talk.isEnabled = !blocked
        val action = when (st.errorSeverity) {
            ErrorSeverity.AUTH_REQUIRED -> getString(R.string.standby_action_repair)
            ErrorSeverity.NETWORK_WARNING -> getString(R.string.standby_action_reconnect)
            else -> if (blocked) getString(R.string.standby_action_unmute_top) else ""
        }
        if (renderedTalkAction != action) {
            renderedTalkAction = action
            talk.text = action
            talk.setCompoundDrawables(null, null, null, null)
            talk.compoundDrawablePadding = 0
            talk.setTextColor(if (blocked) Color.WHITE else ink)
            if (action.isEmpty()) {
                val mic = getDrawable(R.drawable.ic_mic)!!.mutate()
                mic.setTint(ink)
                val circle = roundedBg(mint, 27f).apply { shape = GradientDrawable.OVAL }
                talk.background = android.graphics.drawable.LayerDrawable(arrayOf(circle, mic)).apply {
                    setLayerInset(1, 15, 15, 15, 15)
                }
                talk.setPadding(0, 0, 0, 0)
                talk.contentDescription = getString(R.string.standby_action_tap_to_talk)
                setFrame(talk, width = 54, height = 54)
            } else {
                talk.background = roundedBg(if (blocked) 0x20FFFFFF else mint, 27f)
                talk.setPadding(20, 0, 20, 0)
                talk.contentDescription = action
                setFrame(talk, width = WRAP_CONTENT, height = 54)
            }
        }
        if (micState.tag != muted) {
            micState.tag = muted
            micState.text = if (muted) getString(R.string.standby_mic_off) else ""
            micState.contentDescription = if (muted) getString(R.string.cd_mic_off) else getString(R.string.cd_mic_on)
            micState.setTextColor(0xFFFF949A.toInt())
            micState.icon(if (muted) R.drawable.ic_muted else R.drawable.ic_mic, 25,
                if (muted) 0xFFFF949A.toInt() else mint)
        }
        if (standbyNightBtn.tag != st.nightDimEnabled) {
            standbyNightBtn.tag = st.nightDimEnabled
            standbyNightBtn.icon(if (st.nightDimEnabled) R.drawable.ic_sun else R.drawable.ic_moon, 26)
            standbyNightBtn.contentDescription = if (st.nightDimEnabled) getString(R.string.cd_normal_brightness) else getString(R.string.cd_night_mode)
        }
        pinnedNoticeView.text = st.pinnedNotice.ifEmpty { if (!st.linkConnected) st.linkStatusText else "" }
        renderSpotifyCard(st)
        renderPowerCard(st)
        if (slideshowMode || spotifyMode) {
            releaseClip()
            return
        }
        val standbyAvatar = localAvatarAssets ?: st.avatarAssets
        val hasAvatar = st.errorSeverity == ErrorSeverity.NONE && (localAvatarAssets != null || st.avatarAssets.hasAnyMedia)
        standbyPrimaryTitle.visibility = if (hasAvatar) View.GONE else View.VISIBLE
        if (hasAvatar) {
            if (loadedStillBitmap != null) {
                standbyAvatarImage.setImageBitmap(loadedStillBitmap)
                standbyAvatarImage.visibility = View.VISIBLE
            } else {
                standbyAvatarImage.visibility = View.GONE
            }
            val idleClip = rotatedStandbyIdleClip() ?: standbyAvatar.idleClip
            showClip(standbyAvatarVideo, idleClip, standbyAvatar)
            standbyPrimaryCard.setOnClickListener {
                EchoMuseRuntime.startVoiceCall()
            }
            standbyPrimaryCard.setOnLongClickListener(null)
        } else {
            releaseClip()
            standbyAvatarVideo.visibility = View.GONE
            standbyAvatarImage.visibility = View.GONE
            standbyPrimaryTitle.text = st.errorMessage.ifEmpty { st.museName } +
                if (st.errorSeverity == ErrorSeverity.NETWORK_WARNING) getString(R.string.standby_long_press_wifi) else ""
            standbyPrimaryCard.setOnClickListener {
                when (st.errorSeverity) {
                    ErrorSeverity.AUTH_REQUIRED -> EchoMuseRuntime.openSetupStep(2)
                    ErrorSeverity.NETWORK_WARNING -> EchoMuseRuntime.reconnectNow()
                    else -> EchoMuseRuntime.startVoiceCall()
                }
            }
            standbyPrimaryCard.setOnLongClickListener(null)
            if (st.errorSeverity == ErrorSeverity.NETWORK_WARNING) {
                standbyPrimaryCard.setOnLongClickListener {
                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    true
                }
            }
        }
    }

    private fun renderCall(st: EchoMuseUiState) {
        callName.text = st.museName
        callMode.text = when {
            !st.videoCallEnabled -> getString(R.string.call_mode_voice)
            st.liveVideoActive -> getString(R.string.call_mode_video_live)
            else -> getString(R.string.call_mode_video)
        }
        val soundPlaying = st.isSoundEffectPlayingInCall
        val countdown = st.callPhase == CallPhase.LISTENING && !soundPlaying && st.hangupSeconds > 0
        callHeaderText.setTextColor(if (countdown) 0xFFFFD38A.toInt() else mint)
        callHeaderText.text = when {
            st.localCommandStatus == LocalCommandStatus.LISTENING -> getString(R.string.local_command_listening)
            st.localCommandStatus == LocalCommandStatus.CHECKING -> getString(R.string.local_command_checking)
            else -> when (st.callPhase) {
            CallPhase.CONNECTING -> getString(R.string.call_phase_connecting)
            CallPhase.WAKING_VM -> getString(R.string.call_phase_waking)
            CallPhase.LISTENING -> when {
                soundPlaying -> getString(R.string.call_phase_sound_playing)
                countdown -> getString(R.string.call_phase_countdown, st.hangupSeconds)
                else -> getString(R.string.call_phase_listening)
            }
            CallPhase.THINKING -> getString(R.string.call_phase_thinking)
            CallPhase.SPEAKING -> getString(R.string.call_phase_speaking, st.museName)
            CallPhase.IDLE -> ""
            }
        }
        // TextureView only creates its surface while VISIBLE, so a cover hides it until live video starts.
        val live = st.videoCallEnabled && st.liveVideoActive
        callLiveVideoView.visibility = if (st.videoCallEnabled) View.VISIBLE else View.GONE
        callLiveVideoCover.visibility = if (live) View.GONE else View.VISIBLE
        if (live && st.liveVideoWidth > 0 && st.liveVideoHeight > 0 &&
            (st.liveVideoWidth != lastLiveVideoW || st.liveVideoHeight != lastLiveVideoH)) {
            lastLiveVideoW = st.liveVideoWidth
            lastLiveVideoH = st.liveVideoHeight
            applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
        }
        val custom = if (!st.videoCallEnabled) localAvatar else null
        val assets = if (custom != null) localAvatarAssets ?: st.avatarAssets else st.avatarAssets
        val clip = if (st.videoCallEnabled) null else when (st.callPhase) {
            CallPhase.CONNECTING, CallPhase.WAKING_VM -> assets.wakingClip
            CallPhase.THINKING -> assets.workingClip
            CallPhase.SPEAKING -> custom?.speakingClip ?: assets.idleClip
            CallPhase.LISTENING, CallPhase.IDLE -> assets.idleClip
        }
        showClip(callAvatarVideo, clip, assets)
        val still = !live && loadedStillBitmap != null
        if (still) callAvatarImage.setImageBitmap(loadedStillBitmap)
        callAvatarImage.visibility = if (still) View.VISIBLE else View.GONE
        val visualize = !live && !still && clip == null
        stageVisualizer.visibility = if (visualize) View.VISIBLE else View.GONE
        if (visualize) stageVisualizer.updateState(st.callPhase, st.micRms)
        val transcript = st.transcriptText.ifBlank {
            if (st.shouldShowListeningPrompt) getString(R.string.call_prompt_speak) else ""
        }
        if (transcript != lastRenderedTranscript) {
            lastRenderedTranscript = transcript
            captionTextView.text = transcript
            if (!userScrolledUp) captionScrollView.post { captionScrollView.fullScroll(View.FOCUS_DOWN) }
        }
        bargeInBtn.visibility = if (st.callPhase == CallPhase.SPEAKING) View.VISIBLE else View.GONE
    }

    private fun renderSetup(st: EchoMuseUiState) {
        val step = st.effectiveSetupStep
        setupCloseBtn.visibility = if (st.hasSdkToken && st.isPaired) View.VISIBLE else View.GONE

        setupPrimaryBtn.background = roundedBg(if (step == 2 && st.pairingWindowOpen) 0xFFF59E0B.toInt() else mint, 30f)
        when (step) {
            1 -> {
                setupStepHeader.text = getString(R.string.setup_step1_header)
                setupTitle.text = getString(R.string.setup_step1_title)
                setupStatus.text = if (st.hasSdkToken) {
                    getString(R.string.setup_step1_registered, st.sdkTokenMasked, st.sdkTokenFingerprint)
                } else {
                    getString(R.string.setup_step1_prompt)
                }
                if (st.hasSdkToken) {
                    setupPrimaryBtn.text = getString(R.string.setup_step1_next)
                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.openSetupStep(2) }
                    setupSecondaryBtn.visibility = View.VISIBLE
                    setupSecondaryBtn.text = getString(R.string.settings_action_change)
                    setupSecondaryBtn.setOnClickListener { showTokenInputDialog() }
                } else {
                    setupPrimaryBtn.text = getString(R.string.setup_step1_enter_on_screen)
                    setupPrimaryBtn.setOnClickListener { showTokenInputDialog() }
                    setupSecondaryBtn.visibility = View.GONE
                }

                setupHelpTitle.text = getString(R.string.setup_step1_help_title)
                setupHelp.text = getString(R.string.setup_step1_help_body)
            }
            2 -> {
                setupStepHeader.text = getString(R.string.setup_step2_header)
                setupTitle.text = "${st.bleName}"
                if (st.pairingWindowOpen) {
                    val mm = st.pairingRemainingSec / 60
                    val ss = st.pairingRemainingSec % 60
                    setupStatus.text = getString(R.string.setup_step2_open_status, mm, ss, st.pairingStatusText)
                    setupPrimaryBtn.text = getString(R.string.setup_step2_stop)

                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.stopBlePairing() }
                } else {
                    setupStatus.text = st.pairingStatusText.ifEmpty {
                        if (st.needsPairingRepair) getString(R.string.setup_step2_repair_notice)
                        else getString(R.string.setup_step2_idle_notice)
                    }
                    setupPrimaryBtn.text = getString(
                        if (st.isPaired || st.needsPairingRepair) R.string.setup_step2_start_repair else R.string.setup_step2_start,
                    )
                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.startBlePairing(force = st.isPaired) }
                }
                setupSecondaryBtn.visibility = View.VISIBLE
                setupSecondaryBtn.text = getString(R.string.setup_step2_back_token)
                setupSecondaryBtn.setOnClickListener {
                    EchoMuseRuntime.stopBlePairing()
                    EchoMuseRuntime.openSetupStep(1)
                }

                setupHelpTitle.text = getString(R.string.setup_step2_help_title)
                setupHelp.text = getString(R.string.setup_step2_help_body)
            }
            else -> {
                setupStepHeader.text = getString(R.string.setup_step3_header)
                setupTitle.text = getString(R.string.setup_step3_title, st.museName)
                setupStatus.text = getString(R.string.setup_step3_status, st.nodeId, st.linkStatusText)
                setupPrimaryBtn.text = getString(R.string.setup_step3_start)

                setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.openSetupStep(null) }
                setupSecondaryBtn.visibility = View.GONE

                setupHelpTitle.text = getString(R.string.setup_step3_help_title)
                setupHelp.text = getString(R.string.setup_step3_help_body)
            }
        }
    }

    private fun TextView.selectOption(selected: Boolean) {
        if (tag == selected) return
        tag = selected
        isSelected = selected
        setTextColor(if (selected) ink else Color.WHITE)
        background = if (selected) roundedBg(mint, 24f) else settingsButtonBackground()
    }

    private fun formatThreshold(value: Int) = String.format(Locale.ROOT, "%.2f", value / 100f)

    private fun renderSettings(st: EchoMuseUiState) {
        settingsList.visibility = if (st.wakeTuning) View.GONE else View.VISIBLE
        if (st.wakeTuning) {
            tuning.render(st)
            return
        }
        tuning.visibility = View.GONE
        val selectedChat = st.chats?.selected
        chatButton.text = when (selectedChat) {
            null -> getString(R.string.settings_chat_load_error)
            ChatTargets.MAIN -> getString(R.string.chat_main) + "  ▾"
            else -> selectedChat + "  ▾"
        }
        chatButton.isEnabled = st.isPaired && st.chats != null
        wakeSwitch.isChecked = st.wakeWordEnabled
        sensitivityRow.isEnabled = st.wakeWordEnabled
        sensitivityRow.alpha = if (st.wakeWordEnabled) 1f else 0.45f
        sensitivityValue.text = presets[st.wakeThreshold]?.let { getString(it) }
            ?: getString(R.string.settings_sensitivity_custom, formatThreshold(st.wakeThreshold))
        callLimitButton.text = getString(R.string.call_limit_value, st.callLimitMinutes)
        modeButtons.forEachIndexed { i, button -> button.selectOption((i == 1) == st.videoCallEnabled) }
        tokenStatus.text = if (st.hasSdkToken) getString(R.string.settings_token_registered) else getString(R.string.settings_token_unregistered)
        pairStatus.text = st.bleName + " • " + if (st.isPaired) st.linkStatusText else getString(R.string.settings_pair_disconnected)
    }

    private fun stillCacheKey(assets: AvatarAssets): String? {
        val file = assets.stillFile?.takeIf { it.isFile } ?: return null
        return "${assets.ownerKey}|${file.absolutePath}|${assets.revision}|${assets.stillVersion}|${file.lastModified()}|${file.length()}"
    }

    private fun ensureStillBitmapLoaded(assets: AvatarAssets) {
        val key = stillCacheKey(assets)
        if (key == loadedStillKey) return
        loadedStillKey = key
        val path = assets.stillFile?.takeIf { it.isFile }?.absolutePath
        loadedStillBitmap = if (path != null) {
            try {
                BitmapFactory.decodeFile(path)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    private fun avatarVideo() = TextureView(this).apply {
        visibility = View.GONE
        isOpaque = false
        val view = this
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                if (resumed && view.isShown) renderState(EchoMuseRuntime.state.value)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                if (view === clipTarget) clipPlayer?.let { applyAspectFitMatrix(view, it.videoWidth, it.videoHeight) }
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (view === clipTarget) releaseClip()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    /**
     * Returns the standby idle clip chosen by [idleRotator] (base idle or a variant) and keeps the
     * rotation timer scheduled, or null when the bundled avatar is not in use.
     */
    private fun currentStandbyMotionContext(): StandbyMotionContext {
        val st = EchoMuseRuntime.state.value
        return StandbyMotionContext(
            isNightMode = st.nightDimEnabled,
            isSpotifyPlaying = st.spotifyNowPlaying?.isPlaying == true,
            hourOfDay = LocalDateTime.now().hour,
        )
    }

    private fun rotatedStandbyIdleClip(): File? {
        val local = localAvatar ?: return null
        if (localAvatarAssets == null) return null
        val now = SystemClock.elapsedRealtime()
        val before = idleRotator.currentClip
        val wasActive = idleRotator.active
        val modeChanged = idleRotator.updateContext(currentStandbyMotionContext(), now)
        val name = idleRotator.start(now)
        scheduleIdleRotation()
        // Context changed while the standby clip was already on screen: swap without a black flash.
        if (modeChanged && wasActive && name != before &&
            clipTarget === standbyAvatarVideo && standbyAvatarVideo.isShown
        ) {
            Log.i(
                TAG_IDLE_ROTATION,
                "standby context " + idleRotator.mode + ": " + before + " -> " + name,
            )
            swapClipSeamlessly(standbyAvatarVideo, local.idleClipFor(name), localAvatarAssets!!)
        }
        return local.idleClipFor(name)
    }

    private val ambientLightController by lazy {
        AmbientLightNightModeController(EchoMuseRuntime.state.value.nightDimEnabled)
    }
    private var ambientLightRegistered = false
    private var lastLoggedLux: Float? = null
    private var ambientSettledZone: Int? = null
    private var ambientZoneSinceMs = 0L
    private var ambientCurrentZone: Int? = null

    private val ambientLightListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!ambientLightRegistered || event.sensor.type != Sensor.TYPE_LIGHT) return
            val lux = event.values.firstOrNull() ?: return
            if (lux.isNaN() || lux < 0f) return
            val previous = lastLoggedLux
            val zoneChanged = previous == null || luxZone(previous) != luxZone(lux)
            if (previous == null || zoneChanged ||
                kotlin.math.abs(lux - previous) >= maxOf(5f, previous * 0.2f)
            ) {
                Log.i(
                    TAG_AMBIENT_LIGHT,
                    "lux=" + lux + " zone=" + luxZoneName(luxZone(lux)) +
                        " nightMode=" + EchoMuseRuntime.state.value.nightDimEnabled +
                        " manualOverride=" + ambientLightController.manualOverrideActive,
                )
                lastLoggedLux = lux
            }
            val now = SystemClock.elapsedRealtime()
            if (ambientCurrentZone != luxZone(lux)) {
                ambientCurrentZone = luxZone(lux)
                ambientZoneSinceMs = now
            }
            applyAmbientTransition(ambientLightController.onLux(lux, now))
            logSettledAmbientZone(now)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun luxZone(lux: Float): Int = when {
        lux <= AmbientLightNightModeController.DARK_LUX_THRESHOLD -> -1
        lux >= AmbientLightNightModeController.BRIGHT_LUX_THRESHOLD -> 1
        else -> 0
    }

    private fun luxZoneName(zone: Int): String = when (zone) {
        -1 -> "dark"
        1 -> "bright"
        else -> "middle"
    }

    private fun startAmbientLightSensing() {
        if (ambientLightRegistered) return
        val manager = getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (manager == null || sensor == null) {
            Log.i(TAG_AMBIENT_LIGHT, "light sensor unavailable; manual night mode only")
            return
        }
        ambientLightController.resetSensor()
        lastLoggedLux = null
        ambientSettledZone = null
        ambientCurrentZone = null
        ambientLightRegistered = manager.registerListener(
            ambientLightListener,
            sensor,
            SensorManager.SENSOR_DELAY_NORMAL,
        )
        if (!ambientLightRegistered) {
            Log.w(TAG_AMBIENT_LIGHT, "could not register light sensor; manual night mode only")
        }
    }

    private fun stopAmbientLightSensing() {
        if (!ambientLightRegistered) return
        ambientLightRegistered = false
        getSystemService(SensorManager::class.java)?.unregisterListener(ambientLightListener)
        ambientLightController.resetSensor()
    }

    private fun evaluateAmbientLight() {
        if (!ambientLightRegistered) return
        val now = SystemClock.elapsedRealtime()
        applyAmbientTransition(ambientLightController.evaluate(now))
        logSettledAmbientZone(now)
    }

    private fun logSettledAmbientZone(nowMs: Long) {
        val zone = ambientCurrentZone ?: return
        if (zone == ambientSettledZone) return
        val required = when (zone) {
            -1 -> AmbientLightNightModeController.DARK_DEBOUNCE_MS
            1 -> AmbientLightNightModeController.BRIGHT_DEBOUNCE_MS
            else -> 0L
        }
        if (nowMs - ambientZoneSinceMs < required) return
        ambientSettledZone = zone
        Log.i(
            TAG_AMBIENT_LIGHT,
            "stable lux=" + ambientLightController.latestLux + " zone=" + luxZoneName(zone) +
                " nightMode=" + EchoMuseRuntime.state.value.nightDimEnabled +
                " manualOverride=" + ambientLightController.manualOverrideActive,
        )
    }

    private fun applyAmbientTransition(nightMode: Boolean?) {
        if (nightMode == null) return
        Log.i(
            TAG_AMBIENT_LIGHT,
            "auto night mode -> " + nightMode + " lux=" + ambientLightController.latestLux,
        )
        EchoMuseRuntime.setNightDim(nightMode)
        renderState(EchoMuseRuntime.state.value)
        refreshStandbyMotionContext()
    }

    private fun toggleNightModeManually() {
        EchoMuseRuntime.toggleNightDim()
        val enabled = EchoMuseRuntime.state.value.nightDimEnabled
        ambientLightController.onManualToggle(enabled)
        Log.i(
            TAG_AMBIENT_LIGHT,
            "manual night mode -> " + enabled + " lux=" + ambientLightController.latestLux,
        )
        renderState(EchoMuseRuntime.state.value)
        refreshStandbyMotionContext()
    }

    /** Re-evaluates night mode, Spotify playback and the 23:00 / 06:00 boundary while standby is showing. */
    private fun refreshStandbyMotionContext() {
        if (!idleRotator.active || !resumed) return
        if (clipTarget !== standbyAvatarVideo || !standbyAvatarVideo.isShown) return
        val local = localAvatar ?: return
        val assets = localAvatarAssets ?: return
        val now = SystemClock.elapsedRealtime()
        val before = idleRotator.currentClip
        if (!idleRotator.updateContext(currentStandbyMotionContext(), now)) return
        val after = idleRotator.currentClip
        scheduleIdleRotation()
        if (after != before) {
            Log.i(TAG_IDLE_ROTATION, "standby context " + idleRotator.mode + ": " + before + " -> " + after)
            swapClipSeamlessly(standbyAvatarVideo, local.idleClipFor(after), assets)
        }
    }

    private fun scheduleIdleRotation() {
        idleRotationHandler.removeCallbacks(idleRotationTick)
        if (!resumed) return
        val delay = idleRotator.millisUntilSwitch(SystemClock.elapsedRealtime()) ?: return
        idleRotationHandler.postDelayed(idleRotationTick, delay)
    }

    private fun stopIdleRotation() {
        idleRotationHandler.removeCallbacks(idleRotationTick)
        if (idleRotator.active) idleRotator.stop()
    }

    private fun onIdleRotationTick() {
        if (!idleRotator.active || !resumed) return
        val before = idleRotator.currentClip
        val after = idleRotator.advanceIfDue(SystemClock.elapsedRealtime())
        val local = localAvatar
        val assets = localAvatarAssets
        if (after != before && local != null && assets != null &&
            clipTarget === standbyAvatarVideo && standbyAvatarVideo.isShown
        ) {
            Log.i(TAG_IDLE_ROTATION, "standby idle motion: $before -> $after")
            swapClipSeamlessly(standbyAvatarVideo, local.idleClipFor(after), assets)
        }
        scheduleIdleRotation()
    }

    /**
     * Switches the looping clip on [view] without a black flash: the next clip is prepared first,
     * and only once it is ready the current player is detached and the new one takes over the same
     * surface. Falls back to [showClip] when nothing is currently playing on [view].
     */
    private fun swapClipSeamlessly(view: TextureView, file: File?, assets: AvatarAssets) {
        val current = clipPlayer
        if (current == null || view !== clipTarget || !resumed || file == null) {
            showClip(view, file, assets)
            return
        }
        if (playingClip == file && playingAssets == assets) return
        val texture = view.surfaceTexture ?: return
        cancelPendingClipSwap()
        val generation = clipSwapGeneration
        val next = MediaPlayer()
        pendingClipPlayer = next
        pendingClipFile = file
        try {
            next.setDataSource(file.absolutePath)
            next.setVolume(0f, 0f)
            next.isLooping = true
            next.setOnPreparedListener { mp ->
                if (generation != clipSwapGeneration || mp !== pendingClipPlayer) return@setOnPreparedListener
                pendingClipPlayer = null
                pendingClipFile = null
                if (!resumed || view !== clipTarget || clipPlayer !== current) {
                    mp.release()
                    return@setOnPreparedListener
                }
                val st = view.surfaceTexture
                if (st == null) {
                    mp.release()
                    return@setOnPreparedListener
                }
                try {
                    // Detach the old player first so releasing it cannot disconnect the new one.
                    current.setSurface(null)
                    current.release()
                    val surface = Surface(st)
                    try {
                        mp.setSurface(surface)
                    } finally {
                        surface.release()
                    }
                    clipPlayer = mp
                    playingClip = file
                    playingAssets = assets
                    mp.start()
                } catch (_: Exception) {
                    releaseClip()
                    showClip(view, file, assets)
                }
            }
            next.setOnErrorListener { mp, _, _ ->
                if (mp === pendingClipPlayer) {
                    pendingClipPlayer = null
                    pendingClipFile = null
                    mp.release()
                }
                true
            }
            next.setOnVideoSizeChangedListener { mp, w, h ->
                if (mp === clipPlayer) applyAspectFitMatrix(view, w, h)
            }
            next.prepareAsync()
        } catch (_: Exception) {
            if (pendingClipPlayer === next) {
                pendingClipPlayer = null
                pendingClipFile = null
            }
            try {
                next.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun cancelPendingClipSwap() {
        clipSwapGeneration++
        val pending = pendingClipPlayer
        pendingClipPlayer = null
        pendingClipFile = null
        try {
            pending?.release()
        } catch (_: Exception) {
        }
    }

    private fun showClip(view: TextureView, file: File?, assets: AvatarAssets) {
        // A seamless swap to this same clip is already being prepared; let it finish.
        if (pendingClipPlayer != null && file != null && pendingClipFile == file &&
            view === clipTarget && playingAssets == assets
        ) {
            view.visibility = View.VISIBLE
            return
        }
        cancelPendingClipSwap()
        view.visibility = if (file == null) View.GONE else View.VISIBLE
        if (view === clipTarget && playingClip == file && playingAssets == assets) return
        releaseClip()
        if (!resumed || file == null) return
        val texture = view.surfaceTexture ?: return
        val player = MediaPlayer()
        clipPlayer = player
        clipTarget = view
        playingClip = file
        playingAssets = assets
        try {
            player.setDataSource(file.absolutePath)
            val surface = Surface(texture)
            try {
                player.setSurface(surface)
            } finally {
                surface.release()
            }
            player.setVolume(0f, 0f)
            player.isLooping = true
            player.setOnVideoSizeChangedListener { mp, w, h ->
                if (mp === clipPlayer) applyAspectFitMatrix(view, w, h)
            }
            player.setOnPreparedListener { if (it === clipPlayer) it.start() }
            player.setOnErrorListener { mp, _, _ ->
                if (mp === clipPlayer) releaseClip()
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            releaseClip()
        }
    }

    private fun releaseClip() {
        cancelPendingClipSwap()
        val player = clipPlayer
        clipPlayer = null
        clipTarget = null
        playingClip = null
        playingAssets = null
        player?.release()
    }

    private fun applyAspectFitMatrix(view: TextureView, videoW: Int, videoH: Int) {
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val videoAspect = videoW.toFloat() / videoH.toFloat()
        val viewAspect = vw / vh
        val scaleX: Float
        val scaleY: Float
        if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }
        val m = Matrix()
        m.setScale(scaleX, scaleY, vw / 2f, vh / 2f)
        view.setTransform(m)
    }

    /** CENTER_CROP for TextureView: scale uniformly so the video fills the view, cropping overflow. */
    private fun applyAspectFillMatrix(view: TextureView, videoW: Int, videoH: Int) {
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val videoAspect = videoW.toFloat() / videoH.toFloat()
        val viewAspect = vw / vh
        val scaleX: Float
        val scaleY: Float
        if (videoAspect > viewAspect) {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        }
        val m = Matrix()
        m.setScale(scaleX, scaleY, vw / 2f, vh / 2f)
        view.setTransform(m)
    }

    private fun roundedOutline(radiusPx: Float): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private fun roundedBg(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int = 0,
        strokeWidthPx: Int = 0,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun setFrame(view: View, top: Int? = null, height: Int? = null, width: Int? = null) {
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        var changed = false
        if (top != null && lp.topMargin != top) { lp.topMargin = top; changed = true }
        if (height != null && lp.height != height) { lp.height = height; changed = true }
        if (width != null && lp.width != width) { lp.width = width; changed = true }
        if (changed) view.layoutParams = lp
    }

    private fun renderPowerCard(st: EchoMuseUiState) {
        if (!::powerCard.isInitialized) return
        val power: HomePowerInfo? = st.homePower
        if (power == null || !power.hasAny) {
            if (powerCard.visibility != View.GONE) powerCard.visibility = View.GONE
            return
        }
        if (powerCard.visibility != View.VISIBLE) powerCard.visibility = View.VISIBLE
        powerCard.alpha = if (st.nightDimEnabled) 0.72f else 1f
        fun setPower(view: TextView, watts: Double?) {
            val text = formatWatts(watts) + " W"
            if (view.text.toString() != text) view.text = text
        }
        setPower(powerWindowsView, power.windowsW)
        setPower(powerSteamView, power.steamMachineW)
        setPower(powerUbuntuView, power.ubuntuW)
        setPower(powerPs5View, power.ps5W)
    }

    private fun buildSpotifyModeLayout(): FrameLayout = FrameLayout(this).apply {
        visibility = View.GONE
        setBackgroundColor(0xFF101820.toInt())
        isClickable = true
        spotifyModeBackdrop = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.18f
        }
        addView(spotifyModeBackdrop, MATCH_PARENT, MATCH_PARENT)
        addView(View(context).apply { setBackgroundColor(0x660C1420) }, MATCH_PARENT, MATCH_PARENT)
        place(label("Spotify", 26, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(0xFF1DB954.toInt())
        }, 40, 20, 240, 48)
        lyricsToggle = label("", 17, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                lyricsEnabled = !lyricsEnabled
                lyricsJob?.cancel()
                lyricsItemId = null
                getSharedPreferences("spotify_mode", MODE_PRIVATE).edit().putBoolean("lyrics", lyricsEnabled).apply()
                renderSpotifyMode(EchoMuseRuntime.state.value.spotifyNowPlaying)
            }
        }
        place(lyricsToggle, 700, 20, 150, 50)
        wordSyncToggle = label("", 16, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                wordSyncEnabled = !wordSyncEnabled
                lyricsJob?.cancel()
                lyricsItemId = null
                getSharedPreferences("spotify_mode", MODE_PRIVATE).edit().putBoolean("word_sync", wordSyncEnabled).apply()
                renderSpotifyMode(EchoMuseRuntime.state.value.spotifyNowPlaying)
            }
        }
        place(wordSyncToggle, 500, 20, 180, 50)
        place(roundButton(R.drawable.ic_close, getString(R.string.cd_exit_spotify_mode)) {
            setSpotifyMode(false)
        }.apply { text = ""; contentDescription = getString(R.string.cd_exit_spotify_mode) }, 882, 20, 54, 54)
        spotifyModeArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg(0x33FFFFFF, 16f)
            outlineProvider = roundedOutline(16f)
            clipToOutline = true
            setImageBitmap(spotifyArtBitmap)
        }
        place(spotifyModeArt, 42, 86, 290, 290)
        spotifyModeTitle = label("", 30, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        place(spotifyModeTitle, 42, 381, 292, 54)
        spotifyModeArtist = label("", 19).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(0xFFD4DDF0.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        place(spotifyModeArtist, 42, 435, 292, 32)
        lyricsScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            background = roundedBg(0x22000000, 16f)
        }
        lyricsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 14, 24, 14)
        }
        lyricsScroll.addView(lyricsList)
        place(lyricsScroll, 372, 86, 552, 274)
        lyricsCreditView = label("", 12).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(0xFFB8C6E0.toInt())
        }
        place(lyricsCreditView, 380, 361, 536, 23)
        place(View(context).apply { background = roundedBg(0x55FFFFFF, 4f) }, 388, 389, 520, 6)
        spotifyModeFill = View(context).apply { background = roundedBg(0xFF1DB954.toInt(), 4f) }
        place(spotifyModeFill, 388, 389, 0, 6)
        spotifyModeTime = label("", 16).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        place(spotifyModeTime, 388, 400, 520, 25)
        place(spotifyControlButton("|◀", getString(R.string.cd_spotify_previous)) {
            EchoMuseRuntime.spotifyPrevious()
        }, 494, 431, 88, 42)
        spotifyModePlay = spotifyControlButton("▶", getString(R.string.cd_spotify_play_pause)) {
            EchoMuseRuntime.spotifyTogglePlayPause()
        }
        place(spotifyModePlay, 606, 427, 92, 48)
        place(spotifyControlButton("▶|", getString(R.string.cd_spotify_next)) {
            EchoMuseRuntime.spotifyNext()
        }, 722, 431, 88, 42)
    }

    private fun setSpotifyMode(enabled: Boolean) {
        if (!::spotifyModeContainer.isInitialized || spotifyMode == enabled) return
        if (enabled && slideshowMode) setSlideshowMode(false)
        spotifyMode = enabled
        walk.stop()
        if (!enabled) {
            lyricsJob?.cancel()
            lyricsItemId = null
            lyricLines = emptyList()
            lyricViews = emptyList()
            highlightedLyric = -2
            lyricsList.removeAllViews()
        }
        renderState(EchoMuseRuntime.state.value)
    }

    private fun renderSpotifyMode(track: SpotifyNowPlaying?) {
        if (!::spotifyModeContainer.isInitialized) return
        if (spotifyModeLyricsLayout != lyricsEnabled) {
            spotifyModeLyricsLayout = lyricsEnabled
            setFrame(spotifyModeArt, top = if (lyricsEnabled) 86 else 78,
                width = if (lyricsEnabled) 290 else 320, height = if (lyricsEnabled) 290 else 320)
            spotifyModeTitle.translationX = if (lyricsEnabled) 0f else 346f
            spotifyModeArtist.translationX = if (lyricsEnabled) 0f else 346f
            setFrame(spotifyModeTitle, top = if (lyricsEnabled) 381 else 120,
                width = if (lyricsEnabled) 292 else 520, height = if (lyricsEnabled) 54 else 90)
            setFrame(spotifyModeArtist, top = if (lyricsEnabled) 435 else 212,
                width = if (lyricsEnabled) 292 else 520, height = if (lyricsEnabled) 32 else 44)
            spotifyModeTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, if (lyricsEnabled) 30f else 38f)
        }
        val toggleText = getString(if (lyricsEnabled) R.string.lyrics_on else R.string.lyrics_off)
        if (lyricsToggle.text.toString() != toggleText) lyricsToggle.text = toggleText
        lyricsToggle.background = roundedBg(if (lyricsEnabled) 0x5530B85A else 0x33FFFFFF, 20f)
        val wordLabel = getString(if (wordSyncEnabled) R.string.word_sync_on else R.string.word_sync_off)
        if (wordSyncToggle.text.toString() != wordLabel) {
            wordSyncToggle.text = wordLabel
            wordSyncToggle.background = roundedBg(if (wordSyncEnabled) 0x5530B85A else 0x33FFFFFF, 20f)
        }
        wordSyncToggle.visibility = if (lyricsEnabled) View.VISIBLE else View.GONE
        lyricsScroll.visibility = if (lyricsEnabled) View.VISIBLE else View.GONE
        lyricsCreditView.visibility = if (lyricsEnabled) View.VISIBLE else View.GONE
        spotifyModeTitle.text = track?.trackName ?: getString(R.string.spotify_no_track)
        spotifyModeArtist.text = track?.artistName.orEmpty()
        spotifyModePlay.text = if (track?.isPlaying == true) "❚❚" else "▶"
        spotifyModePlay.background = roundedBg(0xFF1DB954.toInt(), 22f)
        spotifyModePlay.setTextColor(0xFF072E36.toInt())
        val position = if (track == null) 0L else {
            val elapsed = if (track.isPlaying) (System.currentTimeMillis() - track.updatedAtMs).coerceAtLeast(0L) else 0L
            (track.progressMs + elapsed).coerceIn(0L, track.durationMs.coerceAtLeast(0L))
        }
        val fraction = if (track != null && track.durationMs > 0) position.toFloat() / track.durationMs else 0f
        setFrame(spotifyModeFill, width = (520 * fraction).toInt())
        spotifyModeTime.text = if (track != null && track.durationMs > 0) {
            formatTrackTime(position) + " / " + formatTrackTime(track.durationMs)
        } else ""
        if (track?.artworkUrl == spotifyArtUrl && spotifyArtBitmap != null && spotifyModeArt.drawable == null) {
            spotifyModeArt.setImageBitmap(spotifyArtBitmap)
            spotifyModeBackdrop.setImageBitmap(spotifyArtBitmap)
        }
        loadSpotifyArtwork(track?.artworkUrl)
        val id = track?.itemId?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,64}")) }
        val requestKey = track?.let { it.itemId ?: "${it.trackName}|${it.artistName}|${it.durationMs}" } ?: ""
        if (lyricsEnabled && requestKey != lyricsItemId) {
            lyricsJob?.cancel()
            lyricsItemId = requestKey
            lyricLines = emptyList()
            lyricViews = emptyList()
            highlightedLyric = -2
            lyricsCreditView.text = ""
            geniusFallbackTrack = null
            lyricsMessage = getString(if (track == null) R.string.spotify_no_lyrics else R.string.lyrics_loading)
            showLyricLines()
            if (track != null) {
                val preferWordSync = wordSyncEnabled
                lyricsJob = uiScope.launch {
                    val result = withContext(Dispatchers.IO) { LrclibLyricsClient.find(track) }
                    if (lyricsItemId != requestKey) return@launch
                    if (result is LrclibResult.Found && preferWordSync) {
                        setLrclibLyrics(result)
                        showLyricLines()
                        updateLyricHighlight(position)
                    }
                    val dbResult = if (result == LrclibResult.NotFound ||
                        (preferWordSync && result is LrclibResult.Found)) {
                        withContext(Dispatchers.IO) { LyricsDbClient.find(track) }
                    } else null
                    if (lyricsItemId != requestKey) return@launch
                    if (result is LrclibResult.Found && preferWordSync &&
                        (dbResult !is LyricsDbResult.Found || dbResult.lines.none { it.words.size > 1 })) return@launch
                    val localLines = if (result !is LrclibResult.Found && dbResult !is LyricsDbResult.Found && id != null) {
                        withContext(Dispatchers.IO) {
                            try {
                                val file = getExternalFilesDir("lyrics")?.resolve(id + ".lrc")
                                if (file != null && file.isFile && file.length() <= 256_000)
                                    parseSpotifyLyrics(file.readText(Charsets.UTF_8))
                                else emptyList()
                            } catch (_: Exception) { emptyList() }
                        }
                    } else emptyList()
                    if (lyricsItemId != requestKey) return@launch
                    lyricsMessage = null
                    val useWordTiming = preferWordSync && dbResult is LyricsDbResult.Found &&
                        dbResult.lines.any { it.words.size > 1 }
                    if (result is LrclibResult.Found && !useWordTiming) {
                        setLrclibLyrics(result)
                    } else if (dbResult is LyricsDbResult.Found) {
                        lyricLines = if (dbResult.lines.isNotEmpty()) dbResult.lines.map { line ->
                            val words = line.words.map { LyricWord(it.startMs, it.lengthMs, it.text) }
                            LyricLine(words.minOf { it.startMs }, words.joinToString("") { it.text }, words)
                        } else dbResult.plain.orEmpty().lineSequence().filter { it.isNotBlank() }
                            .map { LyricLine(null, it.trim()) }.toList()
                        lyricsCreditView.text = "LyricsDB"
                        lyricsCreditView.contentDescription = lyricsCreditView.text
                    } else if (localLines.isNotEmpty()) {
                        lyricLines = localLines
                    } else {
                        if (result == LrclibResult.NotFound && dbResult == LyricsDbResult.NotFound) geniusFallbackTrack = track
                        lyricsMessage = getString(when {
                            dbResult == LyricsDbResult.RateLimited -> R.string.lyrics_rate_limited
                            dbResult == LyricsDbResult.NetworkError -> R.string.lyrics_network_error
                            else -> when (result) {
                            LrclibResult.Instrumental -> R.string.lyrics_instrumental
                            LrclibResult.RateLimited -> R.string.lyrics_rate_limited
                            LrclibResult.NetworkError -> R.string.lyrics_network_error
                            else -> R.string.spotify_no_lyrics
                            }
                        })
                    }
                    showLyricLines()
                    updateLyricHighlight(position)
                }
            }
        }
        if (lyricsEnabled) updateLyricHighlight(position)
    }

    private fun setLrclibLyrics(result: LrclibResult.Found) {
        val synced = result.synced?.let(::parseSpotifyLyrics).orEmpty()
        lyricLines = synced.ifEmpty {
            result.plain.orEmpty().lineSequence().filter { it.isNotBlank() }
                .map { LyricLine(null, it.trim()) }.toList()
        }
        lyricsCreditView.text = "LRCLIB"
        lyricsCreditView.contentDescription = lyricsCreditView.text
    }

    private fun showLyricLines() {
        lyricsList.removeAllViews()
        highlightedLyric = -2
        highlightedWord = -2
        completedWords = -1
        hasWordTiming = lyricLines.any { it.words.isNotEmpty() }
        if (lyricLines.isEmpty()) {
            lyricsList.addView(label(lyricsMessage ?: getString(R.string.spotify_no_lyrics), 20).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(0xFFB8C6E0.toInt())
            }, LinearLayout.LayoutParams(MATCH_PARENT, 60))
            lyricViews = emptyList()
            geniusFallbackTrack?.let { track ->
                lyricsList.addView(spotifyControlButton(
                    getString(R.string.lyrics_search_genius),
                    getString(R.string.lyrics_search_genius)
                ) { openGeniusSearch(track) }, LinearLayout.LayoutParams(MATCH_PARENT, 48))
            }
        } else {
            lyricViews = lyricLines.map { line ->
                label(line.text.ifEmpty { " " }, 24, true).apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setPadding(0, 8, 0, 8)
                    setTextColor(0xFFB8C6E0.toInt())
                }.also { lyricsList.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
            }
        }
        lyricsScroll.scrollTo(0, 0)
    }

    private fun openGeniusSearch(track: SpotifyNowPlaying) {
        val uri = Uri.Builder().scheme("https").authority("genius.com").path("search")
            .appendQueryParameter("q", "${track.trackName} ${track.primaryArtist ?: track.artistName}")
            .build()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.lyrics_no_browser, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.lyrics_no_browser, Toast.LENGTH_LONG).show()
        }
    }

    private fun updateLyricHighlight(position: Long) {
        if (lyricViews.isEmpty()) return
        val index = activeLyricIndex(lyricLines, position)
        if (index != highlightedLyric) {
            val previous = highlightedLyric
            if (previous in lyricViews.indices) {
                lyricViews[previous].text = lyricLines[previous].text
                lyricViews[previous].setTextColor(0xFFB8C6E0.toInt())
            }
            highlightedLyric = index
            highlightedWord = -2
            completedWords = -1
            if (index >= 0) {
                val view = lyricViews[index]
                view.setTextColor(if (lyricLines[index].words.isEmpty()) 0xFF1ED760.toInt() else 0xFFB8C6E0.toInt())
                lyricsScroll.smoothScrollTo(0, (view.top - lyricsScroll.height / 3).coerceAtLeast(0))
            }
        }
        if (index < 0) return
        val line = lyricLines[index]
        if (line.words.isEmpty()) return
        val active = line.words.indexOfLast { word ->
            word.startMs <= position && (word.lengthMs == 0L || position < word.startMs + word.lengthMs)
        }
        val completed = line.words.count { it.startMs + it.lengthMs <= position }
        if (active == highlightedWord && completed == completedWords) return
        highlightedWord = active
        completedWords = completed
        val styled = SpannableStringBuilder(line.text)
        var offset = 0
        line.words.forEachIndexed { i, word ->
            val end = offset + word.text.length
            if (end <= styled.length && end > offset) {
                val color = when {
                    i == active -> 0xFF1ED760.toInt()
                    word.startMs + word.lengthMs <= position -> 0xFFFFFFFF.toInt()
                    else -> 0xFFB8C6E0.toInt()
                }
                styled.setSpan(ForegroundColorSpan(color), offset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            offset = end
        }
        lyricViews[index].text = styled
    }

    private fun renderSpotifyCard(st: EchoMuseUiState) {
        if (!::spotifyCard.isInitialized) return
        val track = st.spotifyNowPlaying
        if (track == null) {
            if (spotifyCard.visibility != View.GONE) spotifyCard.visibility = View.GONE
            if (spotifyCompactApplied != false) {
                spotifyCompactApplied = false
                clockTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, 144f)
                setFrame(clockTextView, height = 170)
                dateTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26f)
                setFrame(dateTextView, top = 157, height = 42)
                updateClockText()
            }
            if (pinnedNoticeView.visibility != View.VISIBLE) pinnedNoticeView.visibility = View.VISIBLE
            return
        }
        if (spotifyCompactApplied != true) {
            spotifyCompactApplied = true
            clockTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, 100f)
            setFrame(clockTextView, height = 108)
            dateTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20f)
            setFrame(dateTextView, top = 106, height = 32)
            updateClockText()
        }
        val noticeVisibility = if (st.linkConnected) View.GONE else View.VISIBLE
        if (pinnedNoticeView.visibility != noticeVisibility) pinnedNoticeView.visibility = noticeVisibility
        if (spotifyCard.visibility != View.VISIBLE) spotifyCard.visibility = View.VISIBLE
        spotifyCard.alpha = if (st.nightDimEnabled) 0.72f else 1f
        if (spotifyTitleView.text.toString() != track.trackName) spotifyTitleView.text = track.trackName
        if (spotifyArtistView.text.toString() != track.artistName) spotifyArtistView.text = track.artistName
        updateSpotifyControls(track.isPlaying)
        applySpotifyProgress(track)
        loadSpotifyArtwork(track.artworkUrl)
        if (spotifyMode) renderSpotifyMode(track)
    }

    private fun applySpotifyProgress(track: SpotifyNowPlaying) {
        val elapsed = if (track.isPlaying) (System.currentTimeMillis() - track.updatedAtMs).coerceAtLeast(0L) else 0L
        val rawPosition = track.progressMs + elapsed
        val position = if (track.durationMs > 0L) rawPosition.coerceIn(0L, track.durationMs) else rawPosition.coerceAtLeast(0L)
        val fraction = if (track.durationMs > 0L) (position.toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f
        setFrame(spotifyProgressFill, width = (326f * fraction).toInt())
        val timeText = if (track.durationMs > 0L) {
            "${formatTrackTime(position)} / ${formatTrackTime(track.durationMs)}"
        } else {
            ""
        }
        if (spotifyTimeView.text.toString() != timeText) spotifyTimeView.text = timeText
    }

    private fun formatTrackTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun updateSpotifyProgress() {
        if (spotifyMode && ::spotifyModeContainer.isInitialized && spotifyModeContainer.isShown) {
            renderSpotifyMode(EchoMuseRuntime.state.value.spotifyNowPlaying)
        }
        if (!::spotifyCard.isInitialized || spotifyCard.visibility != View.VISIBLE) return
        val track = EchoMuseRuntime.state.value.spotifyNowPlaying ?: return
        applySpotifyProgress(track)
    }

    private fun spotifyControlButton(symbol: String, description: String, action: () -> Unit) = label(symbol, 16, true).apply {
        background = roundedBg(0x24FFFFFF, 14f)
        gravity = Gravity.CENTER
        isClickable = true
        contentDescription = description
        setOnClickListener { action() }
    }

    private fun updateSpotifyControls(playing: Boolean) {
        if (spotifyControlsPlaying == playing) return
        spotifyControlsPlaying = playing
        spotifyDotView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (playing) 0xFF1DB954.toInt() else 0x88FFFFFF.toInt())
        }
        spotifyPrevBtn.background = roundedBg(0x24FFFFFF, 14f)
        spotifyNextBtn.background = roundedBg(0x24FFFFFF, 14f)
        spotifyPlayBtn.text = if (playing) "\u275A\u275A" else "\u25B6"
        spotifyPlayBtn.background = roundedBg(if (playing) 0x38FFFFFF else 0xFF1DB954.toInt(), 14f)
        spotifyPlayBtn.setTextColor(if (playing) Color.WHITE else 0xFF072E36.toInt())
    }

    private fun loadSpotifyArtwork(url: String?) {
        if (url == spotifyArtUrl) {
            if (spotifyArtBitmap != null && spotifyArtView.drawable == null) spotifyArtView.setImageBitmap(spotifyArtBitmap)
            return
        }
        spotifyArtUrl = url
        spotifyArtBitmap = null
        spotifyArtView.setImageDrawable(null)
        if (::spotifyModeArt.isInitialized) {
            spotifyModeArt.setImageDrawable(null)
            spotifyModeBackdrop.setImageDrawable(null)
        }
        if (url.isNullOrBlank()) return
        spotifyArtExecutor.execute {
            val bitmap = try {
                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                try {
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (spotifyArtUrl != url || isDestroyed) return@runOnUiThread
                if (bitmap != null) {
                    spotifyArtBitmap = bitmap
                    spotifyArtView.setImageBitmap(bitmap)
                    if (::spotifyModeArt.isInitialized) {
                        spotifyModeArt.setImageBitmap(bitmap)
                        spotifyModeBackdrop.setImageBitmap(bitmap)
                    }
                } else {
                    // Allow a retry on the next render.
                    spotifyArtUrl = null
                }
            }
        }
    }
}

internal fun parseCallLimitMinutes(text: String): Int? =
    text.toIntOrNull()?.takeIf { it in 1..60 }



