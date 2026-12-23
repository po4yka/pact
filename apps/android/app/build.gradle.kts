// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.application")
    id("pact.android.compose")
    id("pact.android.hilt")
    id("pact.android.test")
    id("pact.android.screenshot")
}

android {
    namespace = "dev.po4yka.pact"

    defaultConfig {
        applicationId = "dev.po4yka.pact"
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters +=
            listOf(
                "ar",
                "cs",
                "da",
                "de",
                "el",
                "en",
                "fi",
                "fr",
                "hi",
                "hu",
                "in",
                "it",
                "iw",
                "ja",
                "ka",
                "ko",
                "ms",
                "nb",
                "nl",
                "pl",
                "pt-rBR",
                "ro",
                "ru",
                "sv",
                "th",
                "tr",
                "uk",
                "vi",
                "zh-rCN",
                "zh-rTW",
                "b+es+419",
            )
    }

    buildTypes {
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isProfileable = true
        }
    }
    sourceSets {
        getByName("benchmark") { kotlin.directories += "src/release/kotlin" }
        getByName("testDebug") { kotlin.directories += "src/testShared/kotlin" }
        getByName("androidTest") {
            kotlin.directories += "src/testShared/kotlin"
            assets.directories += "../../../crates/pact-trial/vectors"
            assets.directories += "../../../crates/pact-test-vectors/vectors"
        }
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:ffi"))
    implementation(project(":core:platform"))
    implementation(project(":feature:about"))
    implementation(project(":feature:request"))
    implementation(project(":feature:vault"))
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.serialization.core)

    debugImplementation(libs.androidx.camera.core)
    debugImplementation(libs.androidx.camera.camera2)
    debugImplementation(libs.androidx.camera.lifecycle)
    debugImplementation(libs.androidx.camera.compose)
    debugImplementation(libs.zxing.core)
    debugImplementation(libs.mlkit.barcode.scanning)
    debugImplementation(libs.androidx.lifecycle.runtime.compose)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
}

tasks.withType<Test>().configureEach {
    inputs
        .file(rootProject.file("../../crates/pact-trial/vectors/trial_qr_offer_parts.json"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("trialQrVectors")
}
