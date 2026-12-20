// SPDX-License-Identifier: MPL-2.0

plugins { id("pact.android.feature") }

android {
    namespace = "dev.po4yka.pact.feature.about"
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
}

dependencies {
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.accessibility.test.framework) {
        exclude(group = "androidx.test.espresso")
    }
    androidTestImplementation(libs.guava.android)
}
