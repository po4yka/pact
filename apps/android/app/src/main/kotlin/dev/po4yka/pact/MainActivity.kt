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
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.AndroidEntryPoint
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.rustVaultSession
import dev.po4yka.pact.core.platform.KeystoreSecureStorage
import dev.po4yka.pact.core.platform.PromptHost
import dev.po4yka.pact.core.platform.VaultDirectory
import dev.po4yka.pact.feature.vault.VaultScreen
import dev.po4yka.pact.feature.vault.VaultViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher

/** The single activity of the application (docs/PLATFORM-STACK.md §3.7). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject @FfiDispatcher lateinit var dispatcher: CoroutineDispatcher
    private val vault by lazy { ViewModelProvider(this)[VaultViewModel::class.java] }
    @Volatile private var foreground = false

    /** The activity is the host of the system prompt only while it is resumed. */
    internal val promptHost = PromptHost { takeIf { foreground } }
    private val screenOff =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) lockForBackground()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge is mandatory at API 37 (docs/PLATFORM-STACK.md §3.1). This call also
        // sets the system bar styles for the light and the dark theme.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The protection is on the window before the window shows content
        // (docs/ARCHITECTURE.md §14.9).
        window.applyScreenProtection()
        setContent { PactTheme { PactNavDisplay { onAbout -> VaultScreen(vault, onAbout) } } }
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
                { files.prepare().absolutePath },
                storage,
                files::protectFiles,
                storage::retire,
            )
        }
    }

    override fun onPause() {
        // A paused activity can be partly covered by a window of a different application, so it
        // starts no prompt. The system prompt is a SystemUI window and does not pause this activity
        // (docs/ARCHITECTURE.md §14.3).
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
        vault.leaveForeground()
    }
}
