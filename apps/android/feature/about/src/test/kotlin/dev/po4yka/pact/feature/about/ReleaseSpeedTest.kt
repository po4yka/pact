// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseSpeedTest {
    @Test
    fun theReleaseContinuesTheSpeedOfTheFingerInBothDirections() {
        assertEquals(-2f, releaseSpeed(distance = 0.5f, speed = -2f), 0f)
        assertEquals(-2f, releaseSpeed(distance = -0.5f, speed = 2f), 0f)
        assertEquals(2f, releaseSpeed(distance = 0.5f, speed = 2f), 0f)
    }

    @Test
    fun aReleaseBeyondTheTravelOrAtRestHasNoOutwardSpeed() {
        assertEquals(0f, releaseSpeed(distance = 1.4f, speed = 6f), 0f)
        assertEquals(-6f, releaseSpeed(distance = 1.4f, speed = -6f), 0f)
        assertEquals(0f, releaseSpeed(distance = 0f, speed = -90f), 0f)
    }

    @Test
    fun aFlickHasALimit() {
        assertEquals(-30f, releaseSpeed(distance = 0.2f, speed = -900f), 0f)
    }
}
