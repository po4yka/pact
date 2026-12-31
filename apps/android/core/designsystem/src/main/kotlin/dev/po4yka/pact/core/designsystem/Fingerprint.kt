// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.VerbatimTtsAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withAnnotation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val GROUP = 4

/** The most groups on a line in a list, and on a screen of one contact. */
private const val LIST_GROUPS = 8
internal const val LARGE_GROUPS = 4

/** The characters of a fingerprint without the spaces of its text form. */
internal fun fingerprintCode(fingerprint: String): String =
    fingerprint.filterNot(Char::isWhitespace)

/** Groups of four characters, with [groups] groups on each line. */
internal fun fingerprintLines(fingerprint: String, groups: Int): String =
    fingerprintCode(fingerprint).chunked(GROUP).chunked(groups).joinToString("\n") {
        it.joinToString(" ")
    }

/** Marks a clip that Pact made. It stays with the clip after a restart of Pact. */
private const val FINGERPRINT_CLIP = "dev.po4yka.pact.fingerprint"

/** This does not read the text of the clip, so the system shows no message. */
internal fun ClipDescription?.isFingerprintClip(): Boolean =
    this?.extras?.getBoolean(FINGERPRINT_CLIP) == true

/**
 * The clip of a fingerprint. The system hides its content in the preview (ARCHITECTURE.md §16.3).
 */
internal fun fingerprintClip(label: String, fingerprint: String): ClipData =
    ClipData.newPlainText(label, fingerprintCode(fingerprint)).apply {
        description.extras =
            PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                putBoolean(FINGERPRINT_CLIP, true)
            }
    }

@Composable
@ReadOnlyComposable
internal fun fingerprintStyle(large: Boolean): TextStyle {
    val typography = MaterialTheme.typography
    return (if (large) typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 28.sp)
        else typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp))
        .copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            textDirection = TextDirection.Ltr,
        )
}

/** TalkBack reads the code by character. */
internal fun spokenFingerprint(fingerprint: String): AnnotatedString = buildAnnotatedString {
    val code = fingerprintCode(fingerprint)
    withAnnotation(VerbatimTtsAnnotation(code)) { append(code) }
}

/**
 * A full fingerprint in groups of four characters: eight groups on a line in a list, or four larger
 * groups on a line on a screen of one contact. A narrow row or a large font scale gets fewer groups
 * on a line, so that a group never breaks. TalkBack reads the code by character.
 */
@Composable
public fun FingerprintText(
    fingerprint: String,
    modifier: Modifier = Modifier,
    large: Boolean = true,
) {
    val style = fingerprintStyle(large)
    val spoken = spokenFingerprint(fingerprint)
    Layout(
        content = {
            for (groups in
                if (large) listOf(LARGE_GROUPS, 2) else listOf(LIST_GROUPS, LARGE_GROUPS, 2)) {
                Text(fingerprintLines(fingerprint, groups), style = style)
            }
        },
        modifier =
            modifier.clearAndSetSemantics {
                text = spoken
                isSensitiveData = true
            },
    ) { options, constraints ->
        val option =
            options.firstOrNull {
                it.maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth
            } ?: options.last()
        val placeable = option.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/**
 * A fingerprint below its [title]. The block has the copy action only with [copyOwner], the text
 * that identifies the device for TalkBack: two devices can have the same name. The system shows the
 * confirmation of a copy. With [content], which identifies the device, a second action opens the
 * fingerprint in large rows. With [canCompare], the user can compare it there with a pasted code.
 */
@Composable
public fun FingerprintBlock(
    title: String,
    fingerprint: String,
    modifier: Modifier = Modifier,
    large: Boolean = true,
    copyOwner: String? = null,
    canCompare: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    if (copyOwner == null) {
        Column(modifier.semantics(mergeDescendants = true) { isSensitiveData = true }) {
            Text(title, Modifier.sensitiveData(), style = MaterialTheme.typography.labelLarge)
            FingerprintText(fingerprint, large = large)
        }
        return
    }
    Column(modifier) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (content != null) {
                    ShowLargeFingerprint(title, fingerprint, copyOwner, canCompare, content)
                }
                CopyFingerprint(title, fingerprint, copyOwner)
            }
        }
        FingerprintText(fingerprint, large = large)
    }
}

@Composable
private fun ShowLargeFingerprint(
    title: String,
    fingerprint: String,
    owner: String,
    canCompare: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val action = stringResource(R.string.fingerprint_show_large)
    IconButton(
        { open = true },
        Modifier.semantics {
            contentDescription = "$action · $owner"
            isSensitiveData = true
        },
    ) {
        Icon(
            painterResource(R.drawable.symbol_open_in_full),
            contentDescription = null,
            Modifier.size(20.dp),
        )
    }
    if (open) FingerprintSheet(title, fingerprint, canCompare, { open = false }, content)
}

@Composable
private fun CopyFingerprint(title: String, fingerprint: String, owner: String) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val action = stringResource(R.string.fingerprint_copy)
    TextButton(
        { clipboard.setPrimaryClip(fingerprintClip(title, fingerprint)) },
        Modifier.semantics {
            contentDescription = "$action · $owner"
            isSensitiveData = true
        },
    ) {
        Icon(
            painterResource(R.drawable.symbol_content_copy),
            contentDescription = null,
            Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.copy), Modifier.clearAndSetSemantics {})
    }
}
