// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Pass -e fold vertical or -e fold horizontal to require a real fold in the test window. */
@RunWith(AndroidJUnit4::class)
class FoldWindowDeviceTest {
    @Test
    fun aSinglePaneUsesContinuousWindowSpace() {
        val required = InstrumentationRegistry.getArguments().getString("fold")
        val matched = CountDownLatch(1)
        val last = AtomicReference("No layout")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val info = currentWindowAdaptiveInfoV2()
                    val fold = info.windowFold()
                    DestinationPanes(fold, span = false) {
                        Box(
                            Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
                                val bounds = coordinates.boundsInWindow()
                                val axis =
                                    when (fold?.vertical) {
                                        null -> "flat"
                                        true -> "vertical"
                                        false -> "horizontal"
                                    }
                                last.set(
                                    "Expected $required, received $axis. $bounds, ${info.windowPosture.hingeList}",
                                )
                                val clear =
                                    info.windowPosture.hingeList.all { hinge ->
                                        val edge = hinge.bounds
                                        (hinge.isFlat &&
                                            !hinge.isOccluding &&
                                            !hinge.isSeparating) ||
                                            bounds.right <= edge.left ||
                                            bounds.left >= edge.right ||
                                            bounds.bottom <= edge.top ||
                                            bounds.top >= edge.bottom
                                    }
                                if (
                                    !bounds.isEmpty &&
                                        clear &&
                                        (required == null || required == axis)
                                )
                                    matched.countDown()
                            },
                        )
                    }
                }
            }
            val found = matched.await(8, TimeUnit.SECONDS)
            assertTrue(last.get(), found)
        }
    }
}
