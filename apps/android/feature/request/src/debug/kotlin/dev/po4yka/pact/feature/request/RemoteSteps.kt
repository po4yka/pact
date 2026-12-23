// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData

internal fun remoteTitle(stage: String): Int =
    when (stage) {
        "plan" -> R.string.remote_plan_step
        "offer" -> R.string.remote_invite_step
        "reply" -> R.string.remote_reply_step
        "first" -> R.string.remote_first_step
        "introduction" -> R.string.remote_intro_step
        "second",
        "confirm" -> R.string.remote_second_step
        "receipt" -> R.string.remote_receipt_step
        "saved" -> R.string.remote_saved_step
        "preview",
        "endorsed" -> R.string.remote_assist
        else -> R.string.remote_short
    }

internal enum class InviteName(val label: String, val send: Int) {
    Offer("Invite", R.string.remote_send_offer),
    Reply("Reply", R.string.remote_send_answer),
    Intro("Introduction", R.string.remote_send_intro),
    Receipt("Confirmation", R.string.remote_send_receipt),
    Saved("Confirmation", R.string.remote_resend),
    Witness("Witness", R.string.remote_witness),
    Endorsed("Endorsement", R.string.remote_send_witness);

    companion object {
        fun forStage(stage: String): InviteName? =
            when (stage) {
                "offer" -> Offer
                "reply",
                "first" -> Reply
                "introduction",
                "confirm",
                "second" -> Intro
                "receipt" -> Receipt
                "saved" -> Saved
                "endorsed" -> Endorsed
                else -> null
            }
    }
}

internal enum class Chat(val channel: String, val file: Int?, val guide: Int?) {
    Signal("Signal", R.string.remote_signal_file, R.string.remote_signal),
    Telegram("Telegram", R.string.remote_telegram_file, R.string.remote_telegram),
    Messages("iMessage", R.string.remote_imessage_file, R.string.remote_imessage),
    Other("Other", null, null),
    Witness("Witness", null, null);

    @Composable
    fun label(): String =
        when (this) {
            Telegram -> stringResource(R.string.remote_telegram_name)
            Other -> stringResource(R.string.remote_other)
            Witness -> stringResource(R.string.remote_witness)
            else -> channel
        }

    companion object {
        fun find(value: String): Chat? = entries.find { it.channel == value }
    }
}

@Composable
internal fun RemotePrimary(label: Int, enabled: Boolean = true, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth(), enabled = enabled) { Text(stringResource(label)) }
}

@Composable
internal fun RemoteGuides(
    initiallyExpanded: Boolean = false,
    chat: Chat? = null,
    files: Boolean = false,
) {
    var expanded by remember(chat) { mutableStateOf(initiallyExpanded) }
    val description =
        stringResource(if (expanded) R.string.remote_expanded else R.string.remote_collapsed)
    val label =
        when {
            expanded -> R.string.remote_hide
            files -> R.string.remote_file_help
            else -> R.string.remote_guides
        }
    TextButton({ expanded = !expanded }, Modifier.semantics { stateDescription = description }) {
        Text(stringResource(label))
    }
    if (expanded) {
        Text(stringResource(if (files) R.string.remote_fallback else R.string.remote_safety))
        if (!files) ChatInstructions(chat)
    }
}

@Composable
private fun ChatInstructions(chat: Chat?) {
    var guide by remember(chat) { mutableStateOf(chat ?: Chat.Signal) }
    if (chat == null) {
        Text(stringResource(R.string.remote_reference))
        Column(Modifier.selectableGroup()) {
            for (item in Chat.entries.filter { it.guide != null }) {
                ChatChoice(item, guide, { guide = it }, reference = true)
            }
        }
    }
    guide.guide?.let { Text(stringResource(it), Modifier.padding(vertical = 8.dp)) }
}

@Composable
private fun ChatChoice(
    chat: Chat,
    chosen: Chat?,
    select: (Chat) -> Unit,
    reference: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(chosen == chat, role = Role.RadioButton, onClick = { select(chat) })
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(chosen == chat, onClick = null)
        Text(if (reference) chat.channel else chat.label())
    }
}

