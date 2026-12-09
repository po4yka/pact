// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.library")
    id("pact.android.rust")
}

android {
    namespace = "dev.po4yka.pact.core.ffi.bindings"
    defaultConfig { consumerProguardFiles("consumer-rules.pro") }
}

dependencies { compileOnly(libs.androidx.annotation) }
