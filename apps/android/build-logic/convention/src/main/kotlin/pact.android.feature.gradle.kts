// SPDX-License-Identifier: MPL-2.0

// A feature module: the screens, the `ViewModel` types, and the navigation keys of one
// feature. It depends on `:core:*` modules only (docs/PLATFORM-STACK.md §3.7).
plugins {
    id("pact.android.library")
    id("pact.android.compose")
    id("pact.android.hilt")
    id("pact.android.test")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("io.github.takahirom.roborazzi")
}

// `check` compares the screens with the recorded screenshots.
tasks.named("check") { dependsOn(tasks.matching { it.name == "verifyRoborazziDebug" }) }

dependencies {
    "implementation"(project(":core:ffi"))
    "implementation"(project(":core:designsystem"))

    "implementation"(pactLibrary("kotlinx-coroutines-android"))
    "implementation"(pactLibrary("kotlinx-collections-immutable"))
    "implementation"(pactLibrary("kotlinx-serialization-core"))
    "implementation"(pactLibrary("androidx-lifecycle-runtime-compose"))
    "implementation"(pactLibrary("androidx-lifecycle-viewmodel-compose"))
    "implementation"(pactLibrary("androidx-hilt-lifecycle-viewmodel-compose"))
    "implementation"(pactLibrary("androidx-navigation3-runtime"))

    "testImplementation"(platform(pactLibrary("compose-bom")))
    "testImplementation"(pactLibrary("compose-ui-test-junit4"))
    "debugImplementation"(platform(pactLibrary("compose-bom")))
    "debugImplementation"(pactLibrary("compose-ui-test-manifest"))
    "testImplementation"(pactLibrary("roborazzi"))
    "testImplementation"(pactLibrary("roborazzi-compose"))
}
