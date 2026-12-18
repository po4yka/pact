// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComponentsTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun eachAcceptedCodePartCountsOnce() {
        assertEquals(0, ScanParts(setOf(1), total = null).count)
        assertEquals(0, ScanParts(setOf(0), total = -1).count)
        composeRule.setContent {
            Themed {
                Column {
                    Row {
                        for (stage in 0..2) SplitDisc(stage, Modifier.size(96.dp))
                    }
                    ScanProgress(ScanParts(setOf(-1, 0, 0, 2, 4), total = 4))
                }
            }
        }
        composeRule.onNodeWithText("Code parts read: 2 of 4").assertIsDisplayed()
        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/pairing.png")
    }

    @Test
    fun aStatusViewIsOneNodeWithItsLabelAndItsDetail() {
        val fact = sampleResultFacts.last()
        composeRule.setContent { Themed { StatusView(fact) } }

        composeRule
            .onNode(hasText(fact.label) and hasText(checkNotNull(fact.detail)))
            .assertIsDisplayed()
        composeRule.onAllNodesWithText(fact.label).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "w411dp-h1000dp")
    fun theFactListKeepsTheOrderOfTheFacts() {
        composeRule.setContent {
            Themed { LazyColumn { factList(sampleResultFacts, title = "Result") } }
        }

        val tops = sampleResultFacts.map { fact -> composeRule.onNodeWithText(fact.label).top() }
        val notice =
            composeRule.onNode(
                hasText(checkNotNull(sampleResultFacts.last().detail)) and isHeading(),
            )
        assertTrue(notice.top() < tops.first())
        assertEquals(tops.sorted(), tops)
        assertTrue(composeRule.onNodeWithText("Result").top() < tops.first())
        composeRule.onNode(hasText("Result") and isHeading()).assertIsDisplayed()
    }

    @Test
    fun theSummaryPrefersARejectionToAnEarlierWarning() {
        val rejected = StatusContent(StatusRole.Rejected, StatusSymbol.Block, "Revoked")
        composeRule.setContent {
            Themed { LazyColumn { factList(listOf(sampleResultFacts.last(), rejected)) } }
        }
        composeRule.onNode(hasText(rejected.label) and isHeading()).assertIsDisplayed()
        composeRule.onAllNodesWithText(rejected.label).assertCountEquals(2)
    }

    @Test
    fun verifiedFactsHaveNoWarning() {
        composeRule.setContent {
            Themed {
                LazyColumn { factList(sampleResultFacts.filter { it.role == StatusRole.Verified }) }
            }
        }
        composeRule.onNode(isHeading()).assertDoesNotExist()
    }

    @Test
    fun aLongTermsValueWrapsAndIsNotTruncated() {
        val value = sampleTerms.single { it.title == "Purpose" }.value
        composeRule.setContent {
            Themed { TermsRow(title = "Purpose", value = value, modifier = Modifier.width(NARROW)) }
        }

        val layout = composeRule.onNodeWithText(value, useUnmergedTree = true).textLayout()
        assertFalse(layout.hasVisualOverflow)
        assertTrue(layout.lineCount > 1)
    }

    @Test
    fun eachValueStyleUsesItsTypeRoleAndTabularFiguresOnlyForFigures() {
        var titleMedium: TextStyle? = null
        var headlineSmall: TextStyle? = null
        composeRule.setContent {
            Themed {
                titleMedium = MaterialTheme.typography.titleMedium
                headlineSmall = MaterialTheme.typography.headlineSmall
                LazyColumn {
                    item { TermsRow("Amount", "500.00 GEL", style = TermsValueStyle.Amount) }
                    item {
                        TermsRow(
                            "Answer by",
                            "2 December 2026, 14:05",
                            style = TermsValueStyle.TabularFigures,
                        )
                    }
                    item { TermsRow("Payee", "Boris Ivanov", style = TermsValueStyle.Payee) }
                }
            }
        }

        val amount = composeRule.onNodeWithText("500.00 GEL", useUnmergedTree = true).textLayout()
        val date =
            composeRule
                .onNodeWithText("2 December 2026, 14:05", useUnmergedTree = true)
                .textLayout()
        val payee = composeRule.onNodeWithText("Boris Ivanov", useUnmergedTree = true).textLayout()
        assertEquals("tnum", amount.layoutInput.style.fontFeatureSettings)
        assertEquals(checkNotNull(headlineSmall).fontSize, amount.layoutInput.style.fontSize)
        assertEquals("tnum", date.layoutInput.style.fontFeatureSettings)
        assertEquals(checkNotNull(titleMedium).fontWeight, payee.layoutInput.style.fontWeight)
        assertEquals(payee.layoutInput.style.fontSize, date.layoutInput.style.fontSize)
        assertNull(payee.layoutInput.style.fontFeatureSettings)
    }

    @Test
    fun aTermsRowIsOneNodeWithItsTitleAndItsValue() {
        composeRule.setContent { Themed { TermsRow("Amount", "500.00 GEL") } }

        composeRule.onNode(hasText("Amount") and hasText("500.00 GEL")).assertIsDisplayed()
    }

    @Test
    fun theContactHeaderShowsTheNameAsAHeadingTheDeviceAndTheStatus() {
        composeRule.setContent {
            Themed {
                ContactHeader(
                    localName = "Boris",
                    deviceName = "Pixel of Boris",
                    status = TrustStatePresentation.Verified.content(),
                )
            }
        }

        composeRule
            .onNode(hasText("Boris") and isHeading(), useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Pixel of Boris").assertIsDisplayed()
        composeRule.onNodeWithText("Verified in person").assertIsDisplayed()
    }

    /**
     * The status view of the header has the leading and trailing edges of the rows below it, also
     * with large text. In the list item, it started after the slot of the icon.
     */
    @Test
    fun theStatusViewOfTheContactHeaderHasTheEdgesOfTheContent() {
        var scale by mutableFloatStateOf(1f)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = density.density, fontScale = scale),
            ) {
                Themed {
                    Column(Modifier.width(HEADER_WIDTH)) {
                        ContactHeader(
                            localName = "Boris",
                            deviceName = "Pixel of Boris",
                            status = TrustStatePresentation.Verified.content(),
                        )
                        SectionTitle("Facts")
                    }
                }
            }
        }

        for (fontScale in listOf(1f, LARGE_FONT_SCALE)) {
            scale = fontScale
            composeRule.waitForIdle()
            val status = composeRule.onNodeWithText("Verified in person").getBoundsInRoot()
            val row = composeRule.onNode(hasText("Facts"), useUnmergedTree = true).getBoundsInRoot()
            val message = "at the font scale $fontScale"
            assertEquals(message, row.left.value, status.left.value, 1f)
            assertEquals(message, CONTENT_EDGE_DP, status.left.value, 1f)
            assertEquals(message, HEADER_WIDTH.value - CONTENT_EDGE_DP, status.right.value, 1f)
            composeRule.onRoot().assertAccessible()
        }
    }

    /**
     * Compose reads the property from the node itself, not from its parent and not from the nodes
     * that it merges. Thus the test reads each node in the unmerged tree: the node that merges the
     * texts, then each text node.
     */
    @Test
    fun theNodesWithTheDataOfARequestOrOfAContactAreSensitiveData() {
        val fact = sampleResultFacts.last()
        composeRule.setContent {
            Themed {
                LazyColumn {
                    item { TermsRow("Amount", "500.00 GEL") }
                    item { FactListItem(fact) }
                    item {
                        ContactHeader(
                            localName = "Boris",
                            deviceName = "Pixel of Boris",
                            status = TrustStatePresentation.Verified.content(),
                        )
                    }
                    item { SectionTitle("Result") }
                }
            }
        }

        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        for (text in listOf("500.00 GEL", fact.label, "Boris", "Verified in person")) {
            val id = composeRule.onNode(hasText(text)).fetchSemanticsNode().id
            val sameNode = SemanticsMatcher("has the ID $id") { node -> node.id == id }
            composeRule.onNode(sameNode and sensitive, useUnmergedTree = true).assertExists()
        }
        val detail = checkNotNull(fact.detail)
        composeRule.onNode(hasText(fact.label) and hasText(detail) and sensitive).assertExists()
        composeRule.onAllNodes(hasText(fact.label)).assertCountEquals(1)
        val anyText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)
        composeRule.onAllNodes(anyText and !sensitive, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNode(hasText("Result") and !sensitive, useUnmergedTree = true).assertExists()
    }

    /**
     * A fact row is one TalkBack element. The [FactListItem] merges its children, and the status
     * view in it does not merge them a second time. A second merging node makes two TalkBack stops
     * for one fact, and the first stop has no text.
     */
    @Test
    fun aFactRowIsOneNodeThatMergesItsChildren() {
        composeRule.setContent { Themed { FactListItem(sampleResultFacts.last()) } }

        val merging =
            SemanticsMatcher("merges its children") { node ->
                node.config.isMergingSemanticsOfDescendants
            }
        composeRule.onAllNodes(merging, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = GALLERY)
    fun theLightGalleryAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { ComponentGallery(darkTheme = false) }

        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/components_light.png")
    }

    @Test
    @Config(qualifiers = GALLERY)
    fun theDarkGalleryAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { ComponentGallery(darkTheme = true) }

        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/components_dark.png")
    }

    @Test
    @Config(qualifiers = LARGE_TEXT_GALLERY)
    fun theGalleryWithLargeTextAgreesWithItsRecordedScreenshot() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides
                    Density(density = density.density, fontScale = LARGE_FONT_SCALE),
            ) {
                ComponentGallery(darkTheme = false)
            }
        }

        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/components_large_text.png")
    }

    @Test
    @Config(qualifiers = EXPANDED_GALLERY)
    fun theGalleryInAnExpandedWindowAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { ComponentGallery(darkTheme = false) }

        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/components_expanded.png")
    }

    private fun SemanticsNodeInteraction.top(): Float = fetchSemanticsNode().boundsInRoot.top

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
        checkNotNull(action?.action).invoke(results)
        return results.single()
    }

    private companion object {
        /** The largest font scale of the system settings. */
        const val LARGE_FONT_SCALE = 2f

        /**
         * The width of the column around a contact header: less than the 320 dp of the test window.
         */
        val HEADER_WIDTH = 300.dp

        /** The leading and trailing padding of a Material 3 list item, in dp. */
        const val CONTENT_EDGE_DP = 16f

        /** A narrow row, so that a long value needs more than one line. */
        val NARROW = 200.dp

        /** A window that is tall enough to show the whole gallery. */
        const val GALLERY = "w411dp-h2000dp"
        const val LARGE_TEXT_GALLERY = "w411dp-h3400dp"
        const val EXPANDED_GALLERY = "w840dp-h2000dp"
    }
}

@Composable
@NonRestartableComposable
private fun Themed(content: @Composable () -> Unit) {
    PactTheme(darkTheme = false, content = content)
}
