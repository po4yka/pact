// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import org.junit.runner.RunWith
import org.junit.runners.Suite

/**
 * Runs the confirmation dialog after a text field. A text field test can leave the UI dispatcher of
 * Compose blocked for the rest of the JVM, and the dialog tests must not depend on that dispatcher.
 */
@RunWith(Suite::class)
@Suite.SuiteClasses(ContactCardTest::class, ConfirmationDialogTest::class)
class ConfirmationDialogOrderTest
