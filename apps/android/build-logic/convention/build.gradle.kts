// SPDX-License-Identifier: MPL-2.0

plugins {
    `kotlin-dsl`
    alias(libs.plugins.ktfmt) apply false
}

if (providers.gradleProperty("pact.ktfmt").map(String::toBoolean).getOrElse(false)) {
    apply(plugin = "com.ncorti.ktfmt.gradle")
    extensions.configure<com.ncorti.ktfmt.gradle.KtfmtExtension> { kotlinLangStyle() }
    dependencies { "ktfmt"(libs.ktfmt) }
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
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.bundletool)
    compileOnly(libs.kotlin.compose.gradle.plugin)
    compileOnly(libs.kotlin.serialization.gradle.plugin)
    compileOnly(libs.ksp.gradle.plugin)
    compileOnly(libs.hilt.gradle.plugin)
    compileOnly(libs.roborazzi.gradle.plugin)
    implementation(libs.ktfmt.gradle.plugin)

    testImplementation(libs.junit)
}
