// SPDX-License-Identifier: MPL-2.0

import java.io.File
import java.util.concurrent.TimeUnit
import org.gradle.api.Project
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.w3c.dom.Element

internal fun Project.checkConnectedTests(adb: Provider<RegularFile>) {
    val suites = ConnectedTests.suites[path] ?: return
    val serial = providers.environmentVariable("ANDROID_SERIAL")
    val selection = providers.gradleProperty("android.testInstrumentationRunnerArguments.class")
    val results = layout.buildDirectory.dir("outputs/androidTest-results/connected/debug")
    tasks
        .matching { it.name == "connectedDebugAndroidTest" }
        .configureEach {
            outputs.upToDateWhen { false }
            doFirst {
                val devices = ConnectedTests.readyDevices(adb.get().asFile, serial.orNull)
                temporaryDir.resolve("devices").writeText(devices.joinToString("\n"))
            }
            doLast {
                val marker = temporaryDir.resolve("devices")
                ConnectedTests.verify(
                    results.get().asFile,
                    marker.lastModified(),
                    marker.readLines().toSet(),
                    suites,
                    selection.orNull,
                )
            }
        }
}

internal object ConnectedTests {
    private const val APP = "dev.po4yka.pact"
    private const val PLATFORM = "$APP.core.platform"

    val suites =
        mapOf(
            ":app" to
                mapOf(
                    "$APP.AccessibilityRestrictionDeviceTest" to 3,
                    "$APP.FoldWindowDeviceTest" to 1,
                    "$APP.PaymentCompatibilityTest" to 1,
                    "$APP.TrialQrDecoderDeviceTest" to 5,
                    "$APP.VaultMigrationTest" to 1,
                ),
            ":core:ffi" to
                mapOf(
                    "$APP.core.ffi.TrialDeviceNameDeviceTest" to 2,
                    "$APP.core.ffi.TrialPairingDeviceTest" to 2,
                ),
            ":feature:about" to mapOf("$APP.feature.about.PracticeAccessibilityDeviceTest" to 2),
            ":exchange" to
                mapOf(
                    "$APP.exchange.AdmissionDeviceTest" to 2,
                    "$APP.exchange.ExchangeDeviceTest" to 3,
                    "$APP.exchange.QuorumDeviceTest" to 3,
                ),
            ":core:platform" to
                mapOf(
                    "$PLATFORM.BiometricEnrollmentDeviceTest" to 1,
                    "$PLATFORM.KeystoreSecureStorageDeviceTest" to 5,
                    "$PLATFORM.SecretItemLengthDeviceTest" to 1,
                    "$PLATFORM.SlotTransferTest" to 1,
                    "$PLATFORM.VaultDeviceTest" to 1,
                    "$PLATFORM.WrappingKeyInfoDeviceTest" to 2,
                ),
        )

    fun readyDevices(adb: File, serial: String?): Set<String> {
        fun query(vararg args: String): String {
            val process = ProcessBuilder(adb.path, *args).redirectErrorStream(true).start()
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("adb did not respond in 15 seconds")
            }
            check(process.exitValue() == 0) { "adb failed. Check the test device connection." }
            return process.inputStream.bufferedReader().use { it.readText().trim() }
        }
        val devices =
            query("devices")
                .lines()
                .filter { it.endsWith("\tdevice") }
                .map { it.substringBefore('\t') }
                .filter { serial == null || it == serial }
                .toSet()
        check(devices.isNotEmpty()) { "No matching Android test device is online." }
        for (device in devices) {
            check(
                query("-s", device, "shell", "getprop", "sys.boot_completed") == "1" &&
                    query("-s", device, "shell", "pm", "path", "android").startsWith("package:"),
            ) {
                "Wait for $device to finish booting before running device tests."
            }
        }
        return devices
    }

    fun verify(
        directory: File,
        start: Long,
        devices: Set<String>,
        suites: Map<String, Int>,
        selection: String?,
    ) {
        val reports =
            directory.listFiles().orEmpty().filter {
                it.extension == "xml" && it.name.startsWith("TEST-")
            }
        val received = mutableSetOf<String>()
        for (file in reports) {
            check(file.lastModified() >= start) { "Stale Android test report: $file" }
            val root = parseManifest(file)
            val cases = root.elements("testcase")
            check(
                cases.isNotEmpty() &&
                    cases.size == root.getAttribute("tests").toInt() &&
                    listOf("failures", "errors", "skipped").all { root.getAttribute(it) == "0" } &&
                    listOf("failure", "error", "skipped").all { root.elements(it).isEmpty() },
            ) {
                "Incomplete or unsuccessful Android tests in $file"
            }
            val serials =
                root
                    .elements("property")
                    .filter { it.getAttribute("name") == "device" }
                    .map { it.getAttribute("value") }
                    .toSet()
            check(serials.size == 1 && received.add(serials.single())) {
                "Invalid test device in $file"
            }
            val names =
                cases.map { it.getAttribute("classname") + "#" + it.getAttribute("name") }.toSet()
            check(names.size == cases.size) { "Duplicate Android test in $file" }
            for (target in selection?.split(',') ?: suites.keys) {
                val count = if ('#' in target) 1 else suites[target] ?: 1
                check(names.count { it == target || it.startsWith("$target#") } >= count) {
                    "Missing Android tests for $target in $file"
                }
            }
        }
        check(received == devices) {
            "Expected Android test results from $devices, received $received"
        }
    }

    private fun Element.elements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }
}