@Composable
private fun ChatChoices(files: Boolean, selected: Chat?, excluded: Chat?, select: (Chat) -> Unit) {
    val options =
        Chat.entries.filter { it != excluded && it != if (files) Chat.Witness else Chat.Other }
    var apple by remember { mutableStateOf(selected == Chat.Messages) }
    Column(Modifier.selectableGroup()) {
        Text(
            stringResource(if (files) R.string.remote_files else R.string.remote_checks),
            style = MaterialTheme.typography.titleMedium,
        )
        for (item in options.filter { it != Chat.Messages }) ChatChoice(item, selected, select)
        if (Chat.Messages in options) {
            if (apple) ChatChoice(Chat.Messages, selected, select)
            else TransferButton(R.string.remote_apple) { apple = true }
        }
    }
}

@Composable
internal fun RemotePlan(initialFiles: Chat?, initialCheck: Chat?, choose: (Chat, Chat) -> Unit) {
    var files by remember { mutableStateOf(initialFiles) }
    var check by remember { mutableStateOf(initialCheck) }
    ChatChoices(true, files, null) {
        files = it
        if (check == it) check = null
    }
    ChatChoices(false, check, files) { check = it }
    check?.guide?.let { Text(stringResource(it)) }
    if (check == Chat.Witness) Text(stringResource(R.string.remote_help))
    RemotePrimary(R.string.remote_next, files != null && check != null && files != check) {
        choose(checkNotNull(files), checkNotNull(check))
    }
    Text(stringResource(R.string.remote_safety))
}

private const val CODE_LIMIT = 256
private const val GROUP_SIZE = 8

internal class RemoteInput(val text: String = "", val error: Int? = null) {
    companion object {
        fun read(value: String, own: String, first: Boolean): RemoteInput {
            val prefix = if (first) "pact-check1:" else "pact-check2:"
            if (value.length > CODE_LIMIT) return RemoteInput("", R.string.remote_length)
            val text = value
            val error =
                when {
                    text == own -> R.string.remote_own
                    text.length == own.length &&
                        text.startsWith(prefix) &&
                        text.removePrefix(prefix).split(' ').all { group ->
                            group.length == GROUP_SIZE &&
                                group.all { it in '0'..'9' || it in 'a'..'f' }
                        } -> null
                    first -> R.string.remote_bad1
                    else -> R.string.remote_bad2
                }
            return RemoteInput(text, error)
        }
    }
}

@Composable
internal fun RemoteCheck(
    first: Boolean,
    own: String,
    chat: Chat?,
    peer: String,
    compare: (ByteArray) -> Unit,
) {
    val context = LocalContext.current
    var input by remember(own) { mutableStateOf(RemoteInput()) }
    var verified by remember(input) { mutableStateOf(false) }
    fun replace(value: String) {
        input = RemoteInput.read(value, own, first)
    }
    chat?.let {
        Text(
            stringResource(R.string.remote_checks) + " · " + it.label(),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    RemotePrimary(if (first) R.string.remote_code1 else R.string.remote_code2) {
        shareText(context, own)
    }
    RemoteGuides(chat = chat)
    OutlinedTextField(
        value = input.text,
        onValueChange = ::replace,
        label = { Text(stringResource(R.string.remote_paste)) },
        modifier = Modifier.fillMaxWidth().sensitiveData(),
        isError = input.error != null,
        keyboardOptions =
            KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
    )
    TransferButton(R.string.remote_paste_button) { replace(readClipboardText(context).orEmpty()) }
    input.error?.let {
        Text(
            stringResource(it),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    }
    ConfirmChannel(verified) { verified = it }
    if (!first) {
        Text(stringResource(R.string.remote_peer), style = MaterialTheme.typography.titleMedium)
        Text(peer, Modifier.sensitiveData())
        Text(stringResource(R.string.remote_contact_check))
    }
    RemotePrimary(
        if (first) R.string.remote_check else R.string.remote_sign,
        input.error == null && input.text.isNotEmpty() && verified,
    ) {
        compare(input.text.toByteArray())
    }
}

@Composable
private fun ConfirmChannel(verified: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(verified, role = Role.Checkbox) { change(it) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(verified, onCheckedChange = null)
        Text(stringResource(R.string.remote_channel))
    }
}
