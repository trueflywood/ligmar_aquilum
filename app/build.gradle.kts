import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

apply(from = "explain-model.gradle.kts")

val explainLlamaDir = extra["explainLlamaDir"] as File
val explainModelLibs = extra["explainModelLibs"] as File
val bundleExplainModel = (findProperty("explainModel") as String?)?.toBoolean() ?: true

android {
    namespace = "com.trueflywood.ligmaraquilum"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "27.2.12479018"

    defaultConfig {
        // New permanent id: old com.trueflywood.ligmaraquilum can leave
        // invisible install conflicts after Studio installs / partial uninstalls.
        applicationId = "com.trueflywood.ligmaradvisor"
        minSdk = 26
        targetSdk = 36
        versionCode = 80
        versionName = "0.1.79"

        externalNativeBuild {
            cmake {
                abiFilters += "arm64-v8a"
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_STL=c++_static",
                    "-DLLAMA_SRC=${explainLlamaDir.absolutePath}",
                )
                targets += "ligmar_explain"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            keepDebugSymbols += "**/libqwen3_5_2b_model.so"
        }
    }

    if (bundleExplainModel) {
        sourceSets.getByName("main").jniLibs.srcDir(explainModelLibs)
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            // Decode KEYSTORE_BASE64 → local file (never commit). See docs/SIGNING.md.
            val b64 = System.getenv("KEYSTORE_BASE64")
            val storePasswordEnv = System.getenv("KEYSTORE_PASSWORD")
            val keyAliasEnv = System.getenv("KEY_ALIAS")
            val keyPasswordEnv = System.getenv("KEY_PASSWORD")
            val explicitFile = System.getenv("KEYSTORE_FILE")

            val resolvedStoreFile: File? = when {
                !explicitFile.isNullOrBlank() -> file(explicitFile)
                !b64.isNullOrBlank() -> {
                    val out = file("${rootProject.layout.buildDirectory.get().asFile}/ligmar-release.keystore")
                    out.parentFile.mkdirs()
                    out.writeBytes(Base64.getDecoder().decode(b64.trim()))
                    out
                }
                else -> null
            }

            if (resolvedStoreFile != null &&
                storePasswordEnv != null &&
                keyAliasEnv != null &&
                keyPasswordEnv != null
            ) {
                storeFile = resolvedStoreFile
                storePassword = storePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val releaseSigning = signingConfigs.getByName("release")
            // Never fall back to debug for release. Missing secrets → fail only on release tasks.
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = false
        unitTests.all {
            // Robolectric fetches android-all at runtime from Maven Central;
            // use a mirror so cloud VMs are not blocked by 429 rate limits.
            it.systemProperty(
                "robolectric.dependency.repo.url",
                "https://maven.aliyun.com/repository/central",
            )
        }
    }
}

tasks.configureEach {
    if (name.startsWith("configureCMake")) dependsOn("fetchLlamaCpp")
    if (bundleExplainModel && name.startsWith("merge") && name.endsWith("JniLibFolders")) {
        dependsOn("fetchExplainModel")
    }
}

afterEvaluate {
    val releaseConfigured = android.signingConfigs.getByName("release").storeFile != null
    listOf("assembleRelease", "bundleRelease", "packageRelease").forEach { name ->
        tasks.findByName(name)?.doFirst {
            check(releaseConfigured) {
                "Release signing is not configured. Set KEYSTORE_BASE64 (or KEYSTORE_FILE), " +
                    "KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD. See docs/SIGNING.md."
            }
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    // On-device OCR (фаза 2b): Tesseract rus — ML Kit latin не умеет кириллицу.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // Опциональный fallback / цифры; не используется по умолчанию.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
