package jp.nuits.echomuse.ui

import android.content.Context
import android.util.Log
import jp.nuits.muse.protocol.AvatarAssets
import java.io.File

/**
 * Bundled custom avatar (Yurizono Seia 2D pixel art) shipped in `assets/avatar/`.
 *
 * MediaPlayer and BitmapFactory need real files, so the assets are unpacked once into
 * `filesDir/custom_avatar_v1`. A file is copied again when it is missing or its size differs
 * from the bundled asset (e.g. after an app update that ships new artwork).
 */
object LocalAvatarAssets {
    private const val TAG = "LocalAvatarAssets"
    private const val ASSET_DIR = "avatar"
    private const val LOCAL_DIR = "custom_avatar_v1"

    private const val STILL = "still.png"
    const val IDLE = "idle.mp4"
    private const val SPEAKING = "speaking.mp4"
    private const val WORKING = "working.mp4"
    private const val WAKING = "waking.mp4"

    const val IDLE_LOOK_AROUND = "idle_look_around.mp4"
    const val IDLE_SIP_TEA = "idle_sip_tea.mp4"
    const val IDLE_TILT_HEAD = "idle_tilt_head.mp4"
    const val IDLE_READ = "idle_read.mp4"
    const val IDLE_BIRD = "idle_bird.mp4"
    const val IDLE_YAWN = "idle_yawn.mp4"
    const val IDLE_SLEEPY = "idle_sleepy.mp4"
    const val SLEEPING = "sleeping.mp4"
    const val MUSIC_LISTEN = "music_listen.mp4"

    /** Daytime standby inserts (06:00-22:59, night mode off, Spotify not playing). */
    val DAYTIME_VARIANTS: List<String> = listOf(
        IDLE_LOOK_AROUND,
        IDLE_SIP_TEA,
        IDLE_TILT_HEAD,
        IDLE_READ,
        IDLE_BIRD,
    )

    /** Late-night base clips (23:00-05:59, night mode off, Spotify not playing). */
    val LATE_NIGHT_BASES: List<String> = listOf(IDLE_SLEEPY, SLEEPING)

    /** Every standby motion clip that [IdleMotionRotator] may select, besides [IDLE]. */
    val STANDBY_MOTIONS: List<String> = listOf(
        IDLE_LOOK_AROUND,
        IDLE_SIP_TEA,
        IDLE_TILT_HEAD,
        IDLE_READ,
        IDLE_BIRD,
        IDLE_YAWN,
        IDLE_SLEEPY,
        SLEEPING,
        MUSIC_LISTEN,
    )

    data class Files(
        val stillFile: File,
        val idleClip: File,
        val speakingClip: File,
        val workingClip: File,
        val wakingClip: File,
        /** Standby motion clips keyed by file name (see [STANDBY_MOTIONS]). */
        val idleVariantClips: Map<String, File> = emptyMap(),
    ) {
        /**
         * View of this avatar as [AvatarAssets], so the existing still cache and clip player
         * can use it unchanged. [AvatarAssets] has no speaking clip, so [speakingClip] is kept
         * separately and passed to the clip player directly.
         */
        fun toAvatarAssets(): AvatarAssets = AvatarAssets(
            revision = LOCAL_DIR,
            stillFile = stillFile,
            idleClip = idleClip,
            wakingClip = wakingClip,
            workingClip = workingClip,
            ownerKey = LOCAL_DIR,
        )

        /** Base idle or one of the standby motions by file name; falls back to base idle. */
        fun idleClipFor(name: String): File = if (name == IDLE) idleClip else idleVariantClips[name] ?: idleClip
    }

    /** Unpacks the bundled avatar and returns its files, or null if unpacking failed. */
    fun load(context: Context): Files? {
        return try {
            val dir = File(context.filesDir, LOCAL_DIR)
            if (!dir.isDirectory && !dir.mkdirs()) {
                Log.w(TAG, "Could not create ${dir.absolutePath}")
                return null
            }
            Files(
                stillFile = unpack(context, dir, STILL),
                idleClip = unpack(context, dir, IDLE),
                speakingClip = unpack(context, dir, SPEAKING),
                workingClip = unpack(context, dir, WORKING),
                wakingClip = unpack(context, dir, WAKING),
                idleVariantClips = STANDBY_MOTIONS.associateWith { unpack(context, dir, it) },
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not unpack bundled avatar", e)
            null
        }
    }

    private fun unpack(context: Context, dir: File, name: String): File {
        val assetPath = "$ASSET_DIR/$name"
        val target = File(dir, name)
        val assetSize = context.assets.open(assetPath).use { input ->
            var total = 0L
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
            }
            total
        }
        if (target.isFile && target.length() == assetSize) return target
        val tmp = File(dir, "$name.tmp")
        context.assets.open(assetPath).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }
}
