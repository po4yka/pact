// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
    id("com.android.library")
    id("pact.ktfmt")
    id("pact.module-rules")
}

applyPactDetektOnRequest()

extensions.configure<LibraryExtension> {
    configurePactAndroid(this)
    defaultConfig { minSdk = pactVersion("android-minSdk").toInt() }
}

configurePactKotlin(extensions.getByType<KotlinAndroidProjectExtension>())

extensions.configure<LibraryAndroidComponentsExtension> {
    project.checkConnectedTests(sdkComponents.adb)
}
