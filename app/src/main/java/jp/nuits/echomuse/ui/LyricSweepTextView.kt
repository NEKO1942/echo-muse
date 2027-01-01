package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.widget.TextView

internal fun lyricWordProgress(word: LyricWord, positionMs: Long): Float {
    if (positionMs < word.startMs) return 0f
    if (word.lengthMs <= 0L) return 1f
    return ((positionMs - word.startMs).toDouble() / word.lengthMs).coerceIn(0.0, 1.0).toFloat()
}

/** Caches text geometry and draws a soft edge over the currently sung word. */
internal class LyricSweepTextView(context: Context) : TextView(context) {
    private data class Segment(val path: Path, val bounds: RectF, val rtl: Boolean)
    private var words: List<LyricWord> = emptyList()
    private var positionMs = 0L
    private var cachedLayout: Layout? = null
    private var cachedWords: List<LyricWord>? = null
    private var segments: List<List<Segment>> = emptyList()
    private val completed = Path()

    fun setSweep(timing: List<LyricWord>, position: Long) {
        if (words === timing && positionMs == position) return
        words = timing
        positionMs = position
        postInvalidateOnAnimation()
    }

    fun clearSweep() {
        if (words.isEmpty()) return
        words = emptyList()
        cachedWords = null
        segments = emptyList()
        invalidate()
    }

    private fun prepareSegments(textLayout: Layout) {
        if (cachedLayout === textLayout && cachedWords === words) return
        cachedLayout = textLayout
        cachedWords = words
        var offset = 0
        segments = words.map { word ->
            val end = (offset + word.text.length).coerceAtMost(textLayout.text.length)
            val pieces = mutableListOf<Segment>()
            if (end > offset) {
                val first = textLayout.getLineForOffset(offset)
                val last = textLayout.getLineForOffset(end - 1)
                for (line in first..last) {
                    val start = maxOf(offset, textLayout.getLineStart(line))
                    val stop = minOf(end, textLayout.getLineEnd(line))
                    if (stop <= start) continue
                    val path = Path()
                    textLayout.getSelectionPath(start, stop, path)
                    val bounds = RectF()
                    path.computeBounds(bounds, true)
                    if (bounds.width() > 0f) pieces.add(Segment(path, bounds, textLayout.getParagraphDirection(line) < 0))
                }
            }
            offset = end
            pieces
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val textLayout = layout ?: return
        if (words.isEmpty()) return
        prepareSegments(textLayout)
        completed.rewind()
        val save = canvas.save()
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        val oldColor = paint.color
        val oldShader = paint.shader
        paint.color = Color.WHITE
        try {
            words.forEachIndexed { index, word ->
                val fraction = lyricWordProgress(word, positionMs)
                val pieces = segments[index]
                if (fraction >= 1f) {
                    pieces.forEach { completed.addPath(it.path) }
                } else if (fraction > 0f && pieces.isNotEmpty()) {
                    var remaining = pieces.sumOf { it.bounds.width().toDouble() }.toFloat() * fraction
                    for (piece in pieces) {
                        if (remaining <= 0f) break
                        val width = piece.bounds.width()
                        if (remaining >= width) {
                            completed.addPath(piece.path)
                        } else {
                            val edge = if (piece.rtl) piece.bounds.right - remaining else piece.bounds.left + remaining
                            val feather = (textSize * 0.22f).coerceAtLeast(3f)
                            val left = edge - feather
                            val right = edge + feather
                            val partialSave = canvas.save()
                            canvas.clipPath(piece.path)
                            paint.shader = LinearGradient(
                                left, 0f, right, 0f,
                                if (piece.rtl) 0x00FFFFFF else Color.WHITE,
                                if (piece.rtl) Color.WHITE else 0x00FFFFFF,
                                Shader.TileMode.CLAMP,
                            )
                            textLayout.draw(canvas)
                            paint.shader = oldShader
                            canvas.restoreToCount(partialSave)
                        }
                        remaining -= width
                    }
                }
            }
            if (!completed.isEmpty) {
                val completedSave = canvas.save()
                canvas.clipPath(completed)
                textLayout.draw(canvas)
                canvas.restoreToCount(completedSave)
            }
        } finally {
            paint.shader = oldShader
            paint.color = oldColor
            canvas.restoreToCount(save)
        }
    }
}
