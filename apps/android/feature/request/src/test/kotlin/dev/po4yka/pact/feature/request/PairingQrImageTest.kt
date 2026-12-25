// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.PairingStage
import java.util.concurrent.Executors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The grid of the QR image: it is made away from the main thread, and the image does not flash. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class PairingQrImageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theGridOfAPartIsMadeAwayFromTheMainThread() {
        val worker = Executors.newSingleThreadExecutor()
        worker.asCoroutineDispatcher().use { dispatcher ->
            val expected = worker.submit<Thread> { Thread.currentThread() }.get()
            var actual: Thread? = null
            var shown: QrMatrix? = null
            compose.setContent {
                shown =
                    rememberQrMatrix(
                        "part",
                        { text ->
                            actual = Thread.currentThread()
                            fakeQrMatrix(text)
                        },
                        dispatcher,
                    )
            }
            compose.waitUntil { shown != null }
            assertSame(expected, actual)
            assertNotSame(Looper.getMainLooper().thread, actual)
        }
    }

    @Test
    fun theShowStepMakesTheGridAwayFromTheMainThreadByDefault() {
        var onMain: Boolean? = null
        val actions = PairingActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            Themed {
                PairingScreen(
                    PairingState(
                        PairingStep.Show(pairingProgress(PairingStage.Offer)),
                        part = "Offer|A1|0",
                    ),
                    actions,
                    { text ->
                        onMain = Looper.myLooper() == Looper.getMainLooper()
                        fakeQrMatrix(text)
                    },
                    PLACEHOLDER_SCANNER,
                )
            }
        }

        compose.waitUntil { onMain != null }
        assertFalse(checkNotNull(onMain))
    }

    @Test
    fun theImageKeepsTheGridBeforeItUntilTheNextGridIsReady() {
        val worker = StandardTestDispatcher()
        val made = mutableListOf<String>()
        var part by mutableStateOf("first")
        var shown: QrMatrix? = null
        compose.setContent {
            shown =
                rememberQrMatrix(
                    part,
                    { text ->
                        made += text
                        fakeQrMatrix(text)
                    },
                    worker,
                )
        }
        compose.waitForIdle()
        assertNull(shown)

        worker.scheduler.runCurrent()
        compose.waitForIdle()
        val first = checkNotNull(shown)

        part = "second"
        compose.waitForIdle()
        assertSame(first, shown)

        worker.scheduler.runCurrent()
        compose.waitForIdle()
        assertEquals(listOf("first", "second"), made)
        assertNotSame(first, shown)
    }
}
