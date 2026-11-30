// SPDX-License-Identifier: MPL-2.0

// Hilt with KSP. The build has no kapt (docs/PLATFORM-STACK.md §3.6).
plugins {
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

dependencies {
    "implementation"(pactLibrary("hilt-android"))
    "ksp"(pactLibrary("hilt-compiler"))
}
