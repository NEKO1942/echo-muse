package jp.nuits.echomuse.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.util.Locale
import kotlin.random.Random

/**
 * Pure slideshow ordering logic: lists image files in a directory, shuffles them into a cycle,
 * and hands out the next photo so that the same photo is never shown twice in a row,
 * even across cycle boundaries (when more than one photo exists).
 */
internal class SlideshowDeck(private val random: Random = Random.Default) {
    private var order: MutableList<File> = mutableListOf()
    private var index = 0
    private var lastShown: File? = null

    val size: Int get() = order.size

    /** Re-scan [dir] and start a fresh shuffled cycle. */
    fun reload(dir: File?) {
        order = listImages(dir).toMutableList()
        shuffleCycle(avoidFirst = lastShown)
        index = 0
    }

    /** Next photo in the shuffled cycle, or null when there are no photos. */
    fun next(): File? {
        if (order.isEmpty()) return null
        if (index >= order.size) {
            shuffleCycle(avoidFirst = lastShown)
            index = 0
        }
        val file = order[index++]
        lastShown = file
        return file
    }

    private fun shuffleCycle(avoidFirst: File?) {
        if (order.size <= 1) return
        order.shuffle(random)
        if (avoidFirst != null && order[0] == avoidFirst) {
            val swapWith = 1 + random.nextInt(order.size - 1)
            val tmp = order[0]
            order[0] = order[swapWith]
            order[swapWith] = tmp
        }
    }

    companion object {
        private val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        const val TARGET_WIDTH = 960
        const val TARGET_HEIGHT = 480

        fun isImageFile(file: File): Boolean =
            file.isFile && file.extension.lowercase(Locale.ROOT) in EXTENSIONS

        fun listImages(dir: File?): List<File> {
            if (dir == null || !dir.isDirectory) return emptyList()
            return dir.listFiles()
                ?.filter { isImageFile(it) }
                ?.sortedBy { it.name.lowercase(Locale.ROOT) }
                ?: emptyList()
        }

        /** Largest power-of-two sample size that keeps the decoded image at least [reqWidth] x [reqHeight]. */
        fun sampleSize(width: Int, height: Int, reqWidth: Int = TARGET_WIDTH, reqHeight: Int = TARGET_HEIGHT): Int {
            var sample = 1
            if (width <= 0 || height <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
            if (height > reqHeight || width > reqWidth) {
                val halfHeight = height / 2
                val halfWidth = width / 2
                while (halfHeight / sample >= reqHeight && halfWidth / sample >= reqWidth) {
                    sample *= 2
                }
            }
            return sample
        }

        /** Decode [file] downsampled toward the 960x480 panel size to keep memory low. */
        fun decode(file: File, reqWidth: Int = TARGET_WIDTH, reqHeight: Int = TARGET_HEIGHT): Bitmap? {
            return try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
                }
                BitmapFactory.decodeFile(file.absolutePath, options)
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
}
