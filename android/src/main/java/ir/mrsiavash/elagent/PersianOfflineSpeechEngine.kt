package ir.mrsiavash.elagent

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.getOfflineTtsConfig
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Bundled Persian Piper voice. Model and phonemizer are packaged with the APK;
 * synthesis and playback run locally and never send reply text to a service.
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
    @Volatile private var closed = false
    @Volatile private var paused = false
    @Volatile private var enabled = preferences.getBoolean(KEY_ENABLED, true)
    @Volatile private var speed = preferences.getFloat(KEY_SPEED, 0.94f).coerceIn(0.75f, 1.25f)
    @Volatile private var volume = preferences.getFloat(KEY_VOLUME, 0.92f).coerceIn(0f, 1f)
    private var tts: OfflineTts? = null

    fun isEnabled(): Boolean = enabled
    fun currentSpeed(): Float = speed
    fun currentVolume(): Float = volume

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

    fun speak(text: String) {
        val safeText = normalizeForSpeech(text)
        if (!enabled || closed || safeText.isBlank()) return
        if (worker.queue.size >= MAX_QUEUED_UTTERANCES) worker.queue.poll()
        worker.execute {
            if (closed || !enabled) return@execute
            try {
                val engine = ensureEngine()
                val language = engine.lang().ifBlank { "fa" }
                val phonemeResult = piperPhonemizeText(safeText, language)
                    ?: throw IllegalStateException("تبدیل متن فارسی به واج ناموفق بود.")
                val phonemes = try {
                    Array(phonemeResult.numSentences) { index -> phonemeResult.getPhonemes(index) }
                } finally {
                    phonemeResult.close()
                }
                check(phonemes.isNotEmpty()) { "متن قابل تبدیل به گفتار نیست." }
                val generated = engine.generateWithConfig(
                    "",
                    GenerationConfig(speed = speed, phonemeCodepoints = phonemes)
                )
                play(generated.samples, generated.sampleRate)
            } catch (error: Exception) {
                if (!closed && enabled) {
                    val reason = error.message?.take(180).orEmpty()
                    postStatus("پخش صدای فارسی داخلی ناموفق بود؛ پاسخ همچنان به‌صورت متن در دسترس است. $reason")
                }
            }
        }
    }

    private fun ensureEngine(): OfflineTts {
        tts?.let { return it }
        synchronized(this) {
            tts?.let { return it }
            piperPhonemizeInitialize(appContext)
            val config = getOfflineTtsConfig(
                modelDir = "tts/vits-piper-fa_IR-gyro-medium",
                modelName = "fa_IR-gyro-medium.onnx",
                numThreads = 2
            )
            return OfflineTts(assetManager = appContext.assets, config = config).also { tts = it }
        }
    }

    private fun play(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty() || closed || !enabled) return
        val minimum = AudioTrack.getMinBufferSize(
            sampleRate,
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
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minimum, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        activeTrack.set(track)
        try {
            track.setVolume(volume)
            track.play()
            val chunk = ShortArray(2048)
            var offset = 0
            while (offset < samples.size && !closed && enabled && activeTrack.get() === track) {
                while (paused && !closed && enabled && activeTrack.get() === track) {
                    Thread.sleep(40)
                }
                if (closed || !enabled || activeTrack.get() !== track) break
                val count = minOf(chunk.size, samples.size - offset)
                for (i in 0 until count) {
                    chunk[i] = (samples[offset + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                }
                val written = track.write(chunk, 0, count, AudioTrack.WRITE_BLOCKING)
                check(written > 0) { "نوشتن دادهٔ صوتی ناموفق بود." }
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
        stop()
        worker.shutdownNow()
        runCatching { worker.awaitTermination(2, TimeUnit.SECONDS) }
        synchronized(this) {
            runCatching { tts?.release() }
            tts = null
        }
    }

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
        private const val MAX_SPEECH_CHARS = 1_200
        private const val MAX_QUEUED_UTTERANCES = 3
    }
}
