// SPDX-License-Identifier: MPL-2.0

plugins {
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

dependencies {
    "implementation"(pactLibrary("hilt-android"))
    "ksp"(pactLibrary("hilt-compiler"))
}
