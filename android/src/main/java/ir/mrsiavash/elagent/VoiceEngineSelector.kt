package ir.mrsiavash.elagent

/** Chooses the smallest installed Whisper model first for predictable on-device CPU usage. */
internal object VoiceEngineSelector {
    fun preferredWhisperModel(models: List<InstalledOfflineModel>): InstalledOfflineModel? =
        models.firstOrNull { it.spec.id == "whisper-tiny-multilingual" }
            ?: models.firstOrNull { it.spec.engine == OfflineModelEngine.WHISPER_CPP }
}
