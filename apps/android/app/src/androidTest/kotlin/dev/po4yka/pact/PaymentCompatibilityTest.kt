// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.localPaymentPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaymentCompatibilityTest {
    @Test
    fun paymentPreviewsMatchTheCoreCases() = runBlocking {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val rows =
            assets.open("payments.txt").bufferedReader().use { input ->
                input.readLines().filterNot { it.startsWith("#") }
            }
        assertTrue(rows.isNotEmpty())
        for (line in rows) {
            val fields = line.split('|')
            assertEquals(8, fields.size)
            val (amount, currency, payee, account, purpose) = fields
            val input = PaymentInput(amount, currency, payee, account, purpose)
            when (fields[5]) {
                "ok" ->
                    assertEquals(
                        RequestTerms.ClaimConfirmation(
                            fields[6],
                            currency,
                            payee,
                            fields[7],
                            purpose,
                        ),
                        localPaymentPreview(Dispatchers.Default, input),
                    )
                "malformed",
                "unsupported" ->
                    try {
                        localPaymentPreview(Dispatchers.Default, input)
                        fail("The core accepted an invalid payment")
                    } catch (error: RequestException) {
                        assertEquals(RequestFailure.Rejected, error.failure)
                    }
                else -> fail("Unknown payment outcome")
            }
        }
    }
}
