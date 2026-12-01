// SPDX-License-Identifier: MPL-2.0

plugins {
    `kotlin-dsl`
    alias(libs.plugins.ktfmt) apply false
}

// build-logic formats its own sources with the same rule as the modules: the ktfmt plugin is
// applied only with `-Ppact.ktfmt=true` (docs/STATIC-ANALYSIS.md §4.4).
if (providers.gradleProperty("pact.ktfmt").map(String::toBoolean).getOrElse(false)) {
    apply(plugin = "com.ncorti.ktfmt.gradle")
    extensions.configure<com.ncorti.ktfmt.gradle.KtfmtExtension> { kotlinLangStyle() }
    dependencies { "ktfmt"(libs.ktfmt) }
}

dependencies {
    // The root build applies these plugins with `apply false`, so the
    // convention plugins need them only at compile time.
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.kotlin.compose.gradle.plugin)
    compileOnly(libs.kotlin.serialization.gradle.plugin)
    compileOnly(libs.ksp.gradle.plugin)
    compileOnly(libs.hilt.gradle.plugin)
    compileOnly(libs.roborazzi.gradle.plugin)
    implementation(libs.ktfmt.gradle.plugin)
    implementation(libs.detekt.gradle.plugin)

    testImplementation(libs.junit)
}
