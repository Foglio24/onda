package com.onda.seaglass

import com.onda.seaglass.account.SecureStore
import com.onda.seaglass.audio.Decoder
import com.onda.seaglass.audio.FileSource
import com.onda.seaglass.audio.JavaSoundSink
import com.onda.seaglass.room.HelperRadio
import java.io.File

/**
 * `Seaglass.exe --self-test`: what CI runs on Windows after installing, to know the installed app
 * works there and not only on the build machine: FFmpeg's and ONNX Runtime's libraries load, FFmpeg decodes, Windows's
 * audio outputs are listed, and the user's secrets can be protected (DPAPI). Exit code 0 when fine.
 */
object SelfTest {
    fun run(): Int {
        var failures = 0
        // The installed launcher has no console: CI reads the report from SEAGLASS_SELFTEST_OUT.
        val report = StringBuilder()
        fun println(line: String) {
            kotlin.io.println(line)
            report.appendLine(line)
        }
        fun check(ok: Boolean, what: String) {
            println((if (ok) "ok   " else "FAIL ") + what)
            if (!ok) failures++
        }
        runCatching {
            val file = File.createTempFile("seaglass-selftest", ".webm").apply { deleteOnExit() }
            SelfTest::class.java.classLoader.getResourceAsStream("selftest.webm")!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            Decoder(FileSource(file)).use { decoder ->
                val block = FloatArray(4096)
                var frames = 0L
                while (true) {
                    val count = decoder.read(block, 2048)
                    if (count == 0) break
                    frames += count
                }
                check(decoder.codecName == "Opus" && frames > Decoder.RATE * 2.5, "FFmpeg decodes Opus (${frames / Decoder.RATE.toDouble()} s)")
            }
        }.onFailure { check(false, "FFmpeg: $it") }
        // The karaoke's vocal model runs on ONNX Runtime: its Windows library (and the Visual C++ runtime
        // it needs) must load on the installed app's own Java.
        runCatching {
            com.onda.seaglass.audio.karaoke.OrtNative.prepare()
            val environment = ai.onnxruntime.OrtEnvironment.getEnvironment()
            // A tensor made and read back: the Java side and the native library agree.
            ai.onnxruntime.OnnxTensor.createTensor(environment, java.nio.FloatBuffer.wrap(floatArrayOf(1f, 2f)), longArrayOf(2)).use { tensor ->
                val back = FloatArray(2)
                tensor.floatBuffer.get(back)
                check(back[0] == 1f && back[1] == 2f, "ONNX Runtime loads and holds a tensor (karaoke)")
            }
        }.onFailure { check(false, "ONNX Runtime: $it") }
        runCatching {
            val devices = JavaSoundSink.devices()
            println("     audio outputs: $devices")
        }.onFailure { check(false, "audio outputs: $it") }
        if (WindowsIntegration.isWindows) {
            runCatching {
                SecureStore.set("selftest", "secret")
                check(SecureStore.get("selftest") == "secret", "DPAPI keeps a secret")
                SecureStore.set("selftest", null)
            }.onFailure { check(false, "DPAPI: $it") }
            // The program that finds the rooms nearby is beside the app, starts on this PC and checks itself; then it
            // answers the app (a runner has no Bluetooth: "MISSING").
            runCatching {
                val helper = HelperRadio.installed!!
                val own = ProcessBuilder(helper + "--self-test").redirectErrorStream(true).start()
                val said = own.inputStream.bufferedReader().readText()
                check(own.waitFor() == 0 && "ok" in said, "Bluetooth helper's own checks" + if (own.exitValue() == 0) "" else ": $said")
                val answered = java.util.concurrent.CountDownLatch(1)
                HelperRadio(helper) { it() }.use { radio ->
                    radio.changed = answered::countDown
                    radio.announce("ABC234")
                    // (With Bluetooth on there's no problem to tell.)
                    answered.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    println("     Bluetooth here: ${radio.problem ?: "on"}")
                }
            }.onFailure { check(false, "Bluetooth helper: $it") }
            // The program behind Windows's media panel is beside the app too, and Windows shows the song it is given.
            runCatching {
                val own = ProcessBuilder(MediaPanel.installed!! + "--self-test").redirectErrorStream(true).start()
                val said = own.inputStream.bufferedReader().readText()
                check(own.waitFor() == 0 && "ok" in said, "Media panel's own checks" + if (own.exitValue() == 0) "" else ": $said")
            }.onFailure { check(false, "Media panel: $it") }
        }
        println(if (failures == 0) "Self-test passed" else "Self-test: $failures failed")
        System.getenv("SEAGLASS_SELFTEST_OUT")?.let { runCatching { File(it).writeText(report.toString()) } }
        return if (failures == 0) 0 else 1
    }
}
