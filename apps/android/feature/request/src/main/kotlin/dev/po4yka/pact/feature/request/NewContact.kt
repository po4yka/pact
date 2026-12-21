// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.delay

/**
 * The contact that the last pairing added. The [ContactBook] of that moment holds it, so the next
 * operation of the directory ends the mark. A tab switch keeps it. The highlight is a neutral gray
 * and shows for a short time. The text stays, so the color is not the only sign.
 */
@Stable
internal class NewContact(private val deviceId: String) {
    /** True for a short time after the list shows the contact for the first time. */
    var highlighted by mutableStateOf(false)
        private set

    private var shown = false

    /** Scrolls [list] to the contact and highlights it. A second call does nothing. */
    suspend fun arrive(list: LazyListState) {
        if (shown) return
        shown = true
        highlighted = true
        try {
            withFrameNanos {}
            list.reveal(KEY)
            delay(HIGHLIGHT_MILLIS)
        } finally {
            highlighted = false
        }
    }

    fun marks(device: SavedContact): Boolean = device.deviceId == deviceId

    fun isIn(devices: List<SavedContact>): Boolean = devices.any(::marks)

    companion object {
        /** The key of the list item of the contact. */
        const val KEY = "new-contact"
        const val HIGHLIGHT_MILLIS = 2_000L

        /** The pairing gives no id, so the contact is the only one that [known] does not have. */
        fun of(devices: List<SavedContact>, known: Set<String>?): NewContact? =
            known
                ?.let { ids -> devices.filter { it.deviceId !in ids } }
                ?.singleOrNull()
                ?.let { NewContact(it.deviceId) }
    }
}

/** A lazy list has no index for a key that is not on the screen, so the list moves page by page. */
internal suspend fun LazyListState.reveal(key: Any) {
    scrollToItem(0)
    while (true) {
        val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
        if (item != null) {
            if (item.offset + item.size > end) scrollToItem(item.index)
            return
        }
        if (scrollBy(end.toFloat()) == 0f) return
    }
}

@Composable
internal fun NewContactArrival(book: ContactBook?, list: LazyListState) {
    val added = book?.added ?: return
    LaunchedEffect(added) { added.arrive(list) }
}

/** The highlight ends with a fade, or at once when the user turned the animations off. */
@Composable
internal fun newContactCardColors(added: NewContact?): CardColors {
    val scheme = MaterialTheme.colorScheme
    val container by
        animateColorAsState(
            if (added?.highlighted == true) scheme.secondaryContainer else scheme.surface,
            if (PactTheme.motionEnabled && added?.highlighted == false)
                MaterialTheme.motionScheme.defaultEffectsSpec()
            else snap(),
            label = "new contact",
        )
    return CardDefaults.outlinedCardColors(containerColor = container)
}

/** TalkBack reads the text one time, while the highlight shows. */
@Composable
internal fun NewContactLabel(added: NewContact) {
    val region =
        if (added.highlighted) Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        else Modifier
    Text(
        stringResource(R.string.contact_new),
        region.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge,
    )
}
