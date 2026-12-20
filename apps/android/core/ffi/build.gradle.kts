// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.library")
    id("pact.android.hilt")
    id("pact.android.test")
}

android {
    namespace = "dev.po4yka.pact.core.ffi"
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    sourceSets.getByName("androidTest").assets.directories +=
        "../../../../crates/pact-test-vectors/vectors"
}

dependencies {
    api(libs.kotlinx.collections.immutable)
    implementation(project(":core:ffi:bindings"))
    implementation("${libs.jna.get()}@aar")
    implementation(libs.kotlinx.coroutines.android)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
