// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.delay

private const val ROW_CHARACTERS = 16
private const val COPIED_MILLIS = 2_000L

/** The value of a copy of all characters. A copy of one row has the number of the row. */
private const val ALL = 0
internal val NUMBER_WIDTH = 56.dp
internal val COPY_WIDTH = 48.dp
internal val ROW_PADDING = 16.dp

/** The code in rows of 16 characters. */
internal fun fingerprintRows(fingerprint: String): List<String> =
    fingerprintCode(fingerprint).chunked(ROW_CHARACTERS)

/**
 * The full [fingerprint] of one device in numbered rows of large characters. The user can mark a
 * row, and copy a row, all characters, or a selected part. With [canCompare], the user can compare
 * the fingerprint with a pasted code. [content] identifies the device.
 *
 * The sheet has its own window, so it sets the protection of the window (ARCHITECTURE.md §14.9).
 * The sheet applies its own secure policy again after a change, thus the properties also set it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FingerprintSheet(
    title: String,
    fingerprint: String,
    canCompare: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = remember(fingerprint) { OpenFingerprint(fingerprint) }
    val body: @Composable () -> Unit = {
        if (open.showsComparison) FingerprintComparisonContent(open, content)
        else FingerprintSheetContent(title, open, canCompare, content)
    }
    if (PactTheme.windowFold != null) {
        WindowDialog(onDismiss) { fold ->
            SinglePane(fold = fold) {
                Surface(Modifier.fillMaxSize()) { body() }
            }
        }
        return
    }
    ModalBottomSheet(
        onDismiss,
        sheetState =
            rememberBottomSheetState(
                SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        ProtectDialogWindow()
        body()
    }
}

@Composable
private fun FingerprintSheetContent(
    title: String,
    open: OpenFingerprint,
    canCompare: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var copied by remember { mutableStateOf<Int?>(null) }
    var copies by remember { mutableIntStateOf(0) }
    LaunchedEffect(copies) {
        delay(COPIED_MILLIS)
        copied = null
    }
    val copy: (Int, String) -> Unit = { row, code ->
        clipboard.setPrimaryClip(fingerprintClip(title, code))
        copied = row
        copies += 1
    }
    Column {
        FingerprintSheetColumn(title, content, Modifier.weight(1f, fill = false), open.scroll) {
            FingerprintRows(title, open, copied, copy)
            Text(
                stringResource(R.string.fingerprint_rows_note),
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                { copy(ALL, open.fingerprint) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                CopyIcon(copied == ALL, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.fingerprint_copy_all))
            }
            if (canCompare) ComparePaste(open, stringResource(R.string.fingerprint_compare))
        }
        CopyStatus(copied)
    }
}

/** The scrolled part of the sheet: the [title], the [owner] of the code, and the [rows]. */
@Composable
internal fun FingerprintSheetColumn(
    title: String,
    owner: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    rows: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.verticalScroll(scroll).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            owner()
        }
        rows()
    }
}

