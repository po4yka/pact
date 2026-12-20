// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking

/** Give each test a dedicated worker for blocking calls to the native library. */
internal fun runFfiTest(test: suspend (CoroutineDispatcher) -> Unit) {
    Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
        runBlocking { test(dispatcher) }
    }
}
