// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.VaultFileAccess
import dev.po4yka.pact.core.ffi.requestSession
import dev.po4yka.pact.core.ffi.rustVaultSession
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.KeystoreSecureStorage
import dev.po4yka.pact.core.platform.PromptHost
import dev.po4yka.pact.core.platform.VaultDirectory
import dev.po4yka.pact.core.platform.readVaultBootTime
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.PromptApprovalSigner
import dev.po4yka.pact.feature.request.RequestsHost
import dev.po4yka.pact.feature.vault.VaultScreen
import dev.po4yka.pact.feature.vault.VaultViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher

/** The action of the "Lock vault" shortcut in `res/xml/shortcuts.xml`. */
internal const val ACTION_LOCK_VAULT = "dev.po4yka.pact.action.LOCK_VAULT"

/** The single activity of the application (docs/PLATFORM-STACK.md §3.7). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject @FfiDispatcher lateinit var dispatcher: CoroutineDispatcher
    private val vault by lazy { ViewModelProvider(this)[VaultViewModel::class.java] }
    @Volatile private var foreground = false
    private var vaultRequests by mutableIntStateOf(0)

    /** The action of the shortcut calls this function on the main thread. */
    internal var lockVault: () -> Unit = { vault.lock() }

    /** The activity is the host of the system prompt only while it is resumed. */
    internal val promptHost = PromptHost { takeIf { foreground } }

    /**
     * The signer of the request session. The session makes it at its first use, never in a release
     * build.
     */
    @Volatile private var requestSigner: PromptApprovalSigner? = null

    /**
     * The request flow of the trial path. It is null in a release build. Nothing of it is saved.
     */
    private val requestModel: InboxModel? by lazy {
        requestSession(
                {
                    PromptApprovalSigner(ApprovalKeyStore(), promptHost).also {
                        requestSigner = it
                    }
                },
                dispatcher,
            )
            ?.let { InboxModel(it, lifecycleScope) }
    }
    private val screenOff =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) lockForBackground()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.applyScreenProtection()
        val requests: (@Composable (onTask: (Boolean) -> Unit) -> Unit)? =
            requestModel?.let { model ->
                { onTask -> RequestsHost(model, onTask = onTask) }
            }
        setContent {
            PactTheme {
                PactNavDisplay(
                    onLeaveVault = vault::lock,
                    vaultRequests = vaultRequests,
                    requests = requests,
                ) {
                    VaultScreen(vault)
                }
            }
        }
        if (savedInstanceState == null) handleShortcut(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShortcut(intent)
    }

    /**
     * The "Lock vault" shortcut locks the vault and shows the Vault destination. The code reads
     * only the action: an extra or a data URI cannot change the result, and no shortcut approves or
     * declines a request (docs/ARCHITECTURE.md §16.3). A launcher starts a static shortcut in a new
     * task. The old activity then stops, and `onStop` locks the vault before this code runs. This
     * code is the guard for a delivery to a running activity, for example with `SINGLE_TOP`. After
     * a configuration change, for example a fold, a rotation, or a new window size, the activity
     * keeps the intent of its launch. Thus `onCreate` handles the shortcut only at the first
     * creation, and an open vault stays open.
     */
    private fun handleShortcut(intent: Intent?) {
        if (intent?.action != ACTION_LOCK_VAULT) return
        lockVault()
        vaultRequests++
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            lockForBackground()
            return
        }
        foreground = true
        vault.enterForeground {
            val context = applicationContext
            val files = VaultDirectory(context)
            val storage =
                KeystoreSecureStorage(
                    context,
                    promptHost,
                    getString(R.string.vault_prompt_title),
                    getString(R.string.vault_prompt_subtitle),
                )
            rustVaultSession(
                dispatcher,
                VaultFileAccess({ files.prepare().absolutePath }, files::protectFiles),
                storage,
                { readVaultBootTime(context) },
                storage::retire,
            )
        }
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    override fun onStop() {
        lockForBackground()
        unregisterReceiver(screenOff)
        super.onStop()
    }

    internal fun lockForBackground() {
        foreground = false
        requestSigner?.retire()
        requestModel?.lock()
        vault.leaveForeground()
    }
}
