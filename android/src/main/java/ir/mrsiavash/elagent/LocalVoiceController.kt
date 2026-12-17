package ir.mrsiavash.elagent

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.math.sqrt
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Ends an utterance after real speech has started and a short trailing-silence window is observed.
 * It never treats initial room silence as a command.
 */
internal class VoiceActivityEndDetector(
    private val rmsThreshold: Float = 0.012f,
    private val minimumSpeechSamples: Int = 4_000,
    private val trailingSilenceSamples: Int = 14_400
) {
    var speechStarted: Boolean = false
        private set
    var speechSamples: Int = 0
        private set
    private var silenceSamples: Int = 0

    fun accept(samples: ShortArray, count: Int): Boolean {
        require(count in 1..samples.size)
        var energy = 0.0
        for (index in 0 until count) {
            val value = samples[index].toDouble() / 32768.0
            energy += value * value
        }
        val rms = sqrt(energy / count).toFloat()
        if (rms >= rmsThreshold) {
            speechStarted = true
            speechSamples += count
            silenceSamples = 0
        } else if (speechStarted) {
            silenceSamples += count
        }
        return speechStarted &&
            speechSamples >= minimumSpeechSamples &&
            silenceSamples >= trailingSilenceSamples
    }
}

/** Foreground, one-shot speech input. An imported Whisper model is preferred over OS recognition. */
class LocalVoiceController(
    private val activity: Activity,
    private val onStatus: (String) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val onFinished: () -> Unit,
    private val onPartialTranscript: (String) -> Unit = {}
) : RecognitionListener, TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = TextToSpeech(activity, this)
    private var ttsReady = false
    @Volatile private var closed = false
    @Volatile private var cancelled = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val recognizerTimeout = Runnable {
        if (!closed && !cancelled) {
            onStatus("زمان تشخیص گفتار به ۱۵ ثانیه رسید؛ ضبط متوقف شد.")
            stop()
        }
    }
    private val whisperExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "el-agent-whisper-stt").apply { isDaemon = true }
    }
    private val activeWhisperSession = AtomicReference<WhisperCaptureSession?>(null)

    private class WhisperCaptureSession {
        val stopRequested = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        @Volatile var recorder: AudioRecord? = null

        fun stopRecording() {
            val current = recorder ?: return
            runCatching {
                if (current.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    current.stop()
                }
            }
        }

        fun stop() {
            stopRequested.set(true)
            stopRecording()
        }

        fun cancel() {
            cancelled.set(true)
            stop()
        }
    }

    fun start(): Boolean {
        if (closed) {
            onStatus("Voice controller is closed.")
            return false
        }

        val whisperModel = runCatching {
            VoiceEngineSelector.preferredWhisperModel(OfflineModelStore(activity).installedModels())
        }.getOrNull()

        if (whisperModel != null && NativeWhisperRuntime.isAvailable) {
            return startWhisper(whisperModel)
        }

        if (whisperModel != null && !NativeWhisperRuntime.isAvailable) {
            onStatus("مدل Whisper نصب است، اما کتابخانهٔ بومی آن بارگذاری نشده؛ تشخیص‌گر آفلاین Android بررسی می‌شود.")
        }
        return startAndroidRecognizer()
    }

    private fun startWhisper(model: InstalledOfflineModel): Boolean {
        val session = WhisperCaptureSession()
        if (!activeWhisperSession.compareAndSet(null, session)) {
            onStatus("یک نشست تشخیص گفتار از قبل فعال است.")
            return false
        }

        cancelled = false
        try {
            whisperExecutor.execute {
                try {
                    val transcript = synchronized(NativeWhisperRuntime) {
                        ensureAvailableMemory()
                        if (!NativeWhisperRuntime.loadModel(model.file)) {
                            throw IllegalStateException("بارگذاری مدل Whisper ناموفق بود.")
                        }
                        try {
                            if (session.cancelled.get() || closed) return@synchronized null
                            postStatus("موتور آفلاین Whisper آماده می‌شود؛ پس از پیام فعال‌شدن میکروفون صحبت کن.")
                            val samples = captureWhisperAudio(session)
                            if (session.cancelled.get() || closed) return@synchronized null
                            if (samples.isEmpty()) {
                                throw IllegalStateException("صدای کافی دریافت نشد؛ حداقل نیم ثانیه صحبت کن.")
                            }
                            NativeWhisperRuntime.transcribe(samples, threads = 2).trim().ifBlank {
                                throw IllegalStateException("گفتاری تشخیص داده نشد؛ واضح‌تر و در محیط آرام‌تر صحبت کن.")
                            }
                        } finally {
                            NativeWhisperRuntime.unload()
                        }
                    }

                    if (transcript != null && !session.cancelled.get() && !closed) {
                        mainHandler.post {
                            if (!session.cancelled.get() && !closed) {
                                onFinished()
                                onTranscript(transcript)
                            }
                        }
                    }
                } catch (error: Exception) {
                    if (!session.cancelled.get() && !closed) {
                        val message = error.message ?: "خطای نامشخص در تشخیص گفتار آفلاین."
                        mainHandler.post {
                            if (!session.cancelled.get() && !closed) {
                                onFinished()
                                onStatus("تبدیل گفتار با Whisper ناموفق بود: $message")
                            }
                        }
                    }
                } finally {
                    activeWhisperSession.compareAndSet(session, null)
                }
            }
            postStatus("در حال بارگذاری مدل فارسی Whisper؛ میکروفون هنوز فعال نشده است.")
            return true
        } catch (_: RuntimeException) {
            activeWhisperSession.compareAndSet(session, null)
            onStatus("اجرای موتور Whisper آغاز نشد؛ برنامه را دوباره باز کن و وضعیت مدل را بررسی کن.")
            return false
        }
    }

    private fun ensureAvailableMemory() {
        val manager = activity.getSystemService(Activity.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        if (memory.availMem < MIN_AVAILABLE_MEMORY_BYTES) {
            throw IllegalStateException("حافظهٔ آزاد برای بارگذاری Whisper کافی نیست؛ برنامه‌های سنگین دیگر را ببند و دوباره امتحان کن.")
        }
    }

    private fun captureWhisperAudio(session: WhisperCaptureSession): FloatArray {
        val maxSamples = SAMPLE_RATE * MAX_RECORD_SECONDS
        val minimumBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minimumBuffer <= 0) {
            throw IllegalStateException("تنظیم ضبط ۱۶ کیلوهرتز روی این دستگاه پشتیبانی نمی‌شود.")
        }

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimumBuffer, 4096)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("میکروفون برای ضبط آفلاین آماده نشد.")
        }

        val captured = ShortArray(maxSamples)
        val buffer = ShortArray(maxOf(1024, minimumBuffer / 2))
        val endDetector = VoiceActivityEndDetector()
        var capturedCount = 0
        var initialSilenceSamples = 0
        session.recorder = recorder

        try {
            if (session.cancelled.get() || session.stopRequested.get() || closed) return FloatArray(0)
            recorder.startRecording()
            postStatus("میکروفون فعال است؛ فرمان را بگو. پس از پایان صحبت، ضبط خودکار متوقف می‌شود.")
            while (
                capturedCount < maxSamples &&
                !session.stopRequested.get() &&
                !session.cancelled.get() &&
                !closed
            ) {
                val count = recorder.read(buffer, 0, minOf(buffer.size, maxSamples - capturedCount))
                when {
                    count > 0 -> {
                        buffer.copyInto(
                            captured,
                            destinationOffset = capturedCount,
                            startIndex = 0,
                            endIndex = count
                        )
                        capturedCount += count
                        val finishedAfterSilence = endDetector.accept(buffer, count)
                        if (!endDetector.speechStarted) initialSilenceSamples += count
                        if (finishedAfterSilence || initialSilenceSamples >= MAX_INITIAL_SILENCE_SAMPLES) {
                            break
                        }
                    }
                    count == 0 -> Unit
                    session.stopRequested.get() || session.cancelled.get() || closed -> break
                    else -> throw IllegalStateException("خواندن داده از میکروفون ناموفق بود (کد $count).")
                }
            }
        } catch (error: Exception) {
            if (!session.stopRequested.get() && !session.cancelled.get() && !closed) throw error
        } finally {
            session.recorder = null
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { recorder.stop() }
            }
            recorder.release()
        }

        if (session.cancelled.get() || closed || capturedCount < SAMPLE_RATE / 2 ||
            endDetector.speechSamples < MIN_SPEECH_SAMPLES
        ) return FloatArray(0)
        return FloatArray(capturedCount) { index -> captured[index] / 32768.0f }
    }

    private fun startAndroidRecognizer(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            onStatus("برای فرمان صوتی کاملاً آفلاین، مدل Whisper را از بخش مدل‌های آفلاین وارد کن؛ تشخیص‌گر داخلی به Android 12 یا جدیدتر نیاز دارد.")
            return false
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            onStatus("تشخیص‌گر آفلاین فارسی در این دستگاه در دسترس نیست؛ از بخش ابزارها یک مدل Whisper وارد کن.")
            return false
        }

        cancelled = false
        return try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity).also {
                it.setRecognitionListener(this)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            recognizer?.startListening(intent)
            mainHandler.removeCallbacks(recognizerTimeout)
            mainHandler.postDelayed(recognizerTimeout, ANDROID_RECOGNIZER_TIMEOUT_MS)
            true
        } catch (_: Exception) {
            onStatus("شروع تشخیص‌گر آفلاین Android ناموفق بود؛ مدل Whisper را وارد کن یا وضعیت سرویس گفتار دستگاه را بررسی کن.")
            false
        }
    }

    private fun postStatus(message: String) {
        mainHandler.post {
            if (!closed) onStatus(message)
        }
    }

    fun stop() {
        mainHandler.removeCallbacks(recognizerTimeout)
        val whisperSession = activeWhisperSession.get()
        if (whisperSession != null) {
            whisperSession.stop()
            return
        }
        runCatching { recognizer?.stopListening() }
    }

    fun cancel() {
        mainHandler.removeCallbacks(recognizerTimeout)
        val whisperSession = activeWhisperSession.get()
        if (whisperSession != null) {
            whisperSession.cancel()
            return
        }
        cancelled = true
        runCatching { recognizer?.cancel() }
    }

    fun speak(message: String) {
        val safeMessage = message.trim().take(1_800)
        if (safeMessage.isBlank()) return
        if (ttsReady && !closed) {
            tts?.speak(safeMessage, TextToSpeech.QUEUE_FLUSH, null, "el-agent-local-reply")
        } else {
            onStatus("پاسخ آماده است، اما صدای فارسی روی این دستگاه در دسترس نیست: " + safeMessage.take(220))
        }
    }

    override fun onInit(status: Int) {
        if (closed || status != TextToSpeech.SUCCESS) return
        val persianVoices = tts?.voices.orEmpty().filter {
            it.locale.language == Locale("fa").language
        }
        val selectedVoice = persianVoices.firstOrNull { !it.isNetworkConnectionRequired }
            ?: persianVoices.firstOrNull()
        if (selectedVoice != null) {
            tts?.voice = selectedVoice
            tts?.setSpeechRate(0.94f)
            ttsReady = true
            if (selectedVoice.isNetworkConnectionRequired) {
                onStatus("صدای فارسی آماده است؛ این صدای سیستم برای تولید گفتار ممکن است به اینترنت نیاز داشته باشد.")
            }
            return
        }

        val languageStatus = runCatching { tts?.setLanguage(Locale("fa", "IR")) }
            .getOrNull() ?: TextToSpeech.LANG_MISSING_DATA
        ttsReady = languageStatus >= TextToSpeech.LANG_AVAILABLE
        if (ttsReady) {
            tts?.setSpeechRate(0.94f)
            onStatus("موتور گفتار فارسی دستگاه آماده شد.")
        } else {
            onStatus("صدای فارسی در موتور گفتار دستگاه نصب نیست؛ پاسخ‌ها فعلاً متنی نمایش داده می‌شوند.")
        }
    }

    override fun onReadyForSpeech(params: android.os.Bundle?) = onStatus("میکروفون فعال است؛ فرمان را بگو.")
    override fun onBeginningOfSpeech() = onStatus("در حال شنیدن فرمان…")
    override fun onEndOfSpeech() = onStatus("در حال پردازش محلی گفتار…")

    override fun onError(error: Int) {
        mainHandler.removeCallbacks(recognizerTimeout)
        if (!cancelled && !closed) {
            onFinished()
            onStatus("تشخیص گفتار محلی ناموفق بود (کد $error): " + SpeechErrorMessages.describe(error))
        }
    }

    override fun onResults(results: android.os.Bundle?) {
        mainHandler.removeCallbacks(recognizerTimeout)
        if (cancelled || closed) return
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim().orEmpty()
        onFinished()
        if (text.isBlank()) onStatus("گفتاری تشخیص داده نشد؛ هیچ عملیاتی اجرا نشد.")
        else onTranscript(text)
    }

    override fun onPartialResults(partialResults: android.os.Bundle?) {
        if (cancelled || closed) return
        val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim().orEmpty()
        if (text.isNotBlank()) onPartialTranscript(text)
    }
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit

    fun close() {
        if (closed) return
        closed = true
        activeWhisperSession.get()?.cancel()
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        mainHandler.removeCallbacks(recognizerTimeout)
        whisperExecutor.shutdown()
    }

    companion object {
        private const val ANDROID_RECOGNIZER_TIMEOUT_MS = 15_000L
        private const val SAMPLE_RATE = 16_000
        private const val MAX_RECORD_SECONDS = 8
        private const val MIN_AVAILABLE_MEMORY_BYTES = 1_200L * 1024L * 1024L
        private const val MIN_SPEECH_SAMPLES = 4_000
        private const val MAX_INITIAL_SILENCE_SAMPLES = SAMPLE_RATE * 4
    }
}
