// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.library")
    id("pact.android.test")
}

android {
    namespace = "dev.po4yka.pact.core.platform"
    // The instrumented tests prove the adapters on a device or an emulator with a secure lock
    // screen. The system prompt needs an answer, so they are not part of the CI test jobs.
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
}

dependencies {
    implementation(project(":core:ffi"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.kotlinx.coroutines.android)
}
