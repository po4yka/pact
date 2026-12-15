// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.annotation.StringRes
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProfilePurpose
import dev.po4yka.pact.core.ffi.ProfileStatus

@StringRes
internal fun ProfilePurpose.labelRes(): Int =
    when (this) {
        ProfilePurpose.SIGNATURE -> R.string.profile_purpose_signature
        ProfilePurpose.CAPSULE_ENCRYPTION -> R.string.profile_purpose_capsule_encryption
        ProfilePurpose.LOCAL_STORAGE_ENCRYPTION -> R.string.profile_purpose_local_storage_encryption
    }

@StringRes
internal fun ProfileStatus.usageRes(): Int =
    when (this) {
        ProfileStatus.IMPLEMENTED_CANDIDATE -> R.string.profile_used
        ProfileStatus.CANDIDATE -> R.string.profile_unused
    }

@StringRes
internal fun ProfileStatus.labelRes(): Int =
    when (this) {
        ProfileStatus.IMPLEMENTED_CANDIDATE -> R.string.profile_status_implemented_candidate
        ProfileStatus.CANDIDATE -> R.string.profile_status_candidate
    }

@StringRes
internal fun ProfileStatus.descriptionRes(): Int =
    when (this) {
        ProfileStatus.IMPLEMENTED_CANDIDATE ->
            R.string.profile_status_implemented_candidate_description
        ProfileStatus.CANDIDATE -> R.string.profile_status_candidate_description
    }

@StringRes
internal fun PactErrorCategory.messageRes(): Int =
    when (this) {
        PactErrorCategory.UNSUPPORTED_CAPABILITY -> R.string.error_unsupported_capability
        PactErrorCategory.LOCKED -> R.string.error_locked
        PactErrorCategory.CANCELLED -> R.string.error_cancelled
        PactErrorCategory.INVALID_EVIDENCE -> R.string.error_invalid_evidence
        PactErrorCategory.STALE_STATE -> R.string.error_stale_state
        PactErrorCategory.STORAGE_FAILURE -> R.string.error_storage_failure
        PactErrorCategory.MALFORMED_INPUT -> R.string.error_malformed_input
        PactErrorCategory.INTERNAL_FAILURE -> R.string.error_internal_failure
        PactErrorCategory.OUTCOME_UNKNOWN -> R.string.error_outcome_unknown
    }
