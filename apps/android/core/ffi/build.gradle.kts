// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.library")
    id("pact.android.rust")
    id("pact.android.hilt")
    id("pact.android.test")
}

android {
    namespace = "dev.po4yka.pact.core.ffi"
    defaultConfig { consumerProguardFiles("consumer-rules.pro") }
}

dependencies {
    api(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.coroutines.android)
}
