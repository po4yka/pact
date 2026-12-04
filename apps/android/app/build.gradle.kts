// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.application")
    id("pact.android.compose")
    id("pact.android.hilt")
    id("pact.android.test")
}

android {
    namespace = "dev.po4yka.pact"

    defaultConfig {
        applicationId = "dev.po4yka.pact"
        versionCode = 1
        versionName = "0.1.0"
        // The instrumented test proves the accessibility restriction on a device or an emulator
        // (docs/ARCHITECTURE.md §14.9). It is not part of the CI test jobs.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The first version has English only (docs/DESIGN.md §6.1). The filter removes the
    // translations of the libraries, so that no screen mixes English with another language.
    androidResources { localeFilters += "en" }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:ffi"))
    implementation(project(":core:platform"))
    implementation(project(":feature:about"))
    implementation(project(":feature:vault"))
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.serialization.core)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
}
