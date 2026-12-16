// SPDX-License-Identifier: MPL-2.0

plugins { id("pact.android.feature") }

android { namespace = "dev.po4yka.pact.feature.vault" }

dependencies {
    implementation(project(":core:platform"))
    testImplementation(libs.androidx.activity.compose)
}