/** It is outside the scrolled part, so that TalkBack always reads its change. */
@Composable
private fun CopyStatus(copied: Int?) {
    Text(
        when (val row = copied) {
            null -> ""
            ALL -> stringResource(R.string.fingerprint_copied)
            else -> stringResource(R.string.fingerprint_row_copied, row.toString())
        },
        Modifier.padding(horizontal = 32.dp, vertical = 16.dp).semantics {
            liveRegion = LiveRegionMode.Polite
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** The mark is only a memory aid, so it ends with the sheet. */
@Composable
private fun FingerprintRows(
    title: String,
    open: OpenFingerprint,
    copied: Int?,
    copy: (Int, String) -> Unit,
) {
    val rows = remember(open) { fingerprintRows(open.fingerprint) }
    FingerprintCard(rows.first()) { inline, groups ->
        rows.forEachIndexed { index, code ->
            val number = index + 1
            val isMarked = open.marked == number
            FingerprintRow(
                RowState(number, isMarked, copied == number),
                inline,
                onMark = { open.marked = if (it) number else null },
                onCopy = { copy(number, code) },
            ) {
                RowCode(title, code, groups, dimmed = open.marked != null && !isMarked)
            }
        }
    }
}

/**
 * One card with rows of a code. [rows] gets true when a full row fits between the number and the
 * action, and the number of groups that fit on a line below them. All rows are as wide as [sample].
 */
@Composable
internal fun FingerprintCard(
    sample: String,
    rows: @Composable ColumnScope.(inline: Boolean, groups: Int) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val style = fingerprintStyle(large = true)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        BoxWithConstraints {
            val density = LocalDensity.current
            val fits = { groups: Int, room: Int ->
                val lines = fingerprintLines(sample, groups)
                measurer.measure(lines, style).size.width <= room
            }
            val width = constraints.maxWidth
            val beside = with(density) { width - (NUMBER_WIDTH + COPY_WIDTH).roundToPx() }
            val below = with(density) { width - (ROW_PADDING * 2).roundToPx() }
            val inline = fits(LARGE_GROUPS, beside)
            val groups = listOf(LARGE_GROUPS, 2).firstOrNull { fits(it, below) } ?: 1
            Column { rows(inline, groups) }
        }
    }
}

private class RowState(val number: Int, val marked: Boolean, val copied: Boolean)

/** One line, or the code below the number and the button when it does not fit. */
@Composable
private fun FingerprintRow(
    row: RowState,
    inline: Boolean,
    onMark: (Boolean) -> Unit,
    onCopy: () -> Unit,
    content: @Composable () -> Unit,
) {
    val background =
        if (row.marked) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent
    Column(Modifier.fillMaxWidth().background(background)) {
        Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            RowNumber(row.number, row.marked, onMark)
            Box(Modifier.weight(1f)) { if (inline) content() }
            val action = stringResource(R.string.fingerprint_copy_row, row.number.toString())
            IconButton(onCopy, Modifier.semantics { contentDescription = action }) {
                CopyIcon(row.copied, Modifier.size(20.dp))
            }
        }
        if (!inline)
            Box(Modifier.padding(start = ROW_PADDING, end = ROW_PADDING, bottom = 12.dp)) {
                content()
            }
    }
}

@Composable
private fun RowNumber(number: Int, marked: Boolean, onMark: (Boolean) -> Unit) {
    val action = stringResource(R.string.fingerprint_mark_row, number.toString())
    Box(
        Modifier.toggleable(marked, role = Role.Checkbox, onValueChange = onMark)
            .semantics { contentDescription = action }
            .heightIn(min = 56.dp)
            .width(NUMBER_WIDTH),
        contentAlignment = Alignment.Center,
    ) {
        RowBadge(number, marked)
    }
}

/** The number of a row without semantics. A filled badge shows the mark without color. */
@Composable
internal fun RowBadge(number: Int, marked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val badge = with(LocalDensity.current) { 28.sp.toDp() }
    Box(
        Modifier.size(badge)
            .background(if (marked) colors.onSurface else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            number.toString(),
            Modifier.clearAndSetSemantics {},
            color = if (marked) colors.surface else colors.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * The selectable code of one row. The menu of a selection has only the copy action and "Select
 * all": the actions of other applications would get the code without the sensitive mark.
 */
@Composable
private fun RowCode(title: String, code: String, groups: Int, dimmed: Boolean) {
    val system = LocalClipboard.current
    val clipboard = remember(system, title) { FingerprintClipboard(system, title) }
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalClipboard provides clipboard) {
        SelectionContainer(
            Modifier.filterTextContextMenuComponents {
                it.key == TextContextMenuKeys.CopyKey || it.key == TextContextMenuKeys.SelectAllKey
            },
        ) {
            Text(
                fingerprintLines(code, groups),
                Modifier.clearAndSetSemantics {
                    text = spokenFingerprint(code)
                    isSensitiveData = true
                },
                color = if (dimmed) colors.onSurfaceVariant else colors.onSurface,
                style = fingerprintStyle(large = true),
            )
        }
    }
}

/** The copy of a selection has no spaces, and its clip is sensitive as the other copies. */
internal class FingerprintClipboard(private val system: Clipboard, private val title: String) :
    Clipboard by system {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val text = clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text ?: return
        val clip: ClipData = fingerprintClip(title, text.toString())
        system.setClipEntry(ClipEntry(clip))
    }
}

/** The check mark confirms a copy at the position of the action. */
@Composable
private fun CopyIcon(done: Boolean, modifier: Modifier = Modifier) {
    Icon(
        painterResource(if (done) R.drawable.symbol_check else R.drawable.symbol_content_copy),
        contentDescription = null,
        modifier,
    )
}
