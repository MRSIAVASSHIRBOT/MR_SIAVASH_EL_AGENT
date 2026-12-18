package ir.mrsiavash.elagent

import android.media.session.PlaybackState

/**
 * Fail-closed check: a generic PLAY_PAUSE bit is not treated as proof that
 * separate PLAY and PAUSE commands are individually supported.
 */
object MediaTransportActionPolicy {
    fun supports(action: String, advertisedActions: Long): Boolean {
        val required = when (action) {
            "play" -> PlaybackState.ACTION_PLAY
            "pause" -> PlaybackState.ACTION_PAUSE
            "next" -> PlaybackState.ACTION_SKIP_TO_NEXT
            "previous" -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            else -> return false
        }
        return advertisedActions and required != 0L
    }
}
