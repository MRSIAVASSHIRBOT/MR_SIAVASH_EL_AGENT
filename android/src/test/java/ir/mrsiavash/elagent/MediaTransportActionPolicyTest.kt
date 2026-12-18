package ir.mrsiavash.elagent

import android.media.session.PlaybackState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTransportActionPolicyTest {
    @Test fun requiresExactPlayCapability() {
        assertTrue(MediaTransportActionPolicy.supports("play", PlaybackState.ACTION_PLAY))
        assertFalse(MediaTransportActionPolicy.supports("play", PlaybackState.ACTION_PLAY_PAUSE))
    }

    @Test fun requiresExactPauseCapability() {
        assertTrue(MediaTransportActionPolicy.supports("pause", PlaybackState.ACTION_PAUSE))
        assertFalse(MediaTransportActionPolicy.supports("pause", PlaybackState.ACTION_PLAY_PAUSE))
    }

    @Test fun checksTrackNavigationCapabilitiesIndividually() {
        assertTrue(MediaTransportActionPolicy.supports("next", PlaybackState.ACTION_SKIP_TO_NEXT))
        assertTrue(MediaTransportActionPolicy.supports("previous", PlaybackState.ACTION_SKIP_TO_PREVIOUS))
        assertFalse(MediaTransportActionPolicy.supports("next", PlaybackState.ACTION_SKIP_TO_PREVIOUS))
        assertFalse(MediaTransportActionPolicy.supports("previous", PlaybackState.ACTION_SKIP_TO_NEXT))
    }

    @Test fun rejectsUnknownActionsAndAbsentCapabilities() {
        assertFalse(MediaTransportActionPolicy.supports("stop", -1L))
        assertFalse(MediaTransportActionPolicy.supports("play", 0L))
    }
}
