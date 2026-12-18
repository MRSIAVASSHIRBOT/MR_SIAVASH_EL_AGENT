import java.net.URL
import java.io.File
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val whisperTinyAsset = layout.projectDirectory.file("src/main/assets/whisper/ggml-tiny.bin")
val persianTtsArchive = layout.buildDirectory.file("downloads/vits-piper-fa_IR-gyro-medium.tar.bz2")
val persianTtsAssetDir = layout.projectDirectory.dir("src/main/assets/tts/vits-piper-fa_IR-gyro-medium")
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

val downloadPersianTtsModel by tasks.registering {
    val archive = persianTtsArchive.get().asFile
    val modelFile = persianTtsAssetDir.file("fa_IR-gyro-medium.onnx").asFile
    outputs.file(modelFile)
    doLast {
        val expected = "75dc485f0c0528b1b07800464e5c72f4229339919525b3f634aa89690988d30e"
        fun sha256(file: File): String {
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
        if (modelFile.isFile && modelFile.length() > 10L * 1024L * 1024L) return@doLast
        archive.parentFile.mkdirs()
        if (!archive.isFile || sha256(archive) != expected) {
            val staging = File(archive.parentFile, archive.name + ".part")
            try {
                val connection = URL("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-fa_IR-gyro-medium.tar.bz2")
                    .openConnection().apply {
                        connectTimeout = 20000
                        readTimeout = 120000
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
                            check(total <= 90L * 1024L * 1024L) { "Persian TTS archive exceeds size limit" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(staging.length() in (50L * 1024L * 1024L)..(90L * 1024L * 1024L)) {
                    "Persian TTS archive has an invalid size"
                }
                check(sha256(staging) == expected) { "Persian TTS archive SHA-256 verification failed" }
                if (archive.exists()) archive.delete()
                check(staging.renameTo(archive)) { "Could not move verified Persian TTS archive into place" }
            } finally {
                staging.delete()
            }
        }
        persianTtsAssetDir.asFile.deleteRecursively()
        persianTtsAssetDir.asFile.parentFile.mkdirs()
        copy {
            from(tarTree(resources.bzip2(archive)))
            into(persianTtsAssetDir.asFile.parentFile)
        }
        check(modelFile.isFile && modelFile.length() > 10L * 1024L * 1024L) {
            "Persian TTS model extraction failed or produced an invalid model"
        }
        check(persianTtsAssetDir.file("tokens.txt").asFile.isFile) { "Persian TTS tokens are missing" }
    }
}

android {
    namespace = "ir.mrsiavash.elagent"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.mrsiavash.elagent"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.9.0"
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
    dependsOn(downloadWhisperTinyModel, downloadPersianTtsModel)
}

dependencies {
    implementation("com.github.k2-fsa:sherpa-onnx:v2.0.4")
    implementation("com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
