// SPDX-License-Identifier: MPL-2.0

plugins { id("pact.android.benchmark") }

android { namespace = "dev.po4yka.pact.benchmark" }

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.junit)
}
