// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.library")
    id("pact.android.hilt")
    id("pact.android.test")
}

android {
    namespace = "dev.po4yka.pact.core.ffi"
}

dependencies {
    api(libs.kotlinx.collections.immutable)
    implementation(project(":core:ffi:bindings"))
    implementation("${libs.jna.get()}@aar")
    implementation(libs.kotlinx.coroutines.android)
}
