// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.os.Bundle
import android.security.ConfirmationPrompt
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.po4yka.pact.core.designsystem.PactTheme
import java.util.concurrent.Executors
import uniffi.approval_exchange.ExchangeException

public class ExchangeActivity : ComponentActivity() {
    @Volatile
    internal var resumed = false
        private set

    private var screen by mutableStateOf(ScreenState())
    private var session: ExchangeSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setHideOverlayWindows(true)
        window.decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        val signing = packageManager.supportsHardwareSigning()
        val confirmation =
            try {
                ConfirmationPrompt.isSupported(this)
            } catch (_: RuntimeException) {
                false
            }
        setContent {
            PactTheme {
                val current = screen
                ExchangeScreen(
                    current,
                    signing,
                    confirmation,
                    { action, proof -> if (current === screen) perform(action, proof) },
                    ::lockSession,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
    }

    override fun onPause() {
        resumed = false
        lockSession()
        super.onPause()
    }

    private fun lockSession() {
        stop(if (session?.admission == true) R.string.admission_locked else R.string.closed)
    }

    private fun stop(message: Int) {
        val old = session ?: return
        session = null
        old.retire()
        screen = ScreenState(message = message)
        worker.execute {
            try {
                old.clear()
            } catch (_: Exception) {
                mainExecutor.execute {
                    if (session == null) screen = ScreenState(message = R.string.storage_failure)
                }
            }
        }
    }

    private fun perform(action: Operation, proof: Boolean) {
        if (!resumed || screen.busy) return
        if (action.opensSession(screen)) {
            if (session != null) return
            val admission = action is AdmissionCommand
            val directory =
                noBackupFilesDir
                    .toPath()
                    .resolve(if (admission) "admission-exchange" else "exchange")
            session =
                ExchangeSession(
                    AndroidNative(this, proof, action),
                    PrivateTransfer(directory),
                )
        }
        val current = session ?: return
        val before = screen
        screen = before.copy(busy = true)
        worker.execute {
            try {
                val next = current.run(action, before)
                mainExecutor.execute {
                    if (session === current) {
                        if (action == AdmissionCommand.Cancel) stop(R.string.admission_cancelled)
                        else screen = next
                    }
                }
            } catch (failure: Exception) {
                mainExecutor.execute {
                    if (session === current) stop(failure.messageId(current.admission))
                }
            } catch (_: LinkageError) {
                mainExecutor.execute { if (session === current) stop(R.string.unavailable) }
            }
        }
    }

    private fun Exception.messageId(admission: Boolean) =
        when (this) {
            is ExchangeException.Stale ->
                if (admission) R.string.admission_stale else R.string.stale
            is ExchangeException.Unavailable -> R.string.unavailable
            is ExchangeException.Cancelled -> R.string.closed
            is ExchangeException.InternalFailure -> R.string.internal_failure
            is ExchangeException.OutcomeUnknown ->
                if (admission) R.string.admission_unknown else R.string.outcome_unknown
            is ExchangeException.Storage,
            is java.io.IOException -> R.string.storage_failure
            else -> R.string.rejected
        }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}
