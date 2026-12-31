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
    private val history = ArrayList<File>()
    private var historyIndex = -1

    val size: Int get() = order.size

    /** Re-scan [dir] and start a fresh shuffled cycle, clearing the swipe history. */
    fun reload(dir: File?) {
        order = listImages(dir).toMutableList()
        shuffleCycle(avoidFirst = lastShown)
        index = 0
        history.clear()
        historyIndex = -1
    }

    /** Photo currently shown (the history cursor), or null before the first photo. */
    fun current(): File? = history.getOrNull(historyIndex)

    /**
     * Next photo. If the user went back with [previous], walks forward through the history first;
     * otherwise draws the next photo of the shuffled cycle (never the same photo twice in a row)
     * and appends it to the history (keeping at most [MAX_HISTORY] entries).
     */
    fun next(): File? {
        if (historyIndex >= 0 && historyIndex < history.lastIndex) {
            historyIndex++
            val file = history[historyIndex]
            lastShown = file
            return file
        }
        val file = drawNext() ?: return null
        history.add(file)
        while (history.size > MAX_HISTORY) history.removeAt(0)
            historyIndex = history.lastIndex
        historyIndex = history.lastIndex
        lastShown = file
        return file
    }

    /** Previous photo in the history, or null when already at the oldest remembered photo. */
    fun previous(): File? {
        if (historyIndex <= 0) return null
        historyIndex--
        val file = history[historyIndex]
        lastShown = file
        return file
    }

    private fun drawNext(): File? {
        if (order.isEmpty()) return null
        if (index >= order.size) {
            shuffleCycle(avoidFirst = lastShown)
            index = 0
        }
        return order[index++]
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
        const val MAX_HISTORY = 50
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
