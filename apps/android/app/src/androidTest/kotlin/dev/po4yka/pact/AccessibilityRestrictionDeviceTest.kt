// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.UiAutomation
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.TermsRow
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves the restriction of docs/ARCHITECTURE.md §14.9 on a device or an emulator.
 *
 * The automation service of a test connects with `FLAG_NOT_ACCESSIBILITY_TOOL`. Thus the system and
 * Compose give it what they give to an accessibility service that does not declare
 * `isAccessibilityTool`. The default automation service is an accessibility tool: it is the control
 * for a tool such as TalkBack.
 *
 * A service that is not a tool gets no root node of the protected window. To give it a node, a test
 * sets the value of the decor view to "not sensitive", then sets the protection again.
 *
 * The tests do not cover the accessibility events: Compose sends no content event to an automation
 * service. They also do not cover a touch that a service injects.
 *
 * Run the tests in `apps/android` with `./gradlew :app:connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityRestrictionDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /**
     * The control: without the value of the decor view, the service gets the root node. Thus the
     * service is connected, and the value is the cause.
     */
    @Test
    fun aServiceThatIsNotAToolGetsNoRootNodeOfTheWindow() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertTrue(it.window.decorView.isAccessibilityDataSensitive) }
            assertNotNull("a tool", instrumentation.uiAutomation.waitForRoot())

            val service = instrumentation.getUiAutomation(FLAG_NOT_ACCESSIBILITY_TOOL)
            scenario.onActivity { it.setSensitive(false) }
            assertNotNull(service.waitForRoot())

            scenario.onActivity { it.setSensitive(true) }
            service.clearCache()
            assertNull(service.rootInActiveWindow)
            scenario.onActivity { assertTrue(it.hasWindowFocus()) }
        }
    }

    /**
     * The test reads the node tree, so it proves the mark of the node that merges the texts.
     * Without the value of the decor view, only Compose hides a node. The control: a tool gets the
     * same nodes with their text, also with the full protection.
     */
    @Test
    fun aServiceThatIsNotAToolGetsNoSensitiveNodeOfCompose() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setSensitive(false)
                activity.setContent {
                    PactTheme {
                        Column {
                            TermsRow("Amount", "500.00 GEL")
                            SectionTitle("Result")
                        }
                    }
                }
            }

            val service = instrumentation.getUiAutomation(FLAG_NOT_ACCESSIBILITY_TOOL)
            val restricted = service.waitForTexts { "Result" in it }
            assertTrue("$restricted", "Result" in restricted)
            assertFalse("$restricted", restricted.any { "500.00 GEL" in it || "Amount" in it })

            scenario.onActivity { it.setSensitive(true) }
            val tool = instrumentation.uiAutomation
            val full = tool.waitForTexts { texts -> texts.any { "500.00 GEL" in it } }
            assertTrue("$full", full.any { "500.00 GEL" in it })
        }
    }

    /** The control: without the protection, the action of the service has its effect. */
    @Test
    fun theSystemRefusesAnActionOfAServiceThatIsNotATool() {
        val clicks = AtomicInteger()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setSensitive(false)
                activity.setContent {
                    Text("Press", Modifier.clickable { clicks.incrementAndGet() })
                }
            }
            val service = instrumentation.getUiAutomation(FLAG_NOT_ACCESSIBILITY_TOOL)
            service.waitForTexts { "Press" in it }
            val node = checkNotNull(service.pactRoot()?.let { nodeWithText(it, "Press") })

            assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            instrumentation.waitForIdleSync()
            assertEquals(1, clicks.get())

            scenario.onActivity { activity ->
                activity.setSensitive(true)
                assertTrue(activity.composeHost().isAccessibilityDataSensitive)
            }
            assertFalse(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            instrumentation.waitForIdleSync()
            assertEquals(1, clicks.get())
        }
    }

    private fun MainActivity.setSensitive(sensitive: Boolean) {
        window.decorView.setAccessibilityDataSensitive(
            if (sensitive) View.ACCESSIBILITY_DATA_SENSITIVE_YES
            else View.ACCESSIBILITY_DATA_SENSITIVE_NO,
        )
    }

    /** The view that has the Compose content. It gets its value from the decor view. */
    private fun MainActivity.composeHost(): View =
        window.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    private fun UiAutomation.pactRoot(): AccessibilityNodeInfo? = rootInActiveWindow?.takeIf {
        it.packageName == instrumentation.targetContext.packageName
    }

    private fun UiAutomation.waitForRoot(): AccessibilityNodeInfo? {
        repeat(ATTEMPTS) {
            clearCache()
            pactRoot()?.let { root ->
                return root
            }
            Thread.sleep(INTERVAL_MS)
        }
        return null
    }

    /** The texts of the node tree of the active window, read again until [done] agrees. */
    private fun UiAutomation.waitForTexts(done: (List<String>) -> Boolean): List<String> {
        var texts = emptyList<String>()
        repeat(ATTEMPTS) {
            clearCache()
            texts = pactRoot()?.let(::nodesOf).orEmpty().flatMap(::textsOf)
            if (done(texts)) return texts
            Thread.sleep(INTERVAL_MS)
        }
        return texts
    }

    private fun nodeWithText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? =
        nodesOf(root).firstOrNull { text in textsOf(it) }

    private fun nodesOf(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(node) + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::nodesOf)

    private fun textsOf(node: AccessibilityNodeInfo): List<String> =
        listOfNotNull(node.text, node.contentDescription).map(CharSequence::toString)

    private companion object {
        /** `UiAutomation.FLAG_NOT_ACCESSIBILITY_TOOL`: a test API, so the SDK has no constant. */
        const val FLAG_NOT_ACCESSIBILITY_TOOL = 4
        const val ATTEMPTS = 50
        const val INTERVAL_MS = 100L
    }
}
