// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The manifest of a library test does not support RTL, so a test sets the direction. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextDirectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "ur-rPK-ldrtl-w390dp-h700dp")
    fun aRightToLeftLayoutKeepsTheOrderOfCriticalValues() {
        val id = "01234567 89abcdef 01234567 89abcdef"
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PactTheme(darkTheme = false) {
                    Surface {
                        Column(Modifier.fillMaxWidth()) {
                            TermsRow(
                                "Amount",
                                "25\u202F000.00\u00A0GEL",
                                style = TermsValueStyle.Amount,
                            )
                            TermsRow(
                                "Account",
                                "1234 5678 9012 3456",
                                style = TermsValueStyle.TabularFigures,
                            )
                            TermsRow("IBAN", "GE29 NB00 0000 0101 9049 17")
                            TermsRow("Fingerprint", id)
                            TermsRow("Purpose", "Rent (December).")
                            Text(isolated("אבי") + " · " + id)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/terms_rtl.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h200dp")
    fun aRightToLeftNameStaysAtTheLeftEdgeOfALeftToRightLayout() {
        compose.setContent {
            PactTheme(darkTheme = false) {
                Surface { Text("Device name (self-reported)\nאבי 12", Modifier.fillMaxWidth()) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/name_ltr.png")
    }

    @Test
    fun onlyANameWithRightToLeftLettersGetsAnIsolate() {
        assertEquals("\u2068אבי 12\u2069", isolated("אבי 12"))
        assertEquals("Борис 12", isolated("Борис 12"))
        assertEquals("", isolated(""))
    }

    @Test
    @Config(qualifiers = "ur-rPK")
    fun aLanguageWithoutTextsUsesTheEnglishLocale() = assertTextLocale("en")

    /** Android names Hebrew with the old code `iw`, the texts with `he`. */
    @Test
    @Config(qualifiers = "iw-rIL")
    fun hebrewUsesItsLocale() = assertTextLocale(Locale.forLanguageTag("he").language)

    @Test
    @Config(qualifiers = "ar-rEG")
    fun anArabicRegionFormatsADateWithTheDigitsOfTheOtherPhone() {
        var locale = Locale.ROOT
        compose.setContent { locale = textLocale() }
        compose.waitForIdle()
        assertEquals("ar", locale.language)
        val date =
            DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(15_000_000_000))
        assertTrue(date, date.contains("1970"))
    }

    @Test
    @Config(qualifiers = "ru-rRU")
    fun aTranslatedLanguageUsesItsLocale() = assertTextLocale("ru")

    private fun assertTextLocale(language: String) {
        var locale: Locale? = null
        compose.setContent { locale = textLocale() }
        compose.waitForIdle()
        assertEquals(language, locale?.language)
    }
}
