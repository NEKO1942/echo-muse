package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.ChatReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProactiveReplyGateTest {
    private fun reply(id: String, text: String, done: Boolean = true) =
        ChatReply(messageId = id, text = text, done = done, bound = false, streamed = "")

    @Test
    fun speaksOnlyCompletedRepliesOnce() {
        val gate = ProactiveReplyGate()
        assertNull(gate.accept("main", reply("1", "処理", false), false))
        assertEquals("処理が完了しました。", gate.accept("main", reply("1", "処理が完了しました。"), false))
        assertNull(gate.accept("main", reply("1", "処理が完了しました。"), false))
    }

    @Test
    fun ignoresRepliesObservedDuringCallEvenIfTheyFinishLater() {
        val gate = ProactiveReplyGate()
        assertNull(gate.accept("main", reply("1", "返答", false), true))
        assertNull(gate.accept("main", reply("1", "返答"), false))
        assertNull(gate.accept("main", reply("2", "通話中"), true))
        assertNull(gate.accept("main", reply("2", "通話中"), false))
        assertEquals("新しい通知", gate.accept("main", reply("3", "新しい通知"), false))
    }

    @Test
    fun scopesIdsToChatAndCleansText() {
        val gate = ProactiveReplyGate()
        assertEquals("通知", gate.accept("main", reply("1", "\u0000通知 "), false))
        assertEquals("別の通知", gate.accept("side", reply("1", "別の通知"), false))
        assertNull(gate.accept("main", reply("2", "  "), false))
    }
}
