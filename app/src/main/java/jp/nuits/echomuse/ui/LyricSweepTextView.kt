package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.widget.TextView

internal fun lyricWordProgress(word: LyricWord, positionMs: Long): Float {
    if (positionMs < word.startMs) return 0f
    if (word.lengthMs <= 0L) return 1f
    return ((positionMs - word.startMs).toDouble() / word.lengthMs).coerceIn(0.0, 1.0).toFloat()
}

/** Draws the timed portion over the normal text without replacing or relaying out the text. */
internal class LyricSweepTextView(context: Context) : TextView(context) {
    private var words: List<LyricWord> = emptyList()
    private var positionMs = 0L
    private val selection = Path()
    private val partial = Path()
    private val clip = Path()
    private val bounds = RectF()

    fun setSweep(timing: List<LyricWord>, position: Long) {
        if (words === timing && positionMs == position) return
        words = timing
        positionMs = position
        invalidate()
    }

    fun clearSweep() {
        if (words.isEmpty()) return
        words = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val textLayout = layout ?: return
        if (words.isEmpty()) return
        selection.rewind()
        var offset = 0
        for (word in words) {
            val end = (offset + word.text.length).coerceAtMost(textLayout.text.length)
            val fraction = lyricWordProgress(word, positionMs)
            if (end > offset && fraction > 0f) {
                if (fraction >= 1f) {
                    partial.rewind()
                    textLayout.getSelectionPath(offset, end, partial)
                    selection.addPath(partial)
                } else {
                    val first = textLayout.getLineForOffset(offset)
                    val last = textLayout.getLineForOffset(end - 1)
                    // Split wrapped words into visual lines before applying the sweep.
                    val pieces = ArrayList<Pair<Int, Int>>(last - first + 1)
                    var totalWidth = 0f
                    for (line in first..last) {
                        val start = maxOf(offset, textLayout.getLineStart(line))
                        val stop = minOf(end, textLayout.getLineEnd(line))
                        if (stop <= start) continue
                        partial.rewind()
                        textLayout.getSelectionPath(start, stop, partial)
                        partial.computeBounds(bounds, true)
                        totalWidth += bounds.width()
                        pieces.add(start to stop)
                    }
                    var remaining = totalWidth * fraction
                    for ((start, stop) in pieces) {
                        if (remaining <= 0f) break
                        partial.rewind()
                        textLayout.getSelectionPath(start, stop, partial)
                        partial.computeBounds(bounds, true)
                        val width = bounds.width()
                        if (remaining < width) {
                            val line = textLayout.getLineForOffset(start)
                            val rtl = textLayout.getParagraphDirection(line) < 0
                            clip.rewind()
                            if (rtl) clip.addRect(bounds.right - remaining, bounds.top, bounds.right, bounds.bottom, Path.Direction.CW)
                            else clip.addRect(bounds.left, bounds.top, bounds.left + remaining, bounds.bottom, Path.Direction.CW)
                            partial.op(clip, Path.Op.INTERSECT)
                        }
                        selection.addPath(partial)
                        remaining -= width
                    }
                }
            }
            offset = end
            if (offset >= textLayout.text.length) break
        }
        if (selection.isEmpty) return
        val save = canvas.save()
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        canvas.clipPath(selection)
        val oldColor = paint.color
        paint.color = Color.WHITE
        textLayout.draw(canvas)
        paint.color = oldColor
        canvas.restoreToCount(save)
    }
}
