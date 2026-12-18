// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.benchmark

import android.graphics.Rect
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

/** The package of the application under test: the `benchmark` build type of `:app`. */
internal const val TARGET_PACKAGE: String = "dev.po4yka.pact"

/**
 * The visible English texts that the journeys find. The application has no test tags, so the
 * benchmark finds each element by its text or its content description. The device language must be
 * English (docs/PERFORMANCE.md).
 */
internal object PactText {
    /** `welcome_skip` of `:feature:vault`. */
    const val WELCOME_SKIP: String = "Go to vault"

    /**
     * `vault_create` of `:feature:vault`: the action of the vault screen when there is no vault.
     */
    const val CREATE_VAULT: String = "Create vault"

    /**
     * The labels of the action of the vault screen after the entry check: `vault_create`,
     * `vault_resume`, `vault_unlock`, `vault_open_security_settings`, `vault_try_again`, and
     * `vault_retry`. During the check the label is "Checking vault…".
     */
    val VAULT_ACTIONS: List<String> =
        listOf(
            CREATE_VAULT,
            "Continue setup",
            "Unlock vault",
            "Open security settings",
            "Try again",
            "Check again",
        )

    /** `about_token_label` of `:feature:about`: the content description of the About disc. */
    const val ABOUT_DISC: String = "Split Pact token"

    /** `profile_purpose_signature` of `:feature:about`: the first profile row of About. */
    const val PROFILE_ROW: String = "Digital signatures"

    /** `profile_back` of `:feature:about`: the back button of the profile screen and pane. */
    const val PROFILE_BACK: String = "Back to profiles"
}

/** The tabs of the navigation bar, in the order of the bar. */
internal enum class Tab(val label: String) {
    Vault("Vault"),
    Requests("Requests"),
    Contacts("Contacts"),
    About("About"),
}

private const val FIND_TIMEOUT_MS: Long = 5_000

/**
 * The longest time from the start to the result of the entry check, or to "Go to vault". The
 * opening steps of the Welcome lesson take about 2.8 s before "Go to vault" shows.
 */
private const val LESSON_TIMEOUT_MS: Long = 15_000
private const val IDLE_TIMEOUT_MS: Long = 2_000
private const val POLL_MS: Long = 100
private const val ANCESTOR_DEPTH: Int = 4

/**
 * The time after the last input for a spring to come to rest. The slowest token, `slowSpatial`
 * (stiffness 300, damping ratio 0.9, docs/DESIGN.md), settles in less than 0.5 s; the margin
 * catches a late frame.
 */
private const val SETTLE_MS: Long = 700
private const val MAX_SCROLLS: Int = 6
private const val SCROLL_PERCENT: Float = 0.6f

/** A fast drag: each step takes about 5 ms, so the release has a high velocity. */
private const val FLING_STEPS: Int = 4

/** A slow edge swipe: the predictive back animation follows the finger before it commits. */
private const val BACK_SWIPE_STEPS: Int = 60
private const val BACK_SWIPE_END: Float = 0.7f

/** Waits for the element of [selector] and returns it, or fails with the name of the element. */
internal fun MacrobenchmarkScope.find(selector: BySelector, name: String): UiObject2 =
    device.wait(Until.findObject(selector), FIND_TIMEOUT_MS)
        ?: error("No \"$name\" on the screen. Set the device language to English.")

/** Waits until the screen has no pending accessibility events, then until springs come to rest. */
internal fun MacrobenchmarkScope.settle() {
    device.waitForIdle(IDLE_TIMEOUT_MS)
    Thread.sleep(SETTLE_MS)
}

/**
 * Starts the application and waits for its main screen with the navigation bar. The home screen
 * comes first, so that the start always draws new frames, even when the activity is in front.
 *
 * A new process checks the vault first, and the navigation bar can show during the check. When
 * there is no vault, the Welcome lesson then shows and hides the navigation bar. "Go to vault"
 * shows after the opening steps of the lesson and closes it. Thus the function waits for the result
 * of the check: "Go to vault" or an action of the vault screen.
 */
internal fun MacrobenchmarkScope.openMainScreen() {
    pressHome()
    startActivityAndWait()
    waitForWelcome()?.let {
        it.click()
        waitForClickable(PactText.VAULT_ACTIONS)
    }
    findClickable(Tab.Vault.label)
    settle()
}

