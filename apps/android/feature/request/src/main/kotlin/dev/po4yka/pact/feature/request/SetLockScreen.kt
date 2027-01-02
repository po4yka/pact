// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.SinglePane

/**
 * The Requests destination of a device without a secure screen lock. The approval keys need a
 * secure lock screen, so Pact opens no trial session and shows no inbox. The texts are the texts of
 * the Vault destination for the same state: `vault_set_lock_title`, `support_set_lock`, and
 * `vault_open_security_settings` of `:feature:vault`. The module rules forbid a dependency on that
 * module, so the module has a copy of the three strings. The copies MUST stay identical to the
 * originals in English and Russian. As on the Vault destination, one action opens the security
 * settings. Pact checks the lock again at each return to the foreground.
 */
@Composable
fun SetLockRequests(modifier: Modifier = Modifier, directory: Boolean = false) {
    BlockedArea(
        R.string.requests_set_lock_title,
        R.string.requests_set_lock,
        directory,
        modifier,
    ) {
        val context = LocalContext.current
        Button(
            onClick = { openSecuritySettings(context) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(R.string.requests_open_security_settings))
        }
    }
}

/** The session is closed while the screen is recorded. A practice would look like the real area. */
@Composable
fun RecordedRequests(modifier: Modifier = Modifier, directory: Boolean = false) {
    BlockedArea(R.string.requests_recorded_title, R.string.requests_recorded, directory, modifier)
}

@Composable
private fun BlockedArea(
    title: Int,
    text: Int,
    directory: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    CenteredArea(directory, modifier) {
        Text(
            stringResource(title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        content()
    }
}

/** One of the two destinations without its list. The content is in the center and scrolls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CenteredArea(
    directory: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SinglePane {
        Scaffold(
            modifier = modifier,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(
                                if (directory) R.string.book_title else R.string.inbox_title,
                            ),
                        )
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                content = content,
            )
        }
    }
}

/**
 * Opens the system security settings, where the user sets a screen lock. If the device has no such
 * screen, opens the main settings. Returns false if neither screen opens. It is a copy of the
 * function of `:feature:vault`.
 */
internal fun openSecuritySettings(context: Context): Boolean =
    listOf(Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS).any { action ->
        try {
            context.startActivity(Intent(action))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
