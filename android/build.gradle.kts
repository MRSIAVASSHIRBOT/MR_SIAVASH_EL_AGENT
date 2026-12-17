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

android {
    namespace = "ir.mrsiavash.elagent"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.mrsiavash.elagent"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.8.0"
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
        noCompress += "bin"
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
    dependsOn(downloadWhisperTinyModel)
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
