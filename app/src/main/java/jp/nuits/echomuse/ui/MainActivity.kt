package jp.nuits.echomuse.ui

import android.Manifest
import jp.nuits.echomuse.R
import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import jp.nuits.echomuse.service.ChatTargets
import java.io.File
import kotlinx.coroutines.CoroutineExceptionHandler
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
import jp.nuits.echomuse.service.EchoMuseService
import jp.nuits.echomuse.service.EchoMuseUiState
import jp.nuits.echomuse.service.ErrorSeverity
import jp.nuits.echomuse.service.MediaAccessService
import jp.nuits.echomuse.service.ScreenStage
import jp.nuits.echomuse.service.Turn
import jp.nuits.echomuse.service.callTurn
import jp.nuits.muse.protocol.AvatarAssets
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast
import jp.nuits.echomuse.service.ChatAction
import jp.nuits.muse.protocol.CommandFailure
import java.net.HttpURLConnection
import java.net.URL
import jp.nuits.echomuse.service.LocalCommandStatus
import jp.nuits.echomuse.service.HomePowerInfo
import jp.nuits.echomuse.service.SpotifyNowPlaying
import jp.nuits.echomuse.service.LyricsDbClient
import jp.nuits.echomuse.service.LyricsDbResult
import jp.nuits.echomuse.service.formatWatts
import jp.nuits.echomuse.service.WeatherIcon
import jp.nuits.echomuse.service.WeatherInfo
import jp.nuits.echomuse.service.weatherIconFor
import jp.nuits.echomuse.service.WakeTest
import jp.nuits.muse.protocol.GadgetStateStore
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : Activity() {
    private val uiExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("EchoMuse", "Unhandled UI coroutine exception", throwable)
    }
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + uiExceptionHandler)
    private var clockJob: Job? = null

    private lateinit var rootFrame: FrameLayout
    private var commandBanner: TextView? = null
    private lateinit var dimScrimView: View

    private lateinit var standbyContainer: FrameLayout
    private lateinit var suspendedPanel: FrameLayout
    private lateinit var callContainer: FrameLayout
    private lateinit var setupContainer: FrameLayout
    private lateinit var settings: SettingsView
    private lateinit var voiceFlow: VoiceFlow
    private lateinit var tokenEntry: TokenEntryView

    private lateinit var micState: TextView
    private lateinit var talk: TextView
    private lateinit var walk: StandbyMotion
    private lateinit var clockTextView: TextView
    private lateinit var dateTextView: TextView
    private lateinit var pinnedNoticeView: TextView
    private lateinit var standbyNightBtn: TextView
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
    private lateinit var lyricsScroll: LyricsScrollView
    private lateinit var lyricsList: LinearLayout
    private lateinit var lyricsCreditView: TextView
    private var lyricsMessage: String? = null
    private var spotifyMode = false
    private var spotifyModeLyricsLayout: Boolean? = null
    private var lyricsEnabled = true
    private var lyricsItemId: String? = null
    private var lyricsJob: Job? = null
    private var lyricLines = emptyList<LyricLine>()
    private var lyricViews = emptyList<TextView>()
    private var highlightedLyric = -2
    private var hasTimedLyrics = false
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
    private lateinit var standbyRing: MuseRingView
    private lateinit var standbyPrimaryCard: FrameLayout
    private lateinit var standbyAvatarImage: ImageView
    private lateinit var standbyAvatarVideo: TextureView
    private lateinit var standbyPrimaryTitle: TextView

    private lateinit var callView: CallView
    private lateinit var callLiveVideoView: TextureView
    private lateinit var callLiveVideoCover: View
    private lateinit var callClipShade: View

    private var loadedStillKey: String? = null
    private var loadedStillBitmap: Bitmap? = null
    private var faceJob: Job? = null
    private lateinit var callAvatarVideo: TextureView
    private var clipPlayer: MediaPlayer? = null
    private var clipTarget: TextureView? = null
    private var playingClip: File? = null
    private var playingAssets: AvatarAssets? = null
    private var localAvatar: LocalAvatarAssets.Files? = null
    private var localAvatarAssets: AvatarAssets? = null
    private val idleRotator = IdleMotionRotator()
    private val ambientController by lazy { AmbientLightNightModeController(EchoMuseRuntime.state.value.nightDimEnabled) }
    private var lightRegistered = false
    private val lightListener = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(event: android.hardware.SensorEvent) {
            if (event.sensor.type != android.hardware.Sensor.TYPE_LIGHT) return
            val lux = event.values.firstOrNull() ?: return
            ambientController.onLux(lux, SystemClock.elapsedRealtime())?.let(EchoMuseRuntime::setNightDim)
        }
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
    }
    private fun startLightSensor() {
        val manager = getSystemService(android.hardware.SensorManager::class.java) ?: return
        val sensor = manager.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT) ?: return
        if (!lightRegistered) lightRegistered = manager.registerListener(lightListener, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
    }
    private fun stopLightSensor() {
        if (lightRegistered) getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(lightListener)
        lightRegistered = false
        ambientController.resetSensor()
    }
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

    private lateinit var chatLabel: TextView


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
                if (resumed && spotifyMode && lyricsEnabled && hasTimedLyrics &&
                    ::spotifyModeContainer.isInitialized && spotifyModeContainer.isShown && track != null) {
                    val elapsed = if (track.isPlaying) (System.currentTimeMillis() - track.updatedAtMs).coerceAtLeast(0L) else 0L
                    updateLyricHighlight((track.progressMs + elapsed).coerceIn(0L, track.durationMs.coerceAtLeast(0L)))
                    if (track.isPlaying) awaitLyricsFrame() else delay(250L)
                } else delay(500L)
            }
        }
        clockJob = uiScope.launch {
            while (isActive) {
                updateClockText()
                ambientController.evaluate(SystemClock.elapsedRealtime())?.let(EchoMuseRuntime::setNightDim)
                updateLocalIdle()
                updateSpotifyProgress()
                walk.tick(standbyContainer.isShown && !spotifyMode && !slideshowMode && hasWindowFocus() && !settings.isOpen && !voiceFlow.isOpen,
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
        startLightSensor()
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(this, MediaAccessService::class.java).flattenToString(),
                )
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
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
        when {
            tokenEntry.isOpen -> return tokenEntry.close()
            spotifyMode -> { setSpotifyMode(false); return }
            slideshowMode -> { setSlideshowMode(false); return }
            voiceFlow.isOpen -> return voiceFlow.close()
            settings.isOpen -> return settings.back()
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
                // Ignore Back on STANDBY so the resident display never leaves the screen.
                return
            }
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onPause() {
        stopLightSensor()
        idleRotator.stop()
        stopSlideshowTimer()
        releaseWallpaperVideo()
        resumed = false
        voiceFlow.close()
        settings.pause()
        EchoMuseRuntime.commandPermissions.openSettings = null
        super.onPause()
        walk.stop()
        releaseClip()
    }

    override fun onDestroy() {
        releaseClip()
        EchoMuseRuntime.attachVideoSurface(null)
        callLiveSurface?.release()
        callLiveSurface = null
        clockJob?.cancel()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun applyImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            // Android 9-10 (Fire OS 7) has no WindowInsetsController
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                )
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
        // The window may still be portrait here, so take the landscape size from the physical display.
        val screen = android.graphics.Point().also {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(it)
        }
        val screenW = maxOf(screen.x, screen.y)
        val screenH = minOf(screen.x, screen.y)
        val uiScale = minOf(screenW / 960f, screenH / 480f)
        extraH = (kotlin.math.ceil(screenH / uiScale).toInt() - 480).coerceAtLeast(0)
        val stage = FrameLayout(this).apply {
            pivotX = 0f
            pivotY = 0f
            scaleX = uiScale
            scaleY = uiScale
            translationX = (screenW - 960 * uiScale) / 2f
        }

        standbyContainer = buildStandbyLayout()
        callContainer = buildCallLayout()
        setupContainer = buildSetupLayout()
        suspendedPanel = buildSuspendedLayout()
        lyricsEnabled = getSharedPreferences("spotify_mode", MODE_PRIVATE).getBoolean("lyrics", true)
        wordSyncEnabled = getSharedPreferences("spotify_mode", MODE_PRIVATE).getBoolean("word_sync", true)
        slideshowContainer = buildSlideshowLayout()
        spotifyModeContainer = buildSpotifyModeLayout()
        val engine = EchoMuseRuntime.requireWakeEngine()
        val syncOverlay = {
            if (!rendering) {
                if (resumed) renderState(EchoMuseRuntime.state.value) else if (hasOpenOverlay()) releaseClip()
            }
        }
        tokenEntry = TokenEntryView(this, onOpenChanged = syncOverlay)
        settings = SettingsView(
            this, uiScope, engine, flow = { voiceFlow }, enterToken = tokenEntry::open, onOpenChanged = syncOverlay,
        )
        voiceFlow = VoiceFlow(this, uiScope, engine, onOpenChanged = syncOverlay) { exit ->
            when (exit) {
                VoiceFlow.Exit.BACK -> settings.render(EchoMuseRuntime.state.value)
                VoiceFlow.Exit.VOICES -> settings.open(SettingsView.Page.VOICES)
                VoiceFlow.Exit.TRY -> settings.open(SettingsView.Page.TRY)
                VoiceFlow.Exit.HOME -> settings.close()
            }
        }

        dimScrimView = View(this).apply {
            setBackgroundColor(0x66000000)
            visibility = View.GONE
            isClickable = false
        }

        stage.addView(standbyContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(callContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(setupContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(suspendedPanel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(slideshowContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(spotifyModeContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        for (overlay in listOf(settings, voiceFlow, tokenEntry)) {
            stage.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        rootFrame.addView(stage, FrameLayout.LayoutParams(960, 480 + extraH))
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

    // Extra design-space height on panels taller than 2:1 (0 on the Echo Show, 83 on a 1024x600 Fire 7).
    private var extraH = 0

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
        place(roundButton(R.drawable.ic_gear, getString(R.string.cd_settings)) {
            settings.open()
        }, 866, 24, 54, 54)
        place(label(getString(R.string.suspended_title), 46, true), 0, 91 + extraH / 2, 960, 66)
        place(label(getString(R.string.suspended_subtitle), 30), 0, 170 + extraH / 2, 960, 54)
        place(label("muse.ai", 88, true).apply { setTextColor(mint) }, 0, 230 + extraH / 2, 960, 114)
        place(label(getString(R.string.suspended_footer), 24), 0, 383 + extraH / 2, 960, 48)
    }

    private fun buildStandbyLayout() = FrameLayout(this).apply {
        val lake = ImageView(context).apply {
            setImageResource(R.drawable.lake)
            scaleType = ImageView.ScaleType.CENTER_CROP
            translationX = 55f
        }
        place(lake, -67, -34, 1094, 548 + extraH)
        val shade = View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x000A1536, 0x9E0A1536.toInt(), 0xBB0B1639.toInt()))
            alpha = 0f
        }
        place(shade, 240, 0, 720, 480 + extraH)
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
        standbyNightBtn = roundButton(R.drawable.ic_moon, getString(R.string.cd_night_mode)) {
            EchoMuseRuntime.toggleNightDim()
            ambientController.onManualToggle(EchoMuseRuntime.state.value.nightDimEnabled)
        }
        panel.place(standbyNightBtn, 242, 28, 54, 54)
        standbySlideshowBtn = roundButton(R.drawable.ic_slideshow, getString(R.string.cd_slideshow_mode)) { setSlideshowMode(true) }
        panel.place(standbySlideshowBtn, 306, 28, 54, 54)
        val spotifyModeBtn = roundButton(R.drawable.ic_music_note, getString(R.string.cd_spotify_mode)) { setSpotifyMode(true) }
        panel.place(spotifyModeBtn, 370, 28, 54, 54)
        val gear = roundButton(R.drawable.ic_gear, getString(R.string.cd_settings)) {
            walk.stop()
            settings.open()
        }
        panel.place(gear, 434, 28, 54, 54)
        val clock = FrameLayout(context).apply {
            clockTextView = label("", 144).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                letterSpacing = -0.04f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }
            place(clockTextView, 0, 0, 420, 170)
            dateTextView = label("", 26).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            place(dateTextView, 9, 157, 410, 42)
            pinnedNoticeView = label("", 17).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            place(pinnedNoticeView, 9, 200, 426, 56)
            spotifyCard = FrameLayout(context).apply {
                visibility = View.GONE
                background = roundedBg(0x780D1528, 18f, 0x33FFFFFF, 1)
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
        panel.place(clock, 35, 105 + extraH / 2, 440, 256)
        clock.pivotY = 105f
        clock.pivotX = 172f
        val powerPanel = FrameLayout(context)
        panel.place(powerPanel, 110, 372 + extraH, 365, 54)
        powerCard = FrameLayout(context).apply {
            visibility = View.GONE
            background = roundedBg(0x780D1528, 18f, 0x33FFFFFF, 1)
        }
        powerPanel.addView(powerCard, MATCH_PARENT, MATCH_PARENT)
        fun powerColumn(title: String, x: Int): TextView {
            powerCard.place(label(title, 11), x, 6, 91, 16)
            return label("-- W", 18, true).also { powerCard.place(it, x, 22, 91, 26) }
        }
        powerWindowsView = powerColumn("Windows", 0)
        powerSteamView = powerColumn("Steam", 91)
        powerUbuntuView = powerColumn("Ubuntu", 182)
        powerPs5View = powerColumn("PS5", 273)
        val portrait = FrameLayout(context).apply {
            background = roundedBg(0x17FFFFFF, 224f)
        }
        panel.place(portrait, 496, 16 + extraH / 2, 448, 448)
        val rim = View(context).apply { background = roundedBg(0x75FFFFFF, 214f) }
        portrait.place(rim, 10, 10, 428, 428)
        standbyRing = MuseRingView(context)
        portrait.addView(standbyRing, MATCH_PARENT, MATCH_PARENT)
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
        talk = label("", 25, true).apply {
            setTextColor(ink)
            maxLines = 1
            setOnClickListener { standbyPrimaryCard.performClick() }
        }
        panel.place(talk, 40, 372 + extraH, 438, 74)
        walk = StandbyMotion(panel, lake, shade, portrait, clock, talk, powerPanel, listOf(gear, spotifyModeBtn, standbySlideshowBtn, standbyNightBtn, brand))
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
        addView(Backdrop(context), MATCH_PARENT, MATCH_PARENT)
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
        callView = CallView(context)
        val disc = callView.orb.disc
        // Below the still picture: live video on white, hidden by a cover until it starts.
        disc.addView(View(context).apply { setBackgroundColor(Color.WHITE) }, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        disc.addView(callLiveVideoView, 1, FrameLayout.LayoutParams(350, 350, Gravity.CENTER))
        callLiveVideoCover = View(context).apply { setBackgroundColor(0xFF11172E.toInt()) }
        disc.addView(callLiveVideoCover, 2, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        callAvatarVideo = avatarVideo()
        disc.place(callAvatarVideo, 19, 38, 382, 382)
        callClipShade = View(context).apply { setBackgroundColor(0x66000000) }
        disc.addView(callClipShade, MATCH_PARENT, MATCH_PARENT)
        addView(callView, FrameLayout.LayoutParams(960, 480, Gravity.CENTER))
    }

    private fun buildSetupLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        setupStepHeader = label("", 30, true).apply { gravity = Gravity.CENTER_VERTICAL }
        place(setupStepHeader, 40, 28, 750, 54)
        setupCloseBtn = roundButton(R.drawable.ic_close, getString(R.string.cd_back_to_standby)) { EchoMuseRuntime.openSetupStep(null) }
        place(setupCloseBtn, 866, 28, 54, 54)
        setupTitle = label("", 26, true)
        place(setupTitle, 40, 94 + extraH / 2, 880, 44)
        setupStatus = label("", 20).apply { setTextColor(mint) }
        place(setupStatus, 40, 140 + extraH / 2, 880, 74)
        setupHelpTitle = label("", 20, true)
        place(setupHelpTitle, 40, 218 + extraH / 2, 880, 36)
        setupHelp = label("", 19).apply {
            setTextColor(0xFFD4DAEF.toInt())
            setLineSpacing(6f, 1f)
        }
        place(setupHelp, 40, 256 + extraH / 2, 880, 108)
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
        place(actions, 40, 380 + extraH / 2, 880, 60)
    }

    private fun updateClockText() {
        if (::slideshowClockView.isInitialized) {
            val now = LocalDateTime.now()
            slideshowClockView.text = TIME_FMT.format(now)
            slideshowDateView.text = DateTimeFormatter.ofPattern(getString(R.string.standby_date_pattern), Locale.getDefault()).format(now)
        }
        if (!::clockTextView.isInitialized) return
        val now = LocalDateTime.now()
        val timeText = TIME_FMT.format(now)
        val date = DateTimeFormatter.ofPattern(getString(R.string.standby_date_pattern), Locale.getDefault()).format(now)
        val dateText = EchoMuseRuntime.state.value.weather?.let { "$date  ·  ${it.temperatureC}°C" } ?: date
        if (clockTextView.text.toString() != timeText) {
            clockTextView.text = timeText
        }
        if (dateTextView.text.toString() != dateText) {
            dateTextView.text = dateText
        }
    }

    private var lastAppliedDimBrightness: Boolean? = null
    private var lastRenderedStage: ScreenStage? = null
    private var rendering = false

    private fun renderState(st: EchoMuseUiState) {
        if (rendering) return
        rendering = true
        try {
            renderStateLocked(localAvatarAssets?.let { st.copy(avatarAssets = it) } ?: st)
        } finally {
            rendering = false
        }
    }

    private fun renderStateLocked(st: EchoMuseUiState) {
        val stage = st.effectiveStage
        if (st.setupOverrideStep == 3 && settings.isPairing) {
            // Pairing again from the settings ends where it started, not in the first-time setup.
            settings.showPaired()
            EchoMuseRuntime.openSetupStep(null)
            return
        }
        if (stage != ScreenStage.STANDBY || !st.isPaired) {
            if (settings.isOpen) tokenEntry.close()
            voiceFlow.close(VoiceFlow.Exit.HOME)
            settings.close()
        }
        if (stage != lastRenderedStage) {
            lastRenderedStage = stage
            applyImmersiveFullscreen()
            if (stage == ScreenStage.CALL) {
                tokenEntry.close()
                callView.start()
                lastLiveVideoW = 0
                lastLiveVideoH = 0
            }
        }
        val applyLowBrightness = st.nightDimEnabled && stage != ScreenStage.CALL && !st.wakeTuning
        dimScrimView.visibility = if (applyLowBrightness) View.VISIBLE else View.GONE
        if (lastAppliedDimBrightness != applyLowBrightness) {
            lastAppliedDimBrightness = applyLowBrightness
            val lp = window.attributes
            lp.screenBrightness = if (applyLowBrightness) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        }

        val showSuspended = stage == ScreenStage.STANDBY && st.suspendedVmId != null
        suspendedPanel.visibility = if (showSuspended) View.VISIBLE else View.GONE
        standbyContainer.visibility = if (stage == ScreenStage.STANDBY && !showSuspended) View.VISIBLE else View.GONE
        callContainer.visibility = if (stage == ScreenStage.CALL) View.VISIBLE else View.GONE
        setupContainer.visibility = if (stage == ScreenStage.SETUP) View.VISIBLE else View.GONE

        if (stage == ScreenStage.STANDBY) {
            val pending = st.pendingWakeEnrollment
            if (resumed && pending != null && st.isPaired && !voiceFlow.isOpen) {
                EchoMuseRuntime.consumePendingWakeEnrollment(pending.id)?.let { request ->
                    settings.close()
                    voiceFlow.continueFromCall(request)
                }
            }
        }

        if (stage != ScreenStage.STANDBY || showSuspended) {
            if (spotifyMode) setSpotifyMode(false)
            if (slideshowMode) setSlideshowMode(false)
        }
        val overlayOpen = hasOpenOverlay()
        if (stage != ScreenStage.STANDBY || showSuspended || overlayOpen) walk.stop()
        // Live H.264 and avatar clips share the hardware decoder, so release the clip first.
        if (stage == ScreenStage.SETUP || (stage == ScreenStage.CALL && st.videoCallEnabled) || overlayOpen) releaseClip()
        ensureStillBitmapLoaded(st.avatarAssets)

        when (stage) {
            ScreenStage.STANDBY -> if (!showSuspended) renderStandby(st, overlayOpen) else releaseClip()
            ScreenStage.CALL -> renderCall(st)
            ScreenStage.SETUP -> renderSetup(st)
        }
        if (stage == ScreenStage.STANDBY) {
            renderSpotifyCard(st)
            renderPowerCard(st)
            if (spotifyMode) renderSpotifyMode(st.spotifyNowPlaying)
        }
        settings.render(st)
    }

    private fun hasOpenOverlay(): Boolean = settings.isOpen || voiceFlow.isOpen || tokenEntry.isOpen

    private fun renderStandby(st: EchoMuseUiState, overlayOpen: Boolean) {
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
            else -> if (blocked) getString(R.string.standby_action_unmute_top) else getString(R.string.standby_action_tap_to_talk)
        }
        if (talk.text != action) {
            talk.text = action
            val inset = if (blocked || st.errorSeverity != ErrorSeverity.NONE) 16 else 96
            talk.setPadding(inset, 0, inset, 0)
            talk.background = roundedBg(if (blocked) 0x20FFFFFF else mint, 37f)
            talk.setTextColor(if (blocked) Color.WHITE else ink)
            if (blocked || st.errorSeverity != ErrorSeverity.NONE) talk.setCompoundDrawables(null, null, null, null)
            else talk.icon(R.drawable.ic_mic, 30, ink)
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
        val hasAvatar = st.errorSeverity == ErrorSeverity.NONE && st.avatarAssets.hasAnyMedia
        standbyRing.showProblem(st.errorSeverity, nightDim = st.nightDimEnabled)
        standbyPrimaryTitle.visibility = if (hasAvatar) View.GONE else View.VISIBLE
        if (hasAvatar) {
            if (loadedStillBitmap != null) {
                standbyAvatarImage.setImageBitmap(loadedStillBitmap)
                standbyAvatarImage.visibility = View.VISIBLE
            } else {
                standbyAvatarImage.visibility = View.GONE
            }
            if (overlayOpen || spotifyMode || slideshowMode) {
                idleRotator.stop()
                releaseClip()
            } else {
                val clip = localAvatar?.idleClipFor(localIdleClip(st)) ?: st.avatarAssets.idleClip
                showClip(standbyAvatarVideo, clip, st.avatarAssets)
            }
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

    private fun localIdleClip(st: EchoMuseUiState): String {
        val now = SystemClock.elapsedRealtime()
        idleRotator.updateContext(StandbyMotionContext(st.nightDimEnabled, st.spotifyNowPlaying?.isPlaying == true,
            LocalDateTime.now().hour), now)
        idleRotator.start(now)
        return idleRotator.advanceIfDue(now)
    }

    private fun updateLocalIdle() {
        if (!resumed || localAvatar == null || spotifyMode || slideshowMode || hasOpenOverlay()) return
        val st = EchoMuseRuntime.state.value
        if (st.effectiveStage != ScreenStage.STANDBY || st.suspendedVmId != null ||
            clipTarget !== standbyAvatarVideo) return
        val clip = localAvatar?.idleClipFor(localIdleClip(st)) ?: return
        if (clip != playingClip) showClip(standbyAvatarVideo, clip, localAvatarAssets ?: return)
    }

    private fun renderCall(st: EchoMuseUiState) {
        // TextureView only creates its surface while VISIBLE, so a cover hides it until live video starts.
        val live = st.videoCallEnabled && st.liveVideoActive
        callLiveVideoView.visibility = if (st.videoCallEnabled) View.VISIBLE else View.GONE
        val muted = st.callTurn == Turn.WARN
        callLiveVideoCover.visibility = if (live && !muted) View.GONE else View.VISIBLE
        if (live && st.liveVideoWidth > 0 && st.liveVideoHeight > 0 &&
            (st.liveVideoWidth != lastLiveVideoW || st.liveVideoHeight != lastLiveVideoH)) {
            lastLiveVideoW = st.liveVideoWidth
            lastLiveVideoH = st.liveVideoHeight
            applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
        }
        val assets = st.avatarAssets
        val clip = if (st.videoCallEnabled || muted) null else when (st.callPhase) {
            CallPhase.CONNECTING, CallPhase.WAKING_VM -> assets.wakingClip
            CallPhase.THINKING -> assets.workingClip
            CallPhase.SPEAKING -> localAvatar?.speakingClip ?: assets.idleClip
            else -> assets.idleClip
        }
        showClip(callAvatarVideo, clip, assets)
        callClipShade.visibility = if (clip != null && st.callTurn == Turn.WAIT) View.VISIBLE else View.GONE
        callView.render(st, live)
    }

    private fun renderSetup(st: EchoMuseUiState) {
        val step = st.effectiveSetupStep
        setupCloseBtn.visibility = if (st.hasSdkToken && st.isPaired) View.VISIBLE else View.GONE
        setupStatus.setTextColor(when (st.errorSeverity) {
            ErrorSeverity.AUTH_REQUIRED -> 0xFFEF4444.toInt()
            ErrorSeverity.NETWORK_WARNING -> 0xFFF59E0B.toInt()
            ErrorSeverity.NONE -> mint
        })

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
                    setupSecondaryBtn.setOnClickListener { tokenEntry.open() }
                } else {
                    setupPrimaryBtn.text = getString(R.string.setup_step1_enter_on_screen)
                    setupPrimaryBtn.setOnClickListener { tokenEntry.open() }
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

    private fun stillCacheKey(assets: AvatarAssets): String? {
        val file = assets.stillFile?.takeIf { it.isFile } ?: assets.idleClip ?: return null
        return "${assets.idleClip?.path}|${assets.idleVersion}|${assets.ownerKey}|${file.absolutePath}|${assets.revision}|${assets.stillVersion}|${file.lastModified()}|${file.length()}"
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
        loadFace(assets.idleClip?.takeIf { it.isFile })
    }

    /** The still can show the whole body, so the face comes from the clip that the standby screen plays. */
    private fun loadFace(clip: File?) {
        MuseFace.bitmap = loadedStillBitmap
        faceJob?.cancel()
        if (clip == null) return
        faceJob = uiScope.launch {
            val frame = withContext(Dispatchers.IO) {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(clip.absolutePath)
                    reader.getFrameAtTime(0L)
                } catch (e: RuntimeException) {
                    Log.w("EchoMuse", "Muse's face was not read: ${e.message}")
                    null
                } finally {
                    reader.release()
                }
            } ?: return@launch
            MuseFace.bitmap = frame
            renderState(EchoMuseRuntime.state.value)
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

    private fun showClip(view: TextureView, file: File?, assets: AvatarAssets) {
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
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(12)
            isSelected = true
        }
        place(spotifyModeTitle, 42, 381, 292, 54)
        spotifyModeArtist = label("", 19).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(0xFFD4DDF0.toInt())
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(12)
            isSelected = true
        }
        place(spotifyModeArtist, 42, 435, 292, 32)
        lyricsScroll = LyricsScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(24)
            setBackgroundColor(Color.TRANSPARENT)
        }
        lyricsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 54, 24, 112)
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
        val title = track?.trackName ?: getString(R.string.spotify_no_track)
        val artist = track?.artistName.orEmpty()
        if (spotifyModeTitle.text.toString() != title) spotifyModeTitle.text = title
        if (spotifyModeArtist.text.toString() != artist) spotifyModeArtist.text = artist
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
        val requestKey = track?.let { it.itemId ?: "${it.trackName}|${it.artistName}|${it.durationMs}" } ?: ""
        if (lyricsEnabled && requestKey != lyricsItemId) {
            lyricsJob?.cancel()
            lyricsItemId = requestKey
            lyricLines = emptyList()
            lyricViews = emptyList()
            highlightedLyric = -2
            lyricsCreditView.text = ""
            lyricsMessage = getString(if (track == null) R.string.spotify_no_lyrics else R.string.lyrics_loading)
            showLyricLines()
            if (track != null) {
                val preferWordSync = wordSyncEnabled
                lyricsJob = uiScope.launch {
                    val result = withContext(Dispatchers.IO) { LyricsDbClient.find(track) }
                    if (lyricsItemId != requestKey) return@launch
                    lyricsMessage = null
                    when (result) {
                        is LyricsDbResult.Found -> {
                            lyricLines = lyricsDbLinesForDisplay(result, preferWordSync)
                            lyricsCreditView.text = "LyricsDB"
                            lyricsCreditView.contentDescription = lyricsCreditView.text
                        }
                        LyricsDbResult.NotFound -> lyricsMessage = getString(R.string.spotify_no_lyrics)
                        LyricsDbResult.RateLimited -> lyricsMessage = getString(R.string.lyrics_rate_limited)
                        LyricsDbResult.NetworkError -> lyricsMessage = getString(R.string.lyrics_network_error)
                    }
                    showLyricLines()
                    updateLyricHighlight(position)
                }
            }
        }
        if (lyricsEnabled) updateLyricHighlight(position)
    }

    private suspend fun awaitLyricsFrame() = kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
        val choreographer = android.view.Choreographer.getInstance()
        val callback = android.view.Choreographer.FrameCallback {
            if (continuation.isActive) continuation.resume(Unit) { _, _, _ -> }
        }
        choreographer.postFrameCallback(callback)
        continuation.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
    }

    private fun showLyricLines() {
        lyricsList.removeAllViews()
        highlightedLyric = -2
        hasTimedLyrics = lyricLines.any { it.timeMs != null }
        if (lyricLines.isEmpty()) {
            lyricsList.addView(label(lyricsMessage ?: getString(R.string.spotify_no_lyrics), 20).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(0xFFCCCCCC.toInt())
            }, LinearLayout.LayoutParams(MATCH_PARENT, 60))
            lyricViews = emptyList()

        } else {
            lyricViews = lyricLines.map { line ->
                LyricSweepTextView(this).apply {
                    text = line.text.ifEmpty { " " }
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, 28f)
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setPadding(0, 10, 0, 10)
                    setTextColor(if (line.timeMs == null) 0xFFCCCCCC.toInt() else Color.WHITE)
                    alpha = if (line.timeMs == null) 1f else 0.46f
                    if (line.timeMs != null) {
                        scaleX = 0.97f
                        scaleY = 0.97f
                    }
                }.also { lyricsList.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
            }
        }
        lyricsScroll.scrollTo(0, 0)
    }

    private fun updateLyricHighlight(position: Long) {
        if (lyricViews.isEmpty()) return
        val index = activeLyricIndex(lyricLines, position)
        if (index != highlightedLyric) {
            val previous = highlightedLyric
            if (previous in lyricViews.indices) {
                (lyricViews[previous] as? LyricSweepTextView)?.clearSweep()
                val old = lyricViews[previous]
                old.setTextColor(Color.WHITE)
                old.animate().alpha(0.46f).scaleX(0.97f).scaleY(0.97f).setDuration(320)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
            highlightedLyric = index
            if (index >= 0) {
                val view = lyricViews[index]
                view.setTextColor(if (lyricLines[index].words.isEmpty()) Color.WHITE else 0xFFAAAAAA.toInt())
                view.pivotX = 0f
                view.pivotY = view.height / 2f
                view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                lyricsScroll.focusLine(view)
            }
        }
        if (index < 0) return
        val line = lyricLines[index]
        if (line.words.isEmpty()) return
        (lyricViews[index] as? LyricSweepTextView)?.setSweep(line.words, position)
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

}
