// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import kotlinx.coroutines.CoroutineDispatcher

/**
 * Release builds have no trial path, ARCHITECTURE.md §18.2. This function always returns null, and
 * it never calls [signer] or [deviceNames].
 */
@Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
public fun requestSession(
    signer: () -> ApprovalSigner,
    dispatcher: CoroutineDispatcher,
    deviceNames: () -> List<String>,
    store: () -> RequestStore,
): RequestSession? = null
