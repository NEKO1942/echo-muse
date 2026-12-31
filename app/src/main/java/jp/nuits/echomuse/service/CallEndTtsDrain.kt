package jp.nuits.echomuse.service

/**
 * End reasons produced by the remote side or its transport.
 * Local hangups and timeouts must not keep the call open.
 */
internal fun shouldDrainTtsOnCallEnd(reason: String): Boolean = when (reason) {
    "remote_stop", "remote_end", "media_lost" -> true
    else -> false
}
