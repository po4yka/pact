// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import dagger.hilt.android.HiltAndroidApp
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.requestSession
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.PromptHost
import dev.po4yka.pact.core.platform.RequestJournal
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.PromptApprovalSigner
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/**
 * The application class. It is the root of the Hilt dependency graph. It also holds the trial
 * session of the process, so that a new activity finds it (ADR-038).
 */
@HiltAndroidApp
class PactApplication : Application() {
    @Inject @FfiDispatcher lateinit var dispatcher: CoroutineDispatcher
    private val host = AtomicReference<WeakReference<MainActivity>?>(null)

    private val resumed = mutableSetOf<MainActivity>()
    private var lastOwner: WeakReference<MainActivity>? = null

    /** The trial session can show a prompt only if exactly one activity is resumed. */
    internal val promptHost = PromptHost { host.get()?.get()?.promptHost?.foregroundActivity() }

    /** The trial session of the process. A test can replace it before it makes an activity. */
    internal var trial: TrialSessionHolder =
        TrialSessionHolder(
            limit = trialBackgroundLimit(),
            clock = SystemClock::elapsedRealtime,
            schedule = ::postOnMainThread,
            open = { if (TRIAL_AVAILABLE) openTrialSession() else null },
            watchScreenOff = ::watchScreenOff,
            deviceSecure = { getSystemService(KeyguardManager::class.java).isDeviceSecure },
        )

    /** The start of the capture detection. A test can replace it. */
    internal var captureWatcher: (Activity, () -> Unit, (Boolean) -> Unit) -> () -> Unit =
        { activity, onCapture, onRecording ->
            activity.watchScreenCapture(onCapture, onRecording)
        }

    /**
     * Starts a watch of the screen-off event for the process, also in the background. [onOff] runs
     * on the main thread. The call returns the function that stops the watch.
     */
    internal fun watchScreenOff(onOff: () -> Unit): () -> Unit {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_SCREEN_OFF) onOff()
                }
            }
        registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        return { unregisterReceiver(receiver) }
    }

    internal fun attach(activity: MainActivity) {
        resumed.add(activity)
        val owner = resumed.singleOrNull()
        host.set(owner?.let { WeakReference(it) })
        if (lastOwner != null && lastOwner?.get() !== owner) trial.cancelPrompt()
        lastOwner = owner?.let { WeakReference(it) }
    }

    internal fun detach(activity: MainActivity) {
        if (resumed.remove(activity)) {
            val owner = resumed.singleOrNull()
            host.set(owner?.let { WeakReference(it) })
            if (owner != null) lastOwner = WeakReference(owner)
        }
    }

    private fun openTrialSession(): TrialSession? {
        val signer = AtomicReference<PromptApprovalSigner?>(null)
        val journal =
            RequestJournal(
                this,
                promptHost,
                getString(R.string.contacts_prompt_title),
                getString(R.string.vault_prompt_subtitle),
            )
        val session =
            requestSession(
                { PromptApprovalSigner(ApprovalKeyStore(), promptHost).also(signer::set) },
                dispatcher,
                { deviceNames() },
                journal,
            ) ?: return null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val model =
            InboxModel(
                session,
                scope,
                onNewRequest = { trialNotification(this) },
                authorizeDirectory = {
                    val open = journal.beginUnlock()
                    withContext(dispatcher) { open() }
                },
            )
        return TrialSession(model) {
            model.cancelUnlock()
            signer.get()?.retire()
        }
    }
}

/**
 * The proposal for the name of this device: the device name of the system settings, which needs no
 * permission. The model name is no proposal, because contacts cannot tell two such phones apart.
 */
internal fun Context.deviceNames(): List<String> =
    listOfNotNull(
        Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)?.takeIf {
            it != Build.MODEL
        },
    )

private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

private fun postOnMainThread(delayMillis: Long, task: () -> Unit): () -> Unit {
    val runnable = Runnable(task)
    mainHandler.postDelayed(runnable, delayMillis)
    return { mainHandler.removeCallbacks(runnable) }
}
