// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import org.junit.Assert.assertEquals
import org.junit.Test

class CodeExerciseTest {
    @Test
    fun onlyTheChosenRowDiffersByOneDigit() {
        for (difference in listOf(null, 1, 2, 3, 4)) {
            val exercise = CodeExercise(difference)
            assertEquals(4, exercise.rows.size)
            exercise.rows.forEachIndexed { index, pair ->
                assertEquals(4, pair.first.length)
                assertEquals(4, pair.second.length)
                val changes = pair.first.zip(pair.second).count { (left, right) -> left != right }
                assertEquals(if (difference == index + 1) 1 else 0, changes)
            }
        }
    }
}
