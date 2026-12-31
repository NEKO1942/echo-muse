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
    private const val IDLE = "idle.mp4"
    private const val SPEAKING = "speaking.mp4"
    private const val WORKING = "working.mp4"
    private const val WAKING = "waking.mp4"

    data class Files(
        val stillFile: File,
        val idleClip: File,
        val speakingClip: File,
        val workingClip: File,
        val wakingClip: File,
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
