import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// The version is the first "## X.Y.Z" heading of windows/CHANGELOG.md, so a release can't be cut
// without its entry. The updater compares it with the windows-v* releases.
val appVersion: String = rootDir.resolve("CHANGELOG.md").readLines()
    .firstNotNullOfOrNull { Regex("""^## (\d+\.\d+\.\d+)""").find(it)?.groupValues?.get(1) }
    ?: error("windows/CHANGELOG.md needs a \"## X.Y.Z\" heading")
version = appVersion

// FFmpeg's native libraries for the machine that runs the app: Windows for the installer (CI
// passes -Pnative=windows-x86_64), this computer's for tests and running it during development.
val native: String = (findProperty("native") as String?) ?: run {
    val os = System.getProperty("os.name").lowercase()
    val arch = if (System.getProperty("os.arch").contains("aarch64")) "arm64" else "x86_64"
    when {
        "win" in os -> "windows-$arch"
        "mac" in os -> "macosx-$arch"
        else -> "linux-$arch"
    }
}

kotlin {
    jvmToolchain(21)
}

// ONNX Runtime's jar carries a 300 MB debugging file (onnxruntime.pdb) and the libraries of every
// system. The app keeps what it runs: on Windows only the Windows ones; elsewhere (development) its own.
val onnxRaw by configurations.creating { isTransitive = false }
dependencies { onnxRaw(libs.onnxruntime) }
val onnxLean by tasks.registering(Jar::class) {
    archiveFileName.set("onnxruntime-lean.jar")
    destinationDirectory.set(layout.buildDirectory.dir("onnx"))
    val onWindows = System.getProperty("os.name").lowercase().contains("win")
    from({ onnxRaw.map { zipTree(it) } }) {
        exclude("**/*.pdb", "**/*.dSYM/**")
        if (onWindows) exclude("ai/onnxruntime/native/osx-*/**", "ai/onnxruntime/native/linux-*/**")
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.okhttp)
    implementation(libs.json)
    // The room's QR code ("Ascolta insieme").
    implementation(libs.zxing)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.swing)
    implementation(libs.jna)
    implementation(libs.jna.platform)
    implementation(libs.javacpp)
    implementation(libs.ffmpeg)
    // The karaoke's vocal model, from the slimmed ONNX Runtime jar below.
    implementation(files(onnxLean))
    runtimeOnly(variantOf(libs.javacpp) { classifier(native) })
    runtimeOnly(variantOf(libs.ffmpeg) { classifier(native) })
    testImplementation(kotlin("test-junit"))
    // Compose UI tests: right-click menus and the like, in a window that is never shown.
    testImplementation(compose.desktop.uiTestJUnit4)
}

// The app's version, for the updater and Settings.
val generateBuildConfig by tasks.registering {
    val out = layout.buildDirectory.dir("generated/buildconfig")
    inputs.property("version", appVersion)
    outputs.dir(out)
    doLast {
        val file = out.get().asFile.resolve("com/onda/seaglass/BuildConfig.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package com.onda.seaglass
            |
            |object BuildConfig {
            |    const val VERSION = "$appVersion"
            |}
            |""".trimMargin(),
        )
    }
}

// The translations: the iPhone app's own tables (the Italian text is the key), plus Windows-only
// lines in src/main/l10n-windows, as on Android.
val copyTranslations by tasks.registering(Copy::class) {
    from(rootDir.resolve("../Seaglass/Resources")) {
        include("*.lproj/Localizable.strings")
        eachFile { path = "l10n/" + file.parentFile.name.removeSuffix(".lproj") + ".strings" }
        includeEmptyDirs = false
    }
    from(projectDir.resolve("src/main/l10n-windows")) { into("l10n-windows") }
    into(layout.buildDirectory.dir("generated/l10n"))
}

sourceSets.main {
    kotlin.srcDir(generateBuildConfig)
    resources.srcDir(copyTranslations)
}

tasks.test {
    // The reason of a failure in the log, not only its line.
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // Tests that talk to the real YouTube Music skip themselves when it refuses this machine.
    systemProperty("seaglass.live", findProperty("live") ?: "false")
    // Tests never touch a real profile (settings, library, caches): they get their own folder.
    systemProperty("seaglass.home", layout.buildDirectory.dir("test-home").get().asFile.path)
    // Pictures of the interface styles (StyleScreenshotTest): -Pshots=<folder> saves them there.
    (findProperty("shots") as String?)?.let { systemProperty("seaglass.shots", it) }
    (findProperty("shotsLanguage") as String?)?.let { systemProperty("seaglass.shots.language", it) }
    // Only some of them (-PshotsOnly=seaglass-dark,player), or in another size (-PshotsSize=980x640).
    (findProperty("shotsOnly") as String?)?.let { systemProperty("seaglass.shots.only", it) }
    (findProperty("shotsSize") as String?)?.let { systemProperty("seaglass.shots.size", it) }
    // The README's and the website's pictures (ReadmeScreenshotTest): -Preadme=<folder> saves them there.
    (findProperty("readme") as String?)?.let { systemProperty("seaglass.readme", it) }
}

compose.desktop {
    application {
        mainClass = "com.onda.seaglass.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xss2m")
        nativeDistributions {
            // The app image only: the installer around it is Inno Setup's (installer/Seaglass.iss).
            targetFormats(TargetFormat.Exe)
            packageName = "Seaglass"
            packageVersion = appVersion
            description = "Seaglass"
            vendor = "Seaglass"
            includeAllModules = true
            // Beside the app: seaglass-nearby.exe, which windows.yml builds from windows/nearby into this folder.
            appResourcesRootDir.set(layout.buildDirectory.dir("app-resources"))
            windows {
                iconFile.set(project.file("src/main/resources/icon.ico"))
            }
        }
        buildTypes.release.proguard {
            isEnabled.set(false)
        }
    }
}

tasks.register("printVersion") {
    doLast { println(appVersion) }
}

// Runs the app from the build for development and CI screenshots: -Phome=<folder> keeps its
// settings and library there, -Pheadless=true plays to no sound card.
tasks.register<JavaExec>("runDev") {
    mainClass.set("com.onda.seaglass.MainKt")
    classpath = sourceSets.main.get().runtimeClasspath
    jvmArgs("-Dfile.encoding=UTF-8")
    (findProperty("home") as String?)?.let { systemProperty("seaglass.home", it) }
    (findProperty("headless") as String?)?.let { systemProperty("seaglass.headless", it) }
    (findProperty("language") as String?)?.let { systemProperty("user.language", it) }
    (findProperty("window") as String?)?.let { systemProperty("seaglass.window", it) }
    (findProperty("args") as String?)?.let { args(it.split(" ")) }
}
