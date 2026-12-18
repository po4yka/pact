// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.TestExtension
import com.android.build.api.variant.TestAndroidComponentsExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/**
 * A Macrobenchmark module (docs/PERFORMANCE.md). The module tests the `benchmark` build type of
 * `:app`. That build type is release-like and profileable. The module has only the `benchmark`
 * variant, so `assembleDebug`, `assembleRelease` and the release APK do not contain benchmark code.
 */
plugins {
    id("com.android.test")
    id("pact.ktfmt")
    id("pact.module-rules")
}

applyPactDetektOnRequest()

extensions.configure<TestExtension> {
    configurePactAndroid(this)

    defaultConfig {
        minSdk = pactVersion("android-minSdk").toInt()
        targetSdk = pactVersion("android-targetSdk").toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        create(BENCHMARK_BUILD_TYPE) {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

configurePactKotlin(extensions.getByType<KotlinAndroidProjectExtension>())

extensions.configure<TestAndroidComponentsExtension> {
    beforeVariants(selector().all()) { variant ->
        variant.enable = variant.buildType == BENCHMARK_BUILD_TYPE
    }
}
