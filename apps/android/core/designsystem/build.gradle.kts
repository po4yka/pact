// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.library")
    id("pact.android.compose")
    id("pact.android.test")
    id("pact.android.screenshot")
}

android { namespace = "dev.po4yka.pact.core.designsystem" }

dependencies { implementation(libs.androidx.activity.compose) }
