// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.Freshness
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en")
class DeadlineCompatibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun deadlineLabelsMatchTheCoreCases() {
        val start = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        val vectors =
            generateSequence(start) { it.parentFile }
                .map { File(it, "crates/pact-test-vectors/vectors/deadlines.txt") }
                .first { it.isFile }
        val rows =
            vectors
                .readLines()
                .filterNot { it.startsWith("#") }
                .map {
                    val fields = it.split('|')
                    assertEquals(3, fields.size)
                    fields[0] to fields[2]
                }
        assertTrue(rows.isNotEmpty())
        val deadline = NOW.plusSeconds(300)
        compose.setContent {
            Column {
                for ((elapsed, _) in rows) {
                    val now = NOW.plusMillis(elapsed.toLong())
                    Text(
                        deadlineText(Freshness.Interactive, deadline, now),
                        Modifier.testTag(elapsed),
                    )
                }
            }
        }
        for ((elapsed, expected) in rows) {
            compose.onNodeWithTag(elapsed).assertTextEquals(expected)
        }
    }
}