/**
 * Waits for the result of the entry check of the vault. Returns "Go to vault" of the Welcome
 * lesson, or null when the vault screen shows without the lesson. A process that is still alive can
 * show another tab: then the Vault tab is clickable, and the check came before, so the function
 * returns null. A new process starts on Vault, where the selected Vault tab is not clickable.
 */
internal fun MacrobenchmarkScope.waitForWelcome(): UiObject2? {
    val labels = listOf(PactText.WELCOME_SKIP) + PactText.VAULT_ACTIONS
    val otherTab = By.text(Tab.Vault.label).hasAncestor(By.clickable(true), ANCESTOR_DEPTH)
    val end = SystemClock.uptimeMillis() + LESSON_TIMEOUT_MS
    while (true) {
        labels
            .firstNotNullOfOrNull { clickableOrNull(it) }
            ?.let {
                return it.takeIf { found -> found.text == PactText.WELCOME_SKIP }
            }
        if (device.hasObject(otherTab)) return null
        check(SystemClock.uptimeMillis() < end) {
            "No vault screen and no Welcome lesson. Set the device language to English."
        }
        Thread.sleep(POLL_MS)
    }
}

/** Selects [tab] in the navigation bar. A screen title with the same text is not clickable. */
internal fun MacrobenchmarkScope.openTab(tab: Tab) {
    findClickable(tab.label).click()
}

/**
 * The text [text] inside a clickable element, or null. Compose puts the text on a child node of the
 * clickable node. A selected tab is not clickable, so a selected ancestor also counts. A screen
 * title with the same text has neither ancestor.
 */
private fun MacrobenchmarkScope.clickableOrNull(text: String): UiObject2? =
    device.findObject(By.text(text).hasAncestor(By.clickable(true), ANCESTOR_DEPTH))
        ?: device.findObject(By.text(text).hasAncestor(By.selected(true), ANCESTOR_DEPTH))

/** Waits for the clickable element with the text [text] and returns it. */
internal fun MacrobenchmarkScope.findClickable(text: String): UiObject2 =
    waitForClickable(listOf(text))

/**
 * Waits for a clickable element with one of the texts [texts] and returns the first that it finds.
 */
internal fun MacrobenchmarkScope.waitForClickable(
    texts: List<String>,
    timeoutMs: Long = FIND_TIMEOUT_MS,
): UiObject2 {
    val end = SystemClock.uptimeMillis() + timeoutMs
    while (true) {
        texts
            .firstNotNullOfOrNull { clickableOrNull(it) }
            ?.let {
                return it
            }
        check(SystemClock.uptimeMillis() < end) {
            "No \"${texts.joinToString("\" or \"")}\" on the screen. Set the device language to English."
        }
        Thread.sleep(POLL_MS)
    }
}

/** Scrolls the first scrollable element down until the clickable element [text] is visible. */
internal fun MacrobenchmarkScope.scrollToClickable(text: String): UiObject2 {
    repeat(MAX_SCROLLS) {
        clickableOrNull(text)?.let {
            return it
        }
        find(By.scrollable(true), "scrollable list").scroll(Direction.DOWN, SCROLL_PERCENT)
    }
    return findClickable(text)
}

/** Drags [element] sideways at a high speed and releases it, as a fling. */
internal fun MacrobenchmarkScope.fling(element: UiObject2, toEnd: Boolean) {
    val bounds: Rect = element.visibleBounds
    val distance = bounds.width()
    val startX = bounds.centerX()
    val endX = if (toEnd) startX + distance else startX - distance
    device.swipe(startX, bounds.centerY(), endX, bounds.centerY(), FLING_STEPS)
}

/**
 * Does a predictive back gesture: a slow swipe from the left edge. The device must use gesture
 * navigation. With three-button navigation the swipe does not go back, and the journey fails when
 * it checks the previous screen.
 */
internal fun MacrobenchmarkScope.backSwipe() {
    val y = device.displayHeight / 2
    val endX = (device.displayWidth * BACK_SWIPE_END).toInt()
    device.swipe(1, y, endX, y, BACK_SWIPE_STEPS)
}

/** Fails when the element of [selector] stays on the screen. */
internal fun MacrobenchmarkScope.expectGone(selector: BySelector, reason: String) {
    check(device.wait(Until.gone(selector), FIND_TIMEOUT_MS)) { reason }
}
