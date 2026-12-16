// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dagger.hilt.android.HiltAndroidApp
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.requestSession
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.PromptHost
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.PromptApprovalSigner
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The application class. It is the root of the Hilt dependency graph. It also holds the trial
 * session of the process, so that a new activity finds it (ADR-038).
 */
@HiltAndroidApp
class PactApplication : Application() {
    @Inject @FfiDispatcher lateinit var dispatcher: CoroutineDispatcher
    private val host = AtomicReference<WeakReference<MainActivity>?>(null)

    /** The prompt host of the process: the resumed activity, or null. */
    private val promptHost = PromptHost { host.get()?.get()?.promptHost?.foregroundActivity() }

    /** The trial session of the process. A test can replace it before it makes an activity. */
    internal var trial: TrialSessionHolder =
        TrialSessionHolder(
            limit = trialBackgroundLimit(),
            clock = SystemClock::elapsedRealtime,
            schedule = ::postOnMainThread,
            open = ::openTrialSession,
        )

    /** The start of the capture detection. A test can replace it. */
    internal var captureWatcher: (Activity, () -> Unit) -> () -> Unit = { activity, onCapture ->
        activity.watchScreenCapture(onCapture)
    }

    internal fun attach(activity: MainActivity) {
        host.set(WeakReference(activity))
    }

    internal fun detach(activity: MainActivity) {
        val current = host.get()
        if (current?.get() === activity) host.compareAndSet(current, null)
    }

    private fun openTrialSession(): TrialSession? {
        val signer = AtomicReference<PromptApprovalSigner?>(null)
        val session =
            requestSession(
                { PromptApprovalSigner(ApprovalKeyStore(), promptHost).also(signer::set) },
                dispatcher,
            ) ?: return null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        return TrialSession(InboxModel(session, scope)) { signer.get()?.retire() }
    }
}

private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

private fun postOnMainThread(delayMillis: Long, task: () -> Unit): () -> Unit {
    val runnable = Runnable(task)
    mainHandler.postDelayed(runnable, delayMillis)
    return { mainHandler.removeCallbacks(runnable) }
}
