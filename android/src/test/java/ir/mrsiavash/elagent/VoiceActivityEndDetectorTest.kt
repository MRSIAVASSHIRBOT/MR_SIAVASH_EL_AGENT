package ir.mrsiavash.elagent

import org.junit.Assert.*
import org.junit.Test

class VoiceActivityEndDetectorTest {
    @Test fun initialSilenceDoesNotBecomeACommand() {
        val detector = VoiceActivityEndDetector()
        repeat(5) {
            assertFalse(detector.accept(ShortArray(1_024), 1_024))
        }
        assertFalse(detector.speechStarted)
        assertEquals(0, detector.speechSamples)
    }

    @Test fun stopsAfterSpeechAndTrailingSilence() {
        val detector = VoiceActivityEndDetector()
        val speech = ShortArray(1_024) { 1_800 }
        val silence = ShortArray(1_024)

        repeat(4) {
            assertFalse(detector.accept(speech, speech.size))
        }
        assertTrue(detector.speechStarted)
        assertEquals(4_096, detector.speechSamples)

        var stopped = false
        repeat(20) {
            if (!stopped) stopped = detector.accept(silence, silence.size)
        }
        assertTrue(stopped)
    }

    @Test fun intermittentSpeechResetsTrailingSilenceCounter() {
        val detector = VoiceActivityEndDetector()
        val speech = ShortArray(1_024) { 1_800 }
        val silence = ShortArray(1_024)

        repeat(4) { detector.accept(speech, speech.size) }
        repeat(10) { detector.accept(silence, silence.size) }
        assertFalse(detector.accept(speech, speech.size))
        repeat(10) { assertFalse(detector.accept(silence, silence.size)) }
        assertTrue(detector.accept(silence, silence.size))
    }

    @Test fun veryQuietNoiseDoesNotStartSpeech() {
        val detector = VoiceActivityEndDetector()
        val lowNoise = ShortArray(2_048) { 100 }
        repeat(10) { detector.accept(lowNoise, lowNoise.size) }
        assertFalse(detector.speechStarted)
        assertEquals(0, detector.speechSamples)
    }
}
