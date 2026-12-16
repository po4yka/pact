// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.platform.AuthenticationSupport

internal class VaultAccessState(val state: VaultUiState, val support: SupportCheck?) {
    val report = support?.report
    private val needsLock = report?.authentication == AuthenticationSupport.SET_LOCK
    val action =
        when {
            state.operation == VaultOperation.CREATE -> VaultEntry.CREATE
            state.operation == VaultOperation.RESUME -> VaultEntry.RESUME
            state.operation == VaultOperation.UNLOCK -> VaultEntry.UNLOCK
            needsLock -> null
            state.needsReconciliation && state.entry != VaultEntry.UNLOCK -> null
            else -> state.entry
        }
    private val checking =
        state.checking ||
            support == null ||
            (action == null && state.error == null && !state.needsReconciliation && !needsLock)
    /** The device has no screen lock: the action opens the security settings. */
    val opensSettings =
        needsLock && action == null && state.error == null && !state.needsReconciliation
    val title =
        when {
            state.needsReconciliation -> R.string.vault_uncertain_title
            state.error == PactErrorCategory.CANCELLED ->
                if (state.cancelledWhileOpen) R.string.vault_action_cancelled
                else R.string.vault_sign_in_cancelled
            state.error != null -> R.string.vault_failure_title
            needsLock -> R.string.vault_set_lock_title
            checking -> R.string.vault_title
            action == VaultEntry.CREATE -> R.string.vault_new_title
            action == VaultEntry.RESUME -> R.string.vault_resume_title
            else -> R.string.vault_locked_title
        }
    val showGuidance =
        action == VaultEntry.UNLOCK ||
            (report?.authentication != AuthenticationSupport.STRONG_BIOMETRIC &&
                report?.authentication != AuthenticationSupport.DEVICE_CREDENTIAL)
    val label =
        when {
            checking -> R.string.vault_checking
            state.operation == VaultOperation.CREATE -> R.string.vault_creating
            state.operation == VaultOperation.RESUME -> R.string.vault_resuming
            state.operation == VaultOperation.UNLOCK -> R.string.vault_unlocking
            action == VaultEntry.CREATE -> R.string.vault_create
            action == VaultEntry.RESUME -> R.string.vault_resume
            action == VaultEntry.UNLOCK -> R.string.vault_unlock
            opensSettings -> R.string.vault_open_security_settings
            state.error == PactErrorCategory.CANCELLED && !state.needsReconciliation ->
                R.string.vault_try_again
            else -> R.string.vault_retry
        }
    val showDisc = !checking && (action == VaultEntry.CREATE || action == VaultEntry.UNLOCK)
    val showProgress = checking || state.busy
}
