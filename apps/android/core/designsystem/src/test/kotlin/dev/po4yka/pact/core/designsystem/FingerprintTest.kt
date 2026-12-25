// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.VerbatimTtsAnnotation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ID = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"
private const val CODE = "2abb36f176f54a939dff487d7f9d6ac152d0a354a0cad8848b696dce99ee1186"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h700dp-xxhdpi")
class FingerprintTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aGroupHasFourCharacters() {
        assertEquals(
            "2abb 36f1 76f5 4a93 9dff 487d 7f9d 6ac1\n52d0 a354 a0ca d884 8b69 6dce 99ee 1186",
            fingerprintLines(ID, 8),
        )
        assertEquals(listOf(4, 8), listOf(4, 2).map { fingerprintLines(ID, it).lines().size })
        assertEquals("ABC", fingerprintLines("ABC", 8))
    }

    @Test
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi", fontScale = 2f)
    fun aNarrowDialogAtLargeTextHasTwoGroupsOnALine() {
        var line = 0f
        compose.setContent {
            PactTheme(darkTheme = false) {
                line = with(LocalDensity.current) { 18.sp.toPx() * 28 / 18 }
                AlertDialog({}, {}, text = { FingerprintBlock("Device fingerprint", ID) })
            }
        }
        val code = compose.onNodeWithText(CODE, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(8, (code.size.height / line).roundToInt())
    }

    @Test
    fun copyPutsTheFullCodeInASensitiveClip() {
        show()
        compose.onNodeWithContentDescription("Copy device fingerprint · Phone").performClick()
        compose.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val clip = checkNotNull(context.getSystemService(ClipboardManager::class.java).primaryClip)
        assertEquals(CODE, clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    @Test
    fun anAccessibilityToolReadsTheCodeByCharacterAndTheTextIsSensitive() {
        show()
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        compose.onAllNodesWithText(CODE, useUnmergedTree = true).assertCountEquals(3)
        for (node in
            compose.onAllNodesWithText(CODE, useUnmergedTree = true).fetchSemanticsNodes()) {
            assertTrue(sensitive.matches(node))
            val text = node.config[SemanticsProperties.Text].single()
            assertEquals(
                listOf(VerbatimTtsAnnotation(CODE)),
                text.getTtsAnnotations(0, text.length).map { it.item },
            )
        }
        val copy = hasContentDescription("Copy device fingerprint · Phone")
        assertTrue(sensitive.matches(compose.onNode(copy).fetchSemanticsNode()))
    }

    @Test fun theBlockInTheLightTheme() = capture("fingerprint")

    @Test fun theBlockInTheDarkTheme() = capture("fingerprint_dark", dark = true)

    @Test
    @Config(qualifiers = "w390dp-h1400dp-xxhdpi", fontScale = 2f)
    fun theBlockAtLargeText() = capture("fingerprint_large")

    @Test
    @Config(qualifiers = "iw-ldrtl-w390dp-h700dp-xxhdpi")
    fun theBlockKeepsTheOrderOfTheCodeInARightToLeftLayout() =
        capture("fingerprint_rtl", direction = LayoutDirection.Rtl)

    @Test
    @Config(qualifiers = "w320dp-h700dp-xxhdpi")
    fun theBlockOnANarrowScreen() = capture("fingerprint_narrow")

    private fun capture(
        name: String,
        dark: Boolean = false,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        show(dark, direction)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun show(dark: Boolean = false, direction: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                PactTheme(darkTheme = dark) {
                    Surface {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            FingerprintBlock(
                                "Device fingerprint",
                                ID,
                                large = false,
                                copyOwner = "Phone",
                            )
                            FingerprintBlock("Device fingerprint", ID)
                            TermsRow("Device fingerprint", ID, style = TermsValueStyle.Fingerprint)
                        }
                    }
                }
            }
        }
    }
}
