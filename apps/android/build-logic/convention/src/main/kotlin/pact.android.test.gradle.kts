// SPDX-License-Identifier: MPL-2.0

// JVM tests: JUnit 4, coroutines test, Turbine, and Robolectric
// (docs/PLATFORM-STACK.md §3.10).
dependencies {
    "testImplementation"(pactLibrary("junit"))
    "testImplementation"(pactLibrary("kotlinx-coroutines-test"))
    "testImplementation"(pactLibrary("turbine"))
    "testImplementation"(pactLibrary("robolectric"))
    "testImplementation"(pactLibrary("androidx-test-core"))
    "testImplementation"(pactLibrary("androidx-test-ext-junit"))
}
