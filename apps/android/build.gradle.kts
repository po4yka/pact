// SPDX-License-Identifier: MPL-2.0

// The convention plugins in build-logic apply the Android and Kotlin plugins to the modules.
// The root project formats its own scripts and the sources of build-logic.
plugins {
    base
    id("pact.ktfmt")
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.roborazzi) apply false
}
