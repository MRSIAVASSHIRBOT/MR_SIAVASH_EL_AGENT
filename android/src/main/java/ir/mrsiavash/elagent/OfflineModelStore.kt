package ir.mrsiavash.elagent

import android.content.Context
import android.net.Uri
import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class InstalledOfflineModel(
    val spec: OfflineModelSpec,
    val file: File,
    val sizeBytes: Long
)

/** Imports or downloads verified model files into app-private storage. */
class OfflineModelStore(context: Context) {
    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "offline-models").apply {
        runCatching { BundledWhisperInstaller.installIfMissing(appContext) }
    }

    fun installedModels(): List<InstalledOfflineModel> =
        OfflineModelCatalog.all.mapNotNull { spec ->
            val file = modelFile(spec)
            if (!file.isFile) return@mapNotNull null
            runCatching {
                validateFile(file, spec)
                InstalledOfflineModel(spec, file, file.length())
            }.getOrNull()
        }

    fun isInstalled(modelId: String): Boolean {
        val spec = OfflineModelCatalog.find(modelId) ?: return false
        val file = modelFile(spec)
        return file.isFile && runCatching { validateFile(file, spec) }.isSuccess
    }

    fun modelFile(modelId: String): File? =
        OfflineModelCatalog.find(modelId)?.let(::modelFile)

    @Throws(IOException::class, IllegalArgumentException::class)
    fun importFromUri(modelId: String, source: Uri): InstalledOfflineModel {
        val spec = OfflineModelCatalog.find(modelId)
            ?: throw IllegalArgumentException("مدل انتخاب‌شده در فهرست پشتیبانی‌شده نیست.")
        ensureModelDirectory(spec)
        val staging = File(modelDirectory, "${spec.id}.importing")
        val destination = modelFile(spec)
        try {
            val input = appContext.contentResolver.openInputStream(source)
                ?: throw IOException("فایل انتخاب‌شده قابل خواندن نیست.")
            input.use { sourceStream ->
                staging.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = sourceStream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > spec.maximumBytes) {
                            throw IOException("حجم فایل با مدل انتخاب‌شده مطابقت ندارد.")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            validateFile(staging, spec, verifyChecksum = true)
            replaceModelFile(staging, destination)
            return InstalledOfflineModel(spec, destination, destination.length())
        } finally {
            if (staging.exists()) staging.delete()
        }
    }

    /**
     * Downloads the official multilingual Tiny model after an explicit user action.
     * The pinned SHA-256 is checked before the file becomes visible as installed.
     */
    @Throws(IOException::class)
    fun downloadModel(
        modelId: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): InstalledOfflineModel {
        val spec = OfflineModelCatalog.find(modelId)
            ?: throw IllegalArgumentException("مدل انتخاب‌شده پشتیبانی نمی‌شود.")
        val downloadUrl = spec.downloadUrl
            ?: throw IllegalArgumentException("برای این مدل دانلود خودکار تعریف نشده است.")
        if (spec.expectedSha256.isNullOrBlank()) {
            throw IllegalArgumentException("برای دانلود امن این مدل، هش معتبر تعریف نشده است.")
        }
        ensureModelDirectory(spec)
        val staging = File(modelDirectory, "${spec.id}.download")
        val destination = modelFile(spec)
        var connection: HttpURLConnection? = null
        try {
            val url = URL(downloadUrl)
            if (url.protocol != "https" || url.host != "huggingface.co") {
                throw IOException("منبع دانلود مورد اعتماد نیست.")
            }
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MR-SIAVASH-EL-AGENT/0.7")
            }
            val response = connection.responseCode
            if (response != HttpURLConnection.HTTP_OK) {
                throw IOException("دریافت مدل از منبع رسمی ناموفق بود (HTTP $response).")
            }
            val total = connection.contentLengthLong
            if (total > spec.maximumBytes) throw IOException("حجم مدل دریافتی بیش از حد مجاز است.")
            connection.inputStream.use { input ->
                staging.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        if (downloaded > spec.maximumBytes) {
                            throw IOException("حجم مدل دریافتی بیش از حد مجاز است.")
                        }
                        output.write(buffer, 0, count)
                        onProgress(downloaded, total)
                    }
                    output.flush()
                }
            }
            validateFile(staging, spec, verifyChecksum = true)
            replaceModelFile(staging, destination)
            return InstalledOfflineModel(spec, destination, destination.length())
        } finally {
            connection?.disconnect()
            if (staging.exists()) staging.delete()
        }
    }

    private fun ensureModelDirectory(spec: OfflineModelSpec) {
        if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
            throw IOException("ساخت پوشهٔ خصوصی مدل‌ها ناموفق بود.")
        }
        val requiredSpace = spec.minimumBytes + 32L * 1024L * 1024L
        if (StatFs(modelDirectory.absolutePath).availableBytes < requiredSpace) {
            throw IOException("فضای آزاد کافی برای ذخیرهٔ این مدل وجود ندارد.")
        }
    }

    private fun replaceModelFile(staging: File, destination: File) {
        try {
            Files.move(
                staging.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun modelFile(spec: OfflineModelSpec): File =
        File(modelDirectory, spec.fileName)

    private fun validateFile(file: File, spec: OfflineModelSpec, verifyChecksum: Boolean = false) {
        val size = file.length()
        if (!file.isFile || size !in spec.minimumBytes..spec.maximumBytes) {
            throw IOException("اندازهٔ فایل مدل معتبر نیست.")
        }
        val expected = spec.expectedMagic.toByteArray(Charsets.US_ASCII)
        val actual = ByteArray(expected.size)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < actual.size) {
                val count = input.read(actual, offset, actual.size - offset)
                if (count < 0) throw IOException("سرآیند فایل مدل ناقص است.")
                offset += count
            }
        }
        if (!actual.contentEquals(expected)) {
            throw IOException("قالب فایل با موتور انتخاب‌شده سازگار نیست.")
        }
        val expectedSha256 = spec.expectedSha256
        if (verifyChecksum && !expectedSha256.isNullOrBlank()) {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("تأیید صحت SHA-256 مدل انجام نشد؛ فایل ذخیره نشد.")
            }
        }
    }
}
