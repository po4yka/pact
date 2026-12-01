// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import dev.po4yka.pact.core.designsystem.PactTheme

/** The single activity of the application (docs/PLATFORM-STACK.md §3.7). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge is mandatory at API 37 (docs/PLATFORM-STACK.md §3.1). This call also
        // sets the system bar styles for the light and the dark theme.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The protection is on the window before the window shows content
        // (docs/ARCHITECTURE.md §14.9).
        window.applyScreenProtection()
        setContent { PactTheme { PactNavDisplay() } }
    }
}
