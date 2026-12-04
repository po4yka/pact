// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.CoreInfo as GeneratedCoreInfo
import dev.po4yka.pact.core.ffi.generated.InternalException
import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.ProfileDescriptor
import dev.po4yka.pact.core.ffi.generated.ProfilePurpose as GeneratedProfilePurpose
import dev.po4yka.pact.core.ffi.generated.ProfileStatus as GeneratedProfileStatus
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class UniffiPactCoreTest {
    @Test
    fun eachErrorOfTheBindingsMapsToItsCategory() {
        val expected =
            mapOf(
                PactException.UnsupportedCapability() to PactErrorCategory.UNSUPPORTED_CAPABILITY,
                PactException.Locked() to PactErrorCategory.LOCKED,
                PactException.Cancelled() to PactErrorCategory.CANCELLED,
                PactException.InvalidEvidence() to PactErrorCategory.INVALID_EVIDENCE,
                PactException.StaleState() to PactErrorCategory.STALE_STATE,
                PactException.StorageFailure() to PactErrorCategory.STORAGE_FAILURE,
                PactException.MalformedInput() to PactErrorCategory.MALFORMED_INPUT,
                PactException.InternalFailure() to PactErrorCategory.INTERNAL_FAILURE,
                PactException.OutcomeUnknown() to PactErrorCategory.OUTCOME_UNKNOWN,
            )

        assertEquals(PactErrorCategory.entries.toSet(), expected.values.toSet())
        for ((exception, category) in expected) {
            assertEquals(category, exception.toCategory())
            val thrown =
                assertThrows(PactCoreException::class.java) { callCore { throw exception } }
            assertEquals(category, thrown.category)
        }
    }

    @Test
    fun anInternalErrorOfTheBindingsIsAnInternalFailure() {
        val thrown =
            assertThrows(PactCoreException::class.java) {
                callCore { throw InternalException("a panic in the core") }
            }

        assertEquals(PactErrorCategory.INTERNAL_FAILURE, thrown.category)
    }

    @Test
    fun anExceptionThatTheBindingsDoNotDeclareIsAnInternalFailure() {
        val exceptions =
            listOf(
                RuntimeException("junk remaining in buffer after lifting"),
                IllegalStateException(),
                IndexOutOfBoundsException(),
            )
        for (exception in exceptions) {
            val thrown =
                assertThrows(PactCoreException::class.java) { callCore { throw exception } }

            assertEquals(PactErrorCategory.INTERNAL_FAILURE, thrown.category)
        }
    }

    @Test
    fun aCancellationPassesThroughTheMapping() {
        val cancellation = CancellationException("cancelled")

        val thrown =
            assertThrows(CancellationException::class.java) { callCore { throw cancellation } }

        assertSame(cancellation, thrown)
    }

    @Test
    fun anErrorOfTheVirtualMachineIsNotCaught() {
        assertThrows(UnsatisfiedLinkError::class.java) {
            callCore { throw UnsatisfiedLinkError("no pact_ffi") }
        }
    }

    @Test
    fun aResultPassesThroughWithoutAChange() {
        assertEquals(7, callCore { 7 })
    }

    @Test
    fun anExceptionOfTheCoreCarriesNoDataExceptItsCategory() {
        val exception = PactCoreException(PactErrorCategory.LOCKED)

        assertEquals("LOCKED", exception.message)
        assertEquals(null, exception.cause)
    }

    @Test
    fun theDescriptionOfTheCoreKeepsEachProfileInOrder() {
        val generated =
            GeneratedCoreInfo(
                coreVersion = "1.2.3",
                profiles =
                    listOf(
                        ProfileDescriptor(
                            name = "Pact-Sign-1",
                            purpose = GeneratedProfilePurpose.SIGNATURE,
                            status = GeneratedProfileStatus.CANDIDATE,
                        ),
                        ProfileDescriptor(
                            name = "Pact-Seal-2",
                            purpose = GeneratedProfilePurpose.CAPSULE_ENCRYPTION,
                            status = GeneratedProfileStatus.CANDIDATE,
                        ),
                        ProfileDescriptor(
                            name = "Pact-Vault-1",
                            purpose = GeneratedProfilePurpose.LOCAL_STORAGE_ENCRYPTION,
                            status = GeneratedProfileStatus.IMPLEMENTED_CANDIDATE,
                        ),
                    ),
            )

        assertEquals(
            CoreInfo(
                coreVersion = "1.2.3",
                profiles =
                    persistentListOf(
                        CryptoProfile(
                            id = ProfileId("Pact-Sign-1"),
                            purpose = ProfilePurpose.SIGNATURE,
                            status = ProfileStatus.CANDIDATE,
                        ),
                        CryptoProfile(
                            id = ProfileId("Pact-Seal-2"),
                            purpose = ProfilePurpose.CAPSULE_ENCRYPTION,
                            status = ProfileStatus.CANDIDATE,
                        ),
                        CryptoProfile(
                            id = ProfileId("Pact-Vault-1"),
                            purpose = ProfilePurpose.LOCAL_STORAGE_ENCRYPTION,
                            status = ProfileStatus.IMPLEMENTED_CANDIDATE,
                        ),
                    ),
            ),
            generated.toModel(),
        )
    }
}
