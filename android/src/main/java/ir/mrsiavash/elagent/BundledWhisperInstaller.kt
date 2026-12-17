package ir.mrsiavash.elagent

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

/** Installs the build-bundled, checksum-pinned Whisper Tiny asset without a user file picker. */
object BundledWhisperInstaller {
    private const val ASSET_PATH = "whisper/ggml-tiny.bin"
    private const val FILE_NAME = "ggml-tiny.bin"
    private const val EXPECTED_BYTES = 77_691_713L
    private const val EXPECTED_SHA256 =
        "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21"

    @Throws(IOException::class)
    fun installIfMissing(context: Context): File {
        val directory = File(context.applicationContext.filesDir, "offline-models")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("ساخت فضای خصوصی مدل Whisper ناموفق بود.")
        }
        val destination = File(directory, FILE_NAME)
        if (isValid(destination)) return destination

        val staging = File(directory, "$FILE_NAME.installing")
        try {
            context.applicationContext.assets.open(ASSET_PATH).use { input ->
                staging.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > EXPECTED_BYTES) {
                            throw IOException("اندازهٔ مدل همراه برنامه معتبر نیست.")
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (!isValid(staging)) {
                throw IOException("تأیید صحت مدل همراه برنامه ناموفق بود.")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("جایگزینی مدل محلی ممکن نشد.")
            }
            if (!staging.renameTo(destination)) {
                throw IOException("انتقال مدل به فضای خصوصی برنامه ناموفق بود.")
            }
            return destination
        } finally {
            staging.delete()
        }
    }

    private fun isValid(file: File): Boolean {
        if (!file.isFile || file.length() != EXPECTED_BYTES) return false
        val magic = ByteArray(4)
        FileInputStream(file).use { input ->
            if (input.read(magic) != 4 || !magic.contentEquals("lmgg".toByteArray(Charsets.US_ASCII))) {
                return false
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(EXPECTED_SHA256, ignoreCase = true)
    }
}
