// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.CoreInfo
import dev.po4yka.pact.core.ffi.CryptoProfile
import dev.po4yka.pact.core.ffi.PactCore
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProfileId
import dev.po4yka.pact.core.ffi.ProfilePurpose
import dev.po4yka.pact.core.ffi.ProfileStatus
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecureStorage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** One answer of [FakePactCore]. */
internal sealed interface Answer {
    data class Info(val info: CoreInfo) : Answer

    data class Rejection(val category: PactErrorCategory) : Answer
}

/** A [PactCore] for tests. It gives the answers in order. */
internal class FakePactCore(vararg answers: Answer) : PactCore {
    private val answers = ArrayDeque(answers.toList())

    var calls: Int = 0
        private set

    override suspend fun probeSecureStorage(
        storage: SecureStorage,
        policy: AccessPolicy,
    ): ProtectionLevel = throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)

    override suspend fun coreInfo(): CoreInfo {
        calls += 1
        return when (val answer = answers.removeFirst()) {
            is Answer.Info -> answer.info
            is Answer.Rejection -> throw PactCoreException(answer.category)
        }
    }
}

/** The description that the Rust core gives at this time. */
internal val sampleCoreInfo =
    CoreInfo(
        coreVersion = "0.1.0",
        profiles =
            persistentListOf(
                CryptoProfile(
                    id = ProfileId("Pact-Sign-1"),
                    purpose = ProfilePurpose.SIGNATURE,
                    status = ProfileStatus.CANDIDATE,
                ),
                CryptoProfile(
                    id = ProfileId("Pact-Seal-1"),
                    purpose = ProfilePurpose.CAPSULE_ENCRYPTION,
                    status = ProfileStatus.CANDIDATE,
                ),
                CryptoProfile(
                    id = ProfileId("Pact-Vault-1"),
                    purpose = ProfilePurpose.LOCAL_STORAGE_ENCRYPTION,
                    status = ProfileStatus.IMPLEMENTED_CANDIDATE,
                ),
            ),
    )

/** Replaces the main dispatcher with a test dispatcher for one test. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MainDispatcherRule(
    private val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
