plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * The iPhone app's translations, used as they are: the keys are the app's Italian text, so the
 * Android app reads the same files (`L10n`) and both apps always say the same things.
 */
abstract class CollectStrings : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun collect() {
        val out = outputDir.get().asFile.resolve("l10n")
        out.deleteRecursively()
        out.mkdirs()
        sources.files.forEach { file ->
            val language = file.parentFile.name.removeSuffix(".lproj")
            file.copyTo(out.resolve("$language.strings"), overwrite = true)
        }
    }
}

val collectStrings = tasks.register<CollectStrings>("collectStrings") {
    sources.from(fileTree(rootDir.resolve("../Seaglass/Resources")) { include("*.lproj/Localizable.strings") })
    outputDir.set(layout.buildDirectory.dir("generated/l10n"))
}

// The release key stays out of the repository: CI builds the keystore from the ANDROID_SIGNING_KEY
// secret and the public certificate in signing/ (see .github/workflows/android.yml). Without it,
// builds are signed with the computer's debug key, which can't update an installed release.
val keystore = System.getenv("SEAGLASS_KEYSTORE")?.let(::file)?.takeIf { it.exists() }

android {
    namespace = "com.onda.seaglass"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.onda.seaglass"
        minSdk = 29
        targetSdk = 37
        versionCode = 35
        versionName = "0.21.2"
        buildConfigField("boolean", "SCREENSHOT_AUDIO", "false")
    }

    // Only the app's languages: the libraries' other translations stay out of the APK.
    androidResources {
        localeFilters += listOf("it", "en", "fr", "es", "de", "pt", "zh-rCN", "zh-rTW", "zh-rHK", "ja", "ru", "tr", "ar")
    }

    signingConfigs {
        if (keystore != null) {
            create("seaglass") {
                storeFile = keystore
                storePassword = System.getenv("SEAGLASS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SEAGLASS_KEY_ALIAS") ?: "seaglass"
                keyPassword = System.getenv("SEAGLASS_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (keystore != null) signingConfig = signingConfigs.getByName("seaglass")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName(if (keystore != null) "seaglass" else "debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("screenshot") {
            initWith(getByName("release"))
            isDebuggable = true
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "SCREENSHOT_AUDIO", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // One APK per processor: the translation models' native code is large. Phones are arm64 (or
    // 32-bit ARM, rarely); x86_64 is only for the emulator that takes CI's screenshots.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // The checks that draw the app's own layouts and screens need its resources.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
            // Robolectric's Android jars, from Google's mirror of Maven Central.
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
        }
    }
    packaging {
        resources.excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/NOTICE*", "DebugProbesKt.bin")
        // Native libraries compressed in the APK (ONNX Runtime alone is 34 MB as it is): a download
        // of about half the size, unpacked once when the app installs.
        jniLibs.useLegacyPackaging = true
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(collectStrings, CollectStrings::outputDir)
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.palette)
    // Spotify's own page, to import from the user's account (SpotifySession).
    implementation(libs.androidx.webkit)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.okhttp)
    // The room's QR code ("Ascolta insieme").
    implementation(libs.zxing)
    implementation(libs.haze)
    implementation(libs.haze.glass)
    implementation(libs.haze.blur)
    implementation(libs.coroutines.android)
    // Lyrics translation on the phone (models downloaded once per language).
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)
    // AI karaoke: the vocal model (downloaded on first use) run on the phone.
    implementation(libs.onnxruntime.android)
    // The music on a Google Cast device (GoogleCast), and the list of those nearby.
    implementation(libs.cast.framework)
    implementation(libs.androidx.mediarouter)

    // The checks in src/test run on the computer (or CI) against the real services.
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.robolectric)
    // The app's screens drawn and tapped in the checks.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    // The same ONNX Runtime API for the computer, to run the karaoke's model in the checks.
    testImplementation(libs.onnxruntime.jvm)
}

// The Android build of ONNX Runtime can't load on the computer: the checks use the desktop one.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
}
