// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PairingChoice
import dev.po4yka.pact.core.ffi.SavedContact

private val MIN_TOUCH_TARGET = 48.dp

/**
 * The answer to "Who are you pairing with?". The user gives it at each pairing, because the core
 * cannot find it out: a peer can copy the identity value of another person. With no saved contact,
 * there is only one possible answer.
 */
class PairingPerson(internal val contacts: List<SavedContact> = emptyList()) {
    /** The three answers. */
    internal enum class Kind(val title: Int) {
        /** The person is not in the contact list. */
        Unknown(R.string.pairing_who_new),

        /** The person has a new phone. */
        NewPhone(R.string.pairing_who_replace),

        /** The person has the same phone. */
        SamePhone(R.string.pairing_who_change),
    }

    internal var kind by mutableStateOf(Kind.Unknown.takeIf { contacts.isEmpty() })
        private set

    internal var contact by mutableStateOf<SavedContact?>(null)
        private set

    internal fun select(next: Kind) {
        kind = next
        contact = contacts.singleOrNull().takeIf { next != Kind.Unknown }
    }

    internal fun select(next: SavedContact) {
        contact = next
    }

    /** The answer for the core, or null while it is not complete. */
    internal val choice: PairingChoice?
        get() =
            when (kind) {
                null -> null
                Kind.Unknown -> PairingChoice.NewContact
                Kind.NewPhone -> contact?.let(PairingChoice::ReplaceContact)
                Kind.SamePhone -> contact?.let(PairingChoice::ChangeRelationship)
            }
}

/** The question, its answers, and the contacts of an answer that names one. */
@Composable
internal fun PairingPersonField(person: PairingPerson) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.pairing_who),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Column(Modifier.selectableGroup()) {
            PairingPerson.Kind.entries.forEach { kind ->
                Option(stringResource(kind.title), person.kind == kind) { person.select(kind) }
            }
        }
        val kind = person.kind
        if (kind != null && kind != PairingPerson.Kind.Unknown) {
            HorizontalDivider()
            Column(Modifier.selectableGroup()) {
                person.contacts.forEach { contact ->
                    Option(
                        contact.shownName,
                        person.contact == contact,
                        Modifier.sensitiveData(),
                    ) {
                        person.select(contact)
                    }
                }
            }
            person.contact?.let {
                PairingEffect(it.shownName, blocks = kind == PairingPerson.Kind.NewPhone)
            }
        }
    }
}

@Composable
internal fun Option(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = MIN_TOUCH_TARGET)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected, onClick = null)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

/** What the pairing does to the earlier relationship of a contact. The text names the contact. */
@Composable
internal fun PairingEffect(name: String, blocks: Boolean) {
    val text = if (blocks) R.string.pairing_replace_note else R.string.pairing_change_note
    Text(
        stringResource(text, isolated(name)),
        Modifier.sensitiveData(),
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** The local annotation, or the signed device name. */
private val SavedContact.shownName: String
    get() = localAlias ?: name
