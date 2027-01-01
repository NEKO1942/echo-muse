package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.ChatReply
import jp.nuits.muse.protocol.LinkSession
import jp.nuits.muse.protocol.LiveReplies
import jp.nuits.muse.protocol.subscribeChat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/** Keeps message IDs across subscription reconnects to avoid repeating a reply. */
internal class ProactiveReplyGate(private val capacity: Int = 256) {
    private val seen = LinkedHashSet<String>()
    private val suppressed = LinkedHashSet<String>()

    @Synchronized
    fun accept(scope: String, reply: ChatReply, callActive: Boolean): String? {
        val id = reply.messageId.takeIf { it.isNotBlank() } ?: return null
        val key = "$scope:$id"
        if (key in seen) return null
        if (callActive) remember(suppressed, key)
        if (!reply.done) return null
        val text = sanitizeDisplayText(reply.text).trim()
        if (text.isEmpty()) return null
        remember(seen, key)
        val wasSuppressed = suppressed.remove(key)
        if (wasSuppressed || callActive) return null
        return text
    }

    private fun remember(set: LinkedHashSet<String>, key: String) {
        set.add(key)
        while (set.size > capacity) set.remove(set.first())
    }
}

/** Subscribe independently of realtime calls. Reopen the stream if it closes. */
internal suspend fun monitorProactiveChat(
    session: LinkSession,
    threadId: String?,
    onReply: (ChatReply) -> Unit,
) {
    var retryMs = 2_000L
    while (coroutineContext.isActive && session.isReadyAndOpen) {
        try {
            val replies = LiveReplies(threadId)
            session.subscribeChat(threadId, { retryMs = 2_000L }) { event ->
                replies.feed(event)?.let(onReply)
            }
        } catch (_: CancellationException) {
            // A timeout inside the SDK can cancel only its own operation.
            coroutineContext.ensureActive()
        } catch (_: Exception) {
            // A failed subscription does not interrupt the control connection.
        }
        delay(retryMs)
        retryMs = (retryMs * 2).coerceAtMost(60_000L)
    }
}
