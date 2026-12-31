package jp.nuits.echomuse.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class Sbv2SentenceBufferTest {
    @Test
    fun splitsStreamingSentencesAndFlushesTailWithoutDuplication() {
        val buf = Sbv2SentenceBuffer()
        assertEquals(emptyList<String>(), buf.onDelta("r1", "こんにちは"))
        assertEquals(listOf("こんにちは！"), buf.onDelta("r1", "！今日も"))
        assertEquals(listOf("今日もいい天気ですね。"), buf.onDelta("r1", "いい天気ですね。よろしく"))
        assertEquals(listOf("よろしく"), buf.onDone("r1", "こんにちは！今日もいい天気ですね。よろしく"))
    }

    @Test
    fun handlesDoneWithoutPriorDeltas() {
        val buf = Sbv2SentenceBuffer()
        assertEquals(
            listOf("おはよう！", "元気ですか？"),
            buf.onDone("r2", "おはよう！元気ですか？"),
        )
    }
}
