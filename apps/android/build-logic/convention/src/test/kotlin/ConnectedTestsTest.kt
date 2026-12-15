// SPDX-License-Identifier: MPL-2.0

import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConnectedTestsTest {
    @get:Rule val directory = TemporaryFolder()

    private fun verify(
        start: Long = 0,
        devices: Set<String> = setOf("phone"),
        selection: String? = null,
    ) = ConnectedTests.verify(directory.root, start, devices, mapOf("Suite" to 2), selection)

    private fun report(
        device: String = "phone",
        second: String = "two",
        result: String = "",
    ) =
        directory.newFile("TEST-$device.xml").apply {
            writeText(
                """
            <testsuites tests="2" failures="0" errors="0" skipped="0">
              <testsuite name="Suite">
                <properties><property name="device" value="$device"/></properties>
                <testcase classname="Suite" name="one"/>
                <testcase classname="Suite" name="$second">$result</testcase>
              </testsuite>
            </testsuites>
            """
                    .trimIndent(),
            )
        }

    @Test
    fun everyDeviceMustSupplyAFreshCompleteReport() {
        val devices = setOf("phone", "tablet")
        assertThrows(IllegalStateException::class.java) { verify() }
        val file = report()
        verify()
        assertThrows(IllegalStateException::class.java) { verify(start = file.lastModified() + 1) }
        assertThrows(IllegalStateException::class.java) { verify(devices = devices) }
        report("tablet")
        verify(devices = devices)
    }

    @Test
    fun aSkippedHardwareAssertionCannotPassEvenWithAZeroSummary() {
        report(result = "<skipped/>")
        assertThrows(IllegalStateException::class.java) { verify() }
    }

    @Test
    fun duplicateCasesCannotReplaceMissingTests() {
        report(second = "one")
        assertThrows(IllegalStateException::class.java) { verify() }
    }

    @Test
    fun aFilterRequiresTheSelectedTest() {
        report()
        verify(selection = "Suite#one")
        assertThrows(IllegalStateException::class.java) { verify(selection = "Suite#absent") }
    }
}
