package jp.nuits.echomuse.service

/**
 * End reasons produced by the remote side or its transport.
 * Local hangups and timeouts must not keep the call open.
 */
internal fun shouldDrainTtsOnCallEnd(reason: String): Boolean = when (reason) {
    "remote_stop", "remote_end", "media_lost" -> true
    else -> false
}

internal const val MAX_AUTO_CONTINUATIONS = 10

/** Continue only after a remote ending while local speech was pending, once that speech has finished. */
internal fun shouldAutoContinueAfterTtsDrain(
    reason: String,
    drainedTts: Boolean,
    callStillActive: Boolean,
    autoContinuedCount: Int,
    maxAutoContinuations: Int = MAX_AUTO_CONTINUATIONS,
): Boolean =
    drainedTts &&
        (reason == "remote_stop" || reason == "remote_end") &&
        callStillActive &&
        autoContinuedCount < maxAutoContinuations
