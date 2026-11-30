// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.LibraryExtension

plugins {
    id("com.android.library")
    id("pact.ktfmt")
}

extensions.configure<LibraryExtension> {
    configurePactAndroid(this)
    defaultConfig { minSdk = pactVersion("android-minSdk").toInt() }
}

kotlin { compilerOptions { jvmTarget.set(pactJvmTarget) } }
