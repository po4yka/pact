// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.generated.OperationStage
import dev.po4yka.pact.core.ffi.generated.operationGuidance
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OperationCompatibilityTest {
    @Test
    fun guidanceMatchesTheCommonCases() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val rows =
            assets.open("lifecycle.txt").bufferedReader().use { input ->
                input.readLines().filterNot { it.startsWith("#") }
            }
        assertEquals(OperationStage.entries.size, rows.size)
        OperationStage.entries.zip(rows).forEach { (stage, row) ->
            assertEquals(row, "${stage.name}|${operationGuidance(stage).name}")
        }
    }
}
