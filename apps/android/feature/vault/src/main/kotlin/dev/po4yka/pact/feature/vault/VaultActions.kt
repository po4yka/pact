// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

internal class VaultActions(
    val save: (String) -> Unit,
    val rotate: () -> Unit,
    val verify: () -> Unit,
    val rotateRecipient: () -> Unit,
)
