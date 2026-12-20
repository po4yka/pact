// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.benchmark

import android.app.KeyguardManager
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The frame timing of the stage 2 motion (docs/PERFORMANCE.md).
 *
 * Each test measures one journey with [FrameTimingMetric]. The optional device benchmark targets a
 * P95 `frameDurationCpuMs` of 8.3 ms or less at 120 Hz. Use the emulator to check the journeys. Its
 * timing does not represent device performance.
 *
 * Only the frames of the measure block count. The setup block starts the application and opens the
 * first screen of the journey, so the frames of the start do not count.
 */
@RunWith(AndroidJUnit4::class)
class MotionBenchmark {
    @get:Rule val rule: MacrobenchmarkRule = MacrobenchmarkRule()

    /** F11: the About seal follows a fast drag, and the release spring uses the drag velocity. */
    @Test
    fun aboutDiscDragAndRelease() =
        measure(setup = { openAbout() }) {
            val disc = find(By.desc(PactText.ABOUT_DISC), PactText.ABOUT_DISC)
            fling(disc, toEnd = true)
            settle()
            fling(disc, toEnd = false)
            settle()
            disc.click()
            settle()
            disc.click()
            settle()
        }

    /**
     * The vault entry: "Go to vault" closes the Welcome lesson, and the entry seal plays its
     * entrance on the screen that creates the vault. The lesson shows only when there is no vault,
     * and the seal shows only when the device has a screen lock. The seal plays the entrance once
     * for each vault view model, so each iteration starts a new process in the setup block.
     */
    @Test
    fun vaultEntry() {
        val keyguard =
            InstrumentationRegistry.getInstrumentation()
                .context
                .getSystemService(KeyguardManager::class.java)
        check(keyguard.isDeviceSecure) {
            "No screen lock. Set a screen lock: without it, the vault screen shows no seal."
        }
        measure(
            setup = {
                killProcess()
                startActivityAndWait()
                checkNotNull(waitForWelcome()) {
                    "No Welcome lesson. Uninstall Pact to remove the vault, then run the test again."
                }
                settle()
            },
            openFirst = false,
        ) {
            findClickable(PactText.WELCOME_SKIP).click()
            findClickable(PactText.CREATE_VAULT)
            settle()
        }
    }

    /**
     * F14 and F12: a profile row opens the profile with a shared-bounds transition, and a
     * predictive back gesture closes it. On a wide screen the profile is a pane, and the gesture
     * closes the pane.
     */
    @Test
    fun profileOpenAndPredictiveBack() =
        measure(
            setup = {
                openAbout()
                scrollToClickable(PactText.PROFILE_ROW)
                settle()
            },
        ) {
            findClickable(PactText.PROFILE_ROW).click()
            find(By.text("Profile"), "Profile")
            settle()
            backSwipe()
            expectGone(
                By.desc(PactText.PROFILE_BACK),
                "The back swipe did not close the profile. Turn on gesture navigation.",
            )
            settle()
        }

    /**
     * F12: a predictive back gesture on About goes back to Settings with the shared-axis motion.
     */
    @Test
    fun predictiveBackFromAbout() =
        measure(setup = { openAbout() }) {
            backSwipe()
            expectGone(
                By.desc(PactText.ABOUT_DISC),
                "The back swipe did not leave About. Turn on gesture navigation.",
            )
            settle()
        }

    /** F12: each tab of the navigation bar, with the shared-axis motion between destinations. */
    @Test
    fun tabSwitches() =
        measure(setup = { settle() }) {
            for (tab in listOf(Tab.Requests, Tab.Contacts, Tab.Settings, Tab.Vault)) {
                openTab(tab)
                settle()
            }
        }

    @Test
    fun codeComparison() =
        measure(
            setup = {
                openTab(Tab.Contacts)
                settle()
                scrollToClickable("All rows match")
                settle()
            },
        ) {
            findClickable("All rows match").click()
            settle()
            scrollToClickable("New codes").click()
            settle()
            scrollToClickable("All rows match")
        }

    @Test
    fun replyPractice() =
        measure(
            setup = {
                openTab(Tab.Requests)
                settle()
            },
        ) {
            for (index in 1..REPLY_EXAMPLES) {
                scrollToClickable("Request declined").click()
                settle()
                scrollToClickable(if (index == REPLY_EXAMPLES) "Start again" else "Next example")
                    .click()
                settle()
            }
            findClickable("Request declined")
        }

    /**
     * Opens About and waits until its seal is at rest, so that no frame of the tab change counts.
     */
    private fun MacrobenchmarkScope.openAbout() {
        openTab(Tab.Settings)
        scrollToClickable("About Pact").click()
        find(By.desc(PactText.ABOUT_DISC), PactText.ABOUT_DISC)
        settle()
    }

    /**
     * Runs one journey [ITERATIONS] times. When [openFirst] is true, the setup block first shows
     * the main screen with the navigation bar, then runs [setup].
     */
    private fun measure(
        setup: MacrobenchmarkScope.() -> Unit,
        openFirst: Boolean = true,
        journey: MacrobenchmarkScope.() -> Unit,
    ) =
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode(),
            startupMode = null,
            iterations = ITERATIONS,
            setupBlock = {
                if (openFirst) openMainScreen()
                setup()
            },
            measureBlock = journey,
        )

    private companion object {
        const val ITERATIONS: Int = 10
        const val REPLY_EXAMPLES: Int = 5

        /** The instrumentation argument that selects the compilation mode. */
        const val COMPILATION_ARGUMENT: String = "pact.compilation"

        /**
         * `full` (the default) compiles the application ahead of time, as after a long use. `none`
         * runs it with no ahead-of-time compilation, as just after an install: the worst case.
         */
        fun compilationMode(): CompilationMode =
            when (
                val mode =
                    InstrumentationRegistry.getArguments().getString(COMPILATION_ARGUMENT, "full")
            ) {
                "full" -> CompilationMode.Full()
                "none" -> CompilationMode.None()
                else -> error("Unknown $COMPILATION_ARGUMENT \"$mode\"; use full or none")
            }
    }
}
