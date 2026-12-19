// SPDX-License-Identifier: MPL-2.0

plugins { id("pact.android.feature") }

android { namespace = "dev.po4yka.pact.feature.request" }

dependencies {
    implementation(project(":core:platform"))
    "testReleaseImplementation"(libs.compose.ui.test.manifest)
}
