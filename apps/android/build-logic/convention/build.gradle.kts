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
    // `src/detekt/kotlin` is a source directory only with `-Ppact.detekt=true`. These tasks check
    // and format it in each build.
    val detektSources = fileTree("src/detekt/kotlin") { include("**/*.kt", "**/*.kts") }
    val ktfmtCheckDetekt =
        tasks.register<com.ncorti.ktfmt.gradle.tasks.KtfmtCheckTask>("ktfmtCheckDetekt") {
            source = detektSources
        }
    val ktfmtFormatDetekt =
        tasks.register<com.ncorti.ktfmt.gradle.tasks.KtfmtFormatTask>("ktfmtFormatDetekt") {
            source = detektSources
        }
    tasks.named("ktfmtCheck") { dependsOn(ktfmtCheckDetekt) }
    tasks.named("ktfmtFormat") { dependsOn(ktfmtFormatDetekt) }
}

// detekt (docs/STATIC-ANALYSIS.md §4.5) is an alpha release. Only with `-Ppact.detekt=true`
// does build-logic compile the plugin `pact.detekt` in `src/detekt/kotlin` and put the detekt
// plugin on the classpath. A build without the property, such as the release build, does not
// have it. The plugin is a class, not a precompiled script, because kotlin-dsl finds precompiled
// scripts only in the source directories that exist when it is applied.
val pactDetekt: Boolean =
    providers.gradleProperty("pact.detekt").map(String::toBoolean).getOrElse(false)

if (pactDetekt) {
    sourceSets.main { kotlin.srcDir("src/detekt/kotlin") }
    dependencies { implementation(libs.detekt.gradle.plugin) }
    gradlePlugin {
        plugins {
            register("pactDetekt") {
                id = "pact.detekt"
                implementationClass = "PactDetektPlugin"
            }
        }
    }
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

    testImplementation(libs.junit)
}
