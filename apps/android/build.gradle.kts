// SPDX-License-Identifier: MPL-2.0

// The convention plugins in build-logic apply the Android and Kotlin plugins to the modules.
// The root project formats its own scripts, and its `ktfmtCheck` and `ktfmtFormat` also run the
// tasks of build-logic.
plugins {
    base
    id("pact.ktfmt")
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.roborazzi) apply false
}

val buildLogic: IncludedBuild = gradle.includedBuild("build-logic")

tasks.named("check") { dependsOn(buildLogic.task(":convention:check")) }

// detekt (docs/STATIC-ANALYSIS.md §4.5) runs only with `-Ppact.detekt=true`. The root project then
// has the task that merges the SARIF reports of the modules.
if (providers.gradleProperty("pact.detekt").map(String::toBoolean).getOrElse(false)) {
    apply(plugin = "pact.detekt")
}

if (providers.gradleProperty("pact.ktfmt").map(String::toBoolean).getOrElse(false)) {
    tasks.named("ktfmtCheck") { dependsOn(buildLogic.task(":convention:ktfmtCheck")) }
    tasks.named("ktfmtFormat") { dependsOn(buildLogic.task(":convention:ktfmtFormat")) }
}
