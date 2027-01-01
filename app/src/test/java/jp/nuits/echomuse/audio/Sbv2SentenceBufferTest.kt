package jp.nuits.echomuse.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun holdsShortClausesUntilTheSentenceEnds() {
        val buf = Sbv2SentenceBuffer()
        assertEquals(emptyList<String>(), buf.onDelta("r1", "はい、そうです、"))
        val thirteen = "一二三四五六七八九十十一十"
        assertEquals(13, thirteen.length)
        val b = Sbv2SentenceBuffer()
        assertEquals(emptyList<String>(), b.onDelta("r2", thirteen + "、"))
        assertTrue(b.hasPendingText())
        assertEquals(listOf(thirteen + "、終わりです。"), b.onDelta("r2", "終わりです。"))
        assertFalse(b.hasPendingText())
        assertEquals(listOf("はい、そうです、そうですね。"), buf.onDelta("r1", "そうですね。"))
    }

    @Test
    fun emitsAtEverySupportedCommaOnceClauseHasFourteenCharacters() {
        val fourteen = "あいうえおかきくけこさしすせ"
        assertEquals(14, fourteen.length)
        for (comma in listOf("、", "，", ",")) {
            val buf = Sbv2SentenceBuffer()
            assertEquals(emptyList<String>(), buf.onDelta("r", fourteen))
            assertEquals(listOf(fourteen + comma), buf.onDelta("r", comma))
            assertEquals(emptyList<String>(), buf.onDelta("r", "その後で帰ります"))
            assertEquals(
                listOf("その後で帰ります。"),
                buf.onDone("r", fourteen + comma + "その後で帰ります。"),
            )
            assertEquals(emptyList<String>(), buf.onDone("r", fourteen + comma + "その後で帰ります。"))
            assertFalse(buf.hasPendingText())
        }
    }

    @Test
    fun combinesShortClausesAndDoesNotSplitNumericCommas() {
        val buf = Sbv2SentenceBuffer()
        val first = "はい、今日の午後は駅前の図書館へ、"
        assertEquals(listOf(first), buf.onDelta("a", first))

        val b = Sbv2SentenceBuffer()
        val text = "この図書館には本が全部で10,"
        assertEquals(emptyList<String>(), b.onDelta("b", text))
        assertEquals(emptyList<String>(), b.onDelta("b", "000冊あります"))
        assertEquals(listOf("この図書館には本が全部で10,000冊あります。"), b.onDelta("b", "。"))

        val c = Sbv2SentenceBuffer()
        assertEquals(listOf("終わり！", "本当？", "yes!", "no?", "改行"), c.onDelta("c", "終わり！本当？yes!no?改行\n"))
    }
}
