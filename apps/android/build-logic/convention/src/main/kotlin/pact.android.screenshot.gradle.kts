// SPDX-License-Identifier: MPL-2.0

// Compose UI tests and Roborazzi screenshot tests on the JVM (docs/PLATFORM-STACK.md §3.10).
// A module with Compose UI applies this plugin together with `pact.android.test`.
plugins { id("io.github.takahirom.roborazzi") }

// `check` compares the screens with the recorded screenshots.
tasks.named("check") { dependsOn(tasks.matching { it.name == "verifyRoborazziDebug" }) }

dependencies {
    "testImplementation"(platform(pactLibrary("compose-bom")))
    "testImplementation"(pactLibrary("compose-ui-test-junit4"))
    "debugImplementation"(platform(pactLibrary("compose-bom")))
    "debugImplementation"(pactLibrary("compose-ui-test-manifest"))
    "testImplementation"(pactLibrary("roborazzi"))
    "testImplementation"(pactLibrary("roborazzi-compose"))
}
