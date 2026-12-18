import java.net.URL
import java.io.File
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val whisperTinyAsset = layout.projectDirectory.file("src/main/assets/whisper/ggml-tiny.bin")
val downloadWhisperTinyModel by tasks.registering {
    outputs.file(whisperTinyAsset)
    doLast {
        val target = whisperTinyAsset.asFile
        val expected = "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21"
        fun sha256(file: java.io.File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        target.parentFile.mkdirs()
        if (target.isFile && sha256(target) == expected) return@doLast
        val staging = File(target.parentFile, target.name + ".part")
        try {
            val connection = URL("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.bin")
                .openConnection().apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    setRequestProperty("User-Agent", "MR-SIAVASH-EL-AGENT-Android-Build")
                }
            connection.getInputStream().use { input ->
                staging.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= 110L * 1024L * 1024L) { "Whisper Tiny asset exceeds size limit" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(staging.length() in (60L * 1024L * 1024L)..(110L * 1024L * 1024L)) {
                "Downloaded Whisper Tiny asset has an invalid size"
            }
            check(sha256(staging) == expected) { "Whisper Tiny SHA-256 verification failed" }
            if (target.exists()) target.delete()
            check(staging.renameTo(target)) { "Could not move verified Whisper Tiny asset into place" }
        } finally {
            staging.delete()
        }
    }
}


val tinyAvaCommit = "188fd27c7df8a3672f06ccc172885916256b87e6"
val tinyAvaAssets = listOf(
    Triple("g2p_encoder.onnx", 3_459_754L, "4552ee4941dd67ff3e4adb26e5c47787cd947b21"),
    Triple("g2p_decoder.onnx", 5_305_604L, "29d7ef2f6c8ca944d9ad655625e1d194a3b757a2"),
    Triple("tiny-ava-v2.onnx", 36_034_045L, "ae801508cd75ae8dae44c186a0c5c0af0f394e77"),
    Triple("en/lexicon_en.tsv", 3_454_357L, "7d74d35e416140428fcab093aa37a43b0279548d")
)
val tinyAvaAssetsRoot = layout.projectDirectory.dir("src/main/assets/models")
val downloadTinyAvaModels by tasks.registering {
    outputs.files(tinyAvaAssets.map { tinyAvaAssetsRoot.file(it.first).asFile })
    outputs.upToDateWhen { false }
    doLast {
        fun gitBlobSha1(file: File): String {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update("blob ${file.length()}\u0000".toByteArray(Charsets.UTF_8))
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        for ((relativePath, expectedSize, expectedSha) in tinyAvaAssets) {
            val target = tinyAvaAssetsRoot.file(relativePath).asFile
            if (target.isFile && target.length() == expectedSize && gitBlobSha1(target) == expectedSha) continue
            target.parentFile.mkdirs()
            val staging = File(target.parentFile, target.name + ".part")
            try {
                val url = "https://raw.githubusercontent.com/mallahyari/tiny-ava/$tinyAvaCommit/android-app/app/src/main/assets/models/$relativePath"
                val connection = URL(url).openConnection().apply {
                    connectTimeout = 20000
                    readTimeout = 180000
                    setRequestProperty("User-Agent", "MR-SIAVASH-EL-AGENT-Android-Build")
                }
                connection.getInputStream().use { input ->
                    staging.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= expectedSize) { "Tiny-Ava asset exceeds expected size: $relativePath" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(staging.length() == expectedSize) { "Tiny-Ava asset size mismatch: $relativePath" }
                check(gitBlobSha1(staging) == expectedSha) { "Tiny-Ava Git blob SHA-1 mismatch: $relativePath" }
                if (target.exists()) target.delete()
                check(staging.renameTo(target)) { "Could not move verified Tiny-Ava asset into place: $relativePath" }
            } finally {
                staging.delete()
            }
        }
    }
}

android {
    namespace = "ir.mrsiavash.elagent"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.mrsiavash.elagent"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.9.1"
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    androidResources {
        noCompress += listOf("bin", "onnx")
    }

    buildTypes {
        debug {
            // Install the test build alongside an existing production/debug app.
            // This preserves the user's current encrypted settings and API keys.
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

tasks.named("preBuild").configure {
    dependsOn(downloadWhisperTinyModel, downloadTinyAvaModels)
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
