package ir.mrsiavash.elagent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceEngineSelectorTest {
    @Test
    fun prefersTinyWhisperWhenSeveralModelsAreInstalled() {
        val base = installed("whisper-base-multilingual")
        val tiny = installed("whisper-tiny-multilingual")

        assertEquals(tiny, VoiceEngineSelector.preferredWhisperModel(listOf(base, tiny)))
    }

    @Test
    fun fallsBackToAnotherInstalledWhisperModel() {
        val base = installed("whisper-base-multilingual")

        assertEquals(base, VoiceEngineSelector.preferredWhisperModel(listOf(base)))
    }

    @Test
    fun ignoresLanguageModelsAndReturnsNullWhenWhisperIsMissing() {
        val llama = installed("qwen3-06b-farsi-q4km")

        assertNull(VoiceEngineSelector.preferredWhisperModel(listOf(llama)))
        assertNull(VoiceEngineSelector.preferredWhisperModel(emptyList()))
    }

    private fun installed(id: String): InstalledOfflineModel {
        val spec = requireNotNull(OfflineModelCatalog.find(id))
        return InstalledOfflineModel(spec, File(spec.fileName), spec.minimumBytes)
    }
}
