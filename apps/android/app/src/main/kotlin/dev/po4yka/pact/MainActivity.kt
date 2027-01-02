// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.AndroidEntryPoint
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PactWindow
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.VaultFileAccess
import dev.po4yka.pact.core.ffi.rustVaultSession
import dev.po4yka.pact.core.platform.KeystoreSecureStorage
import dev.po4yka.pact.core.platform.PromptHost
import dev.po4yka.pact.core.platform.VaultDirectory
import dev.po4yka.pact.core.platform.readVaultBootTime
import dev.po4yka.pact.feature.request.IncomingTransfer
import dev.po4yka.pact.feature.request.RecordedRequests
import dev.po4yka.pact.feature.request.RequestsHost
import dev.po4yka.pact.feature.request.SetLockRequests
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
    private var previewEpoch by mutableIntStateOf(0)
    private var recording by mutableStateOf(false)
    private var importNotice by mutableStateOf<Int?>(null)
    private var incoming by mutableStateOf<IncomingTransfer?>(null)
    private var transferRequests by mutableIntStateOf(0)
    private var contactRequests by mutableIntStateOf(0)
    private var vaultRequests by mutableIntStateOf(0)
    private var contacts: RequestArea? by mutableStateOf(null)
    private var requests: RequestArea? by mutableStateOf(null)
    private var requestsKey: Triple<Boolean, TrialSession?, Boolean>? = null

    /** The action of the shortcut calls this function on the main thread. */
    internal var lockVault: () -> Unit = { vault.lock() }

    /** The activity is the host of the system prompt only while it is resumed. */
    internal val promptHost = PromptHost { takeIf { foreground } }

    private val pactApplication: PactApplication
        get() = application as PactApplication

    private val trial: TrialSessionHolder
        get() = pactApplication.trial

    private var stopWatchingCapture: (() -> Unit)? = null

    private val screenOff =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) lockAll()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        addOnConfigurationChangedListener { enableEdgeToEdge() }
        super.onCreate(savedInstanceState)
        window.applyScreenProtection()
        refreshRequests()
        setContent {
            PactTheme {
                val info = currentWindowAdaptiveInfoV2()
                PactWindow(info.windowFold()) {
                    importNotice?.let { message ->
                        PaneAlertDialog(
                            onDismissRequest = { importNotice = null },
                            title = { Text(stringResource(R.string.import_retry)) },
                            text = {
                                Text(
                                    stringResource(message),
                                    Modifier.verticalScroll(rememberScrollState()),
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { importNotice = null }) {
                                    Text(stringResource(R.string.import_close))
                                }
                            },
                        )
                    }
                }
                val feedback by vault.hapticsEnabled.collectAsState()
                PactNavDisplay(
                    adaptiveInfo = info,
                    awaitVaultEntry = true,
                    haptics = feedback,
                    setHaptics = vault::setHapticsEnabled,
                    openSystem = { openAppSettings() },
                    onLeaveVault = vault::lock,
                    vaultRequests = vaultRequests,
                    transferRequests = transferRequests,
                    contactRequests = contactRequests,
                    contacts = contacts,
                    requests = requests,
                ) { welcome ->
                    VaultScreen(vault, onManualLock = { trial.end() }, welcomeActions = welcome)
                }
            }
        }
        if (savedInstanceState == null) handleShortcut(intent)
    }

    /**
     * Sets the content of the Requests destination. Without a secure screen lock, the holder opens
     * no session and ends the open one, and the destination asks for a lock. Else it shows the
     * inbox of the session. The activity checks at the creation and at each start, so a lock that
     * the user sets in the settings shows the inbox at the return. A release build offers local
     * preview only.
     */
    private fun refreshRequests() {
        val (secure, session) = trial.secureSession()
        if (incoming != null && (recording || session == null)) {
            incoming = null
            importNotice = if (secure) R.string.import_unavailable else R.string.import_lock
        }
        val key = Triple(secure, session, recording)
        if (key == requestsKey) return
        requestsKey = key
        val local: RequestArea = { onTask ->
            LocalRequests(dispatcher, previewEpoch, recording, onTask)
        }
        fun area(directory: Boolean): RequestArea? =
            requestArea(secure, session, recording, local, directory) { active, onTask ->
                val haptics by vault.hapticsEnabled.collectAsState()
                val shared = incoming
                RequestsHost(
                    active.model,
                    onTask = onTask,
                    onEndSession = { trial.end() },
                    qrMatrix = trialQrMatrix,
                    scanner = trialScanner,
                    onOpenCameraSettings = { openAppSettings() },
                    haptics = haptics,
                    directory = directory,
                    openRequests = if (directory) ({ transferRequests++ }) else null,
                    openContacts = if (directory) null else ({ contactRequests++ }),
                    transfers =
                        trialTransfers(
                            active.model,
                            shared,
                            { if (incoming === shared) incoming = null },
                            haptics,
                            vault::setHapticsEnabled,
                        ),
                )
            }

        requests = area(directory = false)
        val hasContactsArea = !secure || recording || session?.model?.hasDirectory == true
        contacts = if (TRIAL_AVAILABLE && hasContactsArea) area(directory = true) else null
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
        if (TRIAL_AVAILABLE && intent?.action == "dev.po4yka.pact.action.PREPARE_REQUEST") {
            transferRequests++
            return
        }
        if (intent?.action != ACTION_LOCK_VAULT) {
            trialInput(intent)?.let {
                importNotice = null
                incoming = it
                refreshRequests()
                if (!recording) transferRequests++
            }
            return
        }
        incoming = null
        importNotice = null
        lockVault()
        trial.end()
        vaultRequests++
    }

    override fun onStart() {
        super.onStart()
        trial.activityStarted()
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        stopWatchingCapture =
            pactApplication.captureWatcher(
                this,
                {
                    previewEpoch++
                    trial.end()
                },
                {
                    recording = it
                    if (it) previewEpoch++
                    if (trial.setRecording(it)) refreshRequests()
                },
            )
        refreshRequests()
    }

    override fun onResume() {
        super.onResume()
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            lockAll()
            return
        }
        foreground = true
        pactApplication.attach(this)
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
        pactApplication.detach(this)
        super.onPause()
    }

    override fun onStop() {
        stopWatchingCapture?.invoke()
        stopWatchingCapture = null
        lockForBackground()
        trial.activityStopped()
        unregisterReceiver(screenOff)
        super.onStop()
    }

    override fun onDestroy() {
        pactApplication.detach(this)
        super.onDestroy()
    }

    /**
     * Locks the vault. The trial session is not changed: it can survive a short background stay.
     */
    internal fun lockForBackground() {
        foreground = false
        previewEpoch++
        vault.leaveForeground()
    }

    /** Locks the vault and ends the trial session. */
    internal fun lockAll() {
        incoming = null
        lockForBackground()
        trial.end()
    }
}

private typealias RequestArea = @Composable (onTask: (Boolean) -> Unit) -> Unit

internal fun requestArea(
    secure: Boolean,
    session: TrialSession?,
    recording: Boolean,
    local: RequestArea,
    directory: Boolean,
    unlocked: @Composable (TrialSession, (Boolean) -> Unit) -> Unit,
): RequestArea? =
    when {
        !TRIAL_AVAILABLE -> local
        !secure -> { _ ->
            SetLockRequests(directory = directory)
        }
        recording -> { _ ->
            RecordedRequests(directory = directory)
        }
        session == null -> null
        else -> { onTask ->
            unlocked(session, onTask)
        }
    }

/** Opens the system settings of this app, where the user can allow the camera. */
internal fun Activity.openAppSettings() {
    startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        ),
    )
}
