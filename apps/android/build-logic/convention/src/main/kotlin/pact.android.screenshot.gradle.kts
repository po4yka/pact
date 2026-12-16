// SPDX-License-Identifier: MPL-2.0

plugins { id("io.github.takahirom.roborazzi") }

tasks.named("check") { dependsOn(tasks.matching { it.name == "verifyRoborazziDebug" }) }

dependencies {
    "testImplementation"(platform(pactLibrary("compose-bom")))
    "testImplementation"(pactLibrary("compose-ui-test-junit4"))
    "debugImplementation"(platform(pactLibrary("compose-bom")))
    "debugImplementation"(pactLibrary("compose-ui-test-manifest"))
    "testImplementation"(pactLibrary("roborazzi"))
    "testImplementation"(pactLibrary("roborazzi-compose"))
    "testImplementation"(pactLibrary("roborazzi-accessibility-check"))
}
