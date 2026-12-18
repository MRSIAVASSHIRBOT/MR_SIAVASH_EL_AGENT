package ir.mrsiavash.elagent

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

internal enum class PersianVoiceChoice(val onnxId: Long, val label: String) {
    PARISA(0L, "پریسا"),
    MANA(2L, "مانا")
}

/**
 * Offline Persian/English speech engine based on Tiny-Ava.
 * The ONNX models and pronunciation lexicon are bundled in the APK; no speech text
 * is sent to a network service. Model/code attribution is in THIRD_PARTY_NOTICES.md.
 */
internal class PersianOfflineSpeechEngine(
    context: Context,
    private val onStatus: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("el_agent_speech", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue())
    private val activeTrack = AtomicReference<AudioTrack?>(null)
    private val utteranceGeneration = AtomicLong(0L)
    private val modelLock = Any()

    @Volatile private var closed = false
    @Volatile private var paused = false
    @Volatile private var enabled = preferences.getBoolean(KEY_ENABLED, true)
    @Volatile private var speed = preferences.getFloat(KEY_SPEED, 1.0f).coerceIn(0.75f, 1.25f)
    @Volatile private var volume = preferences.getFloat(KEY_VOLUME, 0.92f).coerceIn(0f, 1f)
    @Volatile private var voice = runCatching {
        PersianVoiceChoice.valueOf(preferences.getString(KEY_VOICE, PersianVoiceChoice.PARISA.name)!!)
    }.getOrDefault(PersianVoiceChoice.PARISA)

    private var ortEnv: OrtEnvironment? = null
    private var g2pEncoder: OrtSession? = null
    private var g2pDecoder: OrtSession? = null
    private var ttsSession: OrtSession? = null
    private var englishPhonemizer: EnglishPhonemizer? = null

    fun isEnabled(): Boolean = enabled
    fun currentSpeed(): Float = speed
    fun currentVolume(): Float = volume
    fun currentVoiceLabel(): String = voice.label

    fun setEnabled(value: Boolean) {
        enabled = value
        preferences.edit().putBoolean(KEY_ENABLED, value).apply()
        if (!value) stop()
    }

    fun setSpeed(value: Float) {
        speed = value.coerceIn(0.75f, 1.25f)
        preferences.edit().putFloat(KEY_SPEED, speed).apply()
    }

    fun setVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
        preferences.edit().putFloat(KEY_VOLUME, volume).apply()
        activeTrack.get()?.setVolume(volume)
    }

    fun cycleVoice(): String {
        voice = if (voice == PersianVoiceChoice.PARISA) PersianVoiceChoice.MANA else PersianVoiceChoice.PARISA
        preferences.edit().putString(KEY_VOICE, voice.name).apply()
        return voice.label
    }

    fun speak(text: String) {
        val safeText = normalizeForSpeech(text)
        if (!enabled || closed || safeText.isBlank()) return
        val generation = utteranceGeneration.get()
        if (worker.queue.size >= MAX_QUEUED_UTTERANCES) worker.queue.poll()
        worker.execute {
            if (!isCurrent(generation)) return@execute
            try {
                if (ttsSession == null) postStatus("در حال آماده‌سازی صدای فارسی آفلاین…")
                val audio = synthesize(safeText, generation)
                if (audio.isNotEmpty() && isCurrent(generation)) play(audio, generation)
            } catch (error: Exception) {
                if (isCurrent(generation)) {
                    postStatus("پخش صدای داخلی ناموفق بود؛ پاسخ متنی همچنان در دسترس است. " +
                        (error.message?.take(140) ?: "خطای نامشخص"))
                }
            }
        }
    }

    private fun ensureLoaded() {
        if (ttsSession != null) return
        synchronized(modelLock) {
            if (ttsSession != null) return
            val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(memory)
            check(memory.availMem >= MIN_AVAILABLE_MEMORY_BYTES) {
                "حافظهٔ آزاد گوشی برای بارگذاری مدل گفتار کافی نیست."
            }
            val modelDir = ensureModelsOnDisk()
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            try {
                g2pEncoder = env.createSession(File(modelDir, "g2p_encoder.onnx").absolutePath, options)
                g2pDecoder = env.createSession(File(modelDir, "g2p_decoder.onnx").absolutePath, options)
                ttsSession = env.createSession(File(modelDir, "tiny-ava-v2.onnx").absolutePath, options)
                englishPhonemizer = EnglishPhonemizer.loadFromAssets(appContext)
                ortEnv = env
            } catch (error: Exception) {
                runCatching { g2pEncoder?.close() }
                runCatching { g2pDecoder?.close() }
                runCatching { ttsSession?.close() }
                g2pEncoder = null
                g2pDecoder = null
                ttsSession = null
                throw error
            } finally {
                options.close()
            }
        }
    }

    private fun ensureModelsOnDisk(): File {
        val directory = File(appContext.filesDir, MODEL_DIRECTORY)
        check(directory.exists() || directory.mkdirs()) { "ساخت پوشهٔ مدل‌های گفتار ناموفق بود." }
        val assets = listOf(
            "models/g2p_encoder.onnx" to "g2p_encoder.onnx",
            "models/g2p_decoder.onnx" to "g2p_decoder.onnx",
            "models/tiny-ava-v2.onnx" to "tiny-ava-v2.onnx"
        )
        for ((assetPath, outputName) in assets) {
            val output = File(directory, outputName)
            val expectedSize = when (outputName) {
                "g2p_encoder.onnx" -> G2P_ENCODER_BYTES
                "g2p_decoder.onnx" -> G2P_DECODER_BYTES
                else -> TTS_MODEL_BYTES
            }
            if (output.isFile && output.length() == expectedSize) continue
            val staging = File(directory, "$outputName.part")
            try {
                appContext.assets.open(assetPath).use { input ->
                    FileOutputStream(staging).buffered().use { out -> input.copyTo(out) }
                }
                check(staging.length() == expectedSize) { "فایل مدل گفتار ناقص است: $outputName" }
                if (output.exists()) output.delete()
                check(staging.renameTo(output)) { "ذخیرهٔ مدل گفتار ناموفق بود: $outputName" }
            } finally {
                staging.delete()
            }
        }
        return directory
    }

    private fun synthesize(text: String, generation: Long): FloatArray = synchronized(modelLock) {
        ensureLoaded()
        val spans = LanguageSpanSplitter.split(text, defaultLang = LanguageSpanSplitter.Lang.FA)
        if (spans.isEmpty()) return FloatArray(0)
        val parts = mutableListOf<FloatArray>()
        val silence = FloatArray((SAMPLE_RATE * INTER_SPAN_SILENCE_SECONDS).toInt())

        for ((index, span) in spans.withIndex()) {
            if (!isCurrent(generation)) return FloatArray(0)
            val audio = when (span.lang) {
                LanguageSpanSplitter.Lang.FA -> synthesizePersian(span.text, generation)
                LanguageSpanSplitter.Lang.EN -> {
                    val tokens = englishPhonemizer?.phonemize(span.text)
                    if (tokens == null || tokens.tokenIds.size > MAX_TOKENS) FloatArray(0)
                    else runTtsOnnx(tokens.tokenIds, tokens.stressIds, ENGLISH_VOICE_ID, speed)
                }
            }
            if (audio.isNotEmpty()) {
                parts += audio
                if (index < spans.lastIndex) parts += silence
            }
        }
        if (parts.isEmpty()) return FloatArray(0)
        val total = parts.sumOf { it.size }
        FloatArray(total).also { result ->
            var offset = 0
            for (part in parts) {
                part.copyInto(result, offset)
                offset += part.size
            }
        }
    }

    private fun synthesizePersian(rawText: String, generation: Long): FloatArray {
        val normalized = PersianTextNormalizer.normalize(
            text = rawText,
            convertNumbers = true,
            convertEnglishUi = false
        )
        if (normalized.isBlank()) return FloatArray(0)
        val sentences = PersianTextNormalizer.splitSentences(normalized).ifEmpty { listOf(normalized) }
        val outputs = mutableListOf<FloatArray>()
        for (sentence in sentences) {
            if (!isCurrent(generation)) return FloatArray(0)
            val marked = PersianTextNormalizer.ensureTerminalMark(sentence)
            val chunks = PersianPhonemeMapper.splitPunctChunks(marked)
            val assembled = mutableListOf<Pair<Boolean, Any>>()
            for ((isPunctuation, piece) in chunks) {
                if (isPunctuation) {
                    assembled += true to piece
                } else {
                    val repr1 = runG2pClause(piece, generation)
                    if (repr1.isNotBlank()) {
                        assembled += false to PersianPhonemeMapper.repr1ToWords(repr1)
                    }
                }
            }
            val tokens = PersianPhonemeMapper.buildTokenSequence(assembled) ?: continue
            if (tokens.tokenIds.size > MAX_TOKENS) continue
            if (!isCurrent(generation)) return FloatArray(0)
            val generated = runTtsOnnx(tokens.tokenIds, tokens.stressIds, voice.onnxId, speed)
            if (generated.isNotEmpty()) outputs += generated
        }
        if (outputs.isEmpty()) return FloatArray(0)
        val total = outputs.sumOf { it.size }
        return FloatArray(total).also { result ->
            var offset = 0
            for (part in outputs) {
                part.copyInto(result, offset)
                offset += part.size
            }
        }
    }

    /** ByT5 G2P: Persian text clause -> Tiny-Ava Repr. 1 ASCII phonemes. */
    private fun runG2pClause(clause: String, generation: Long): String {
        require(clause.length <= MAX_G2P_INPUT_CHARS) { "بخش فارسی برای تبدیل واج بیش از حد طولانی است." }
        val env = ortEnv ?: error("موتور گفتار آماده نیست.")
        val encoder = g2pEncoder ?: error("مدل G2P بارگذاری نشده است.")
        val decoder = g2pDecoder ?: error("مدل G2P بارگذاری نشده است.")
        val inputIds = PersianPhonemeMapper.byt5Encode(clause)
        val sourceLength = inputIds.size.toLong()
        val attention = LongArray(inputIds.size) { 1L }
        val inputTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIds), longArrayOf(1L, sourceLength))
        val attentionTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(attention), longArrayOf(1L, sourceLength))
        val encoderOutput = try {
            encoder.run(mapOf("input_ids" to inputTensor, "attention_mask" to attentionTensor))
        } finally {
            inputTensor.close()
        }
        val hidden = encoderOutput.get("encoder_hidden_states").get() as OnnxTensor
        val decoderIds = arrayListOf(0)
        try {
            for (step in 0 until MAX_G2P_LEN) {
                if (!isCurrent(generation)) break
                val decoderInput = LongArray(decoderIds.size) { decoderIds[it].toLong() }
                val decoderTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(decoderInput),
                    longArrayOf(1L, decoderInput.size.toLong())
                )
                val nextId = try {
                    decoder.run(
                        mapOf(
                            "decoder_input_ids" to decoderTensor,
                            "encoder_hidden_states" to hidden,
                            "encoder_attention_mask" to attentionTensor
                        )
                    ).use { output ->
                        val logits = output.get("logits").get() as OnnxTensor
                        val vocabSize = logits.info.shape[2].toInt()
                        val values = logits.floatBuffer
                        val offset = (decoderIds.size - 1) * vocabSize
                        var bestIndex = 0
                        var bestValue = Float.NEGATIVE_INFINITY
                        for (token in 0 until vocabSize) {
                            val value = values.get(offset + token)
                            if (value > bestValue) {
                                bestValue = value
                                bestIndex = token
                            }
                        }
                        bestIndex
                    }
                } finally {
                    decoderTensor.close()
                }
                if (nextId == 1) break
                decoderIds.add(nextId)
            }
        } finally {
            encoderOutput.close()
            attentionTensor.close()
        }
        return PersianPhonemeMapper.byt5Decode(decoderIds.subList(1, decoderIds.size))
    }

    private fun runTtsOnnx(
        tokenIds: LongArray,
        stressIds: LongArray,
        voiceId: Long,
        neuralSpeed: Float
    ): FloatArray {
        val env = ortEnv ?: error("موتور گفتار آماده نیست.")
        val session = ttsSession ?: error("مدل صدای فارسی بارگذاری نشده است.")
        require(tokenIds.isNotEmpty() && tokenIds.size == stressIds.size)
        val count = tokenIds.size.toLong()
        val tokens = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenIds), longArrayOf(1L, count))
        val stress = OnnxTensor.createTensor(env, LongBuffer.wrap(stressIds), longArrayOf(1L, count))
        val voiceTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(voiceId)), longArrayOf(1L))
        val speedTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(neuralSpeed)), longArrayOf(1L))
        val pitchTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(0f)), longArrayOf(1L))
        val pitchRangeTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1.05f)), longArrayOf(1L))
        return try {
            session.run(
                mapOf(
                    "tokens" to tokens,
                    "stress" to stress,
                    "voice" to voiceTensor,
                    "speed" to speedTensor,
                    "pitch_shift" to pitchTensor,
                    "pitch_range" to pitchRangeTensor
                )
            ).use { output ->
                val audio = output.get("audio").get() as OnnxTensor
                val buffer = audio.floatBuffer
                FloatArray(buffer.remaining()).also { buffer.get(it) }
            }
        } finally {
            tokens.close()
            stress.close()
            voiceTensor.close()
            speedTensor.close()
            pitchTensor.close()
            pitchRangeTensor.close()
        }
    }

    private fun play(samples: FloatArray, generation: Long) {
        if (samples.isEmpty() || !isCurrent(generation)) return
        val minimum = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        check(minimum > 0) { "قالب صوتی روی این دستگاه پشتیبانی نمی‌شود." }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minimum * 2, 16384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        activeTrack.set(track)
        try {
            track.setVolume(volume)
            track.play()
            val chunk = ShortArray(2048)
            var offset = 0
            while (offset < samples.size && isCurrent(generation) && activeTrack.get() === track) {
                while (paused && isCurrent(generation) && activeTrack.get() === track) Thread.sleep(40)
                if (!isCurrent(generation) || activeTrack.get() !== track) break
                val count = minOf(chunk.size, samples.size - offset)
                for (i in 0 until count) {
                    chunk[i] = (samples[offset + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                }
                val written = track.write(chunk, 0, count, AudioTrack.WRITE_BLOCKING)
                check(written > 0) { "پخش دادهٔ صوتی ناموفق بود." }
                offset += written
            }
        } finally {
            if (activeTrack.compareAndSet(track, null)) {
                runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() }
            }
            runCatching { track.release() }
        }
    }

    fun pause() {
        paused = true
        runCatching { activeTrack.get()?.pause() }
    }

    fun resume() {
        paused = false
        runCatching { activeTrack.get()?.play() }
    }

    fun stop() {
        utteranceGeneration.incrementAndGet()
        paused = false
        worker.queue.clear()
        activeTrack.getAndSet(null)?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        utteranceGeneration.incrementAndGet()
        stop()
        worker.shutdownNow()
        runCatching { worker.awaitTermination(5, TimeUnit.SECONDS) }
        synchronized(modelLock) {
            runCatching { g2pEncoder?.close() }
            runCatching { g2pDecoder?.close() }
            runCatching { ttsSession?.close() }
            g2pEncoder = null
            g2pDecoder = null
            ttsSession = null
            englishPhonemizer = null
        }
    }

    private fun isCurrent(generation: Long): Boolean =
        !closed && enabled && generation == utteranceGeneration.get() && !Thread.currentThread().isInterrupted

    private fun normalizeForSpeech(value: String): String = value
        .replace(Regex("(?i)https?://\\S+"), "پیوند")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(MAX_SPEECH_CHARS)

    private fun postStatus(message: String) {
        mainHandler.post { if (!closed) onStatus(message) }
    }

    companion object {
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SPEED = "speed"
        private const val KEY_VOLUME = "volume"
        private const val KEY_VOICE = "persian_voice"
        private const val MODEL_DIRECTORY = "el_agent_tiny_ava_v1"
        private const val SAMPLE_RATE = 24_000
        private const val ENGLISH_VOICE_ID = 3L
        private const val MAX_SPEECH_CHARS = 1_200
        private const val MAX_G2P_LEN = 256
        private const val MAX_G2P_INPUT_CHARS = 220
        private const val MAX_TOKENS = 512
        private const val MAX_QUEUED_UTTERANCES = 3
        private const val INTER_SPAN_SILENCE_SECONDS = 0.055f
        private const val MIN_AVAILABLE_MEMORY_BYTES = 500L * 1024L * 1024L
        private const val G2P_ENCODER_BYTES = 3_459_754L
        private const val G2P_DECODER_BYTES = 5_305_604L
        private const val TTS_MODEL_BYTES = 36_034_045L
    }
}
