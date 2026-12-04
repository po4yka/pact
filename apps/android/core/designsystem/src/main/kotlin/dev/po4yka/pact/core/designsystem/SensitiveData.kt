// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics

/**
 * Marks the semantics node as sensitive data: Compose gives the node and its accessibility events
 * only to an accessibility tool (docs/ARCHITECTURE.md §14.9).
 *
 * Compose reads the mark from the node itself. A node does not get the mark from its parent, and a
 * node that merges its descendants does not give the mark to them. Thus each node that has the data
 * of a request, of a contact, or of the vault uses this modifier: each text node, and the node that
 * merges them.
 */
public fun Modifier.sensitiveData(): Modifier = semantics { isSensitiveData = true }
