// SPDX-License-Identifier: MPL-2.0

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension

// detekt 2.0.0-alpha.7 as an advisory check (docs/STATIC-ANALYSIS.md §4.5). It has the Kotlin
// size and complexity limits of §8.1. The plugin is a pre-release version, so it is applied only
// with the Gradle property `pact.detekt=true`, which only the advisory CI job sets. A normal build
// does not run it, and it never changes the APK. Findings do not fail the task
// (`ignoreFailures`); the CI job keeps the SARIF reports as an artifact. The generated UniFFI
// bindings are not analyzed: the generator owns them (§1, rule 4).
if (providers.gradleProperty("pact.detekt").map(String::toBoolean).getOrElse(false)) {
    pluginManager.apply("dev.detekt")
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        ignoreFailures.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    }
    tasks.withType<Detekt>().configureEach {
        // The type resolution of a variant reads the classes that KSP generates for it (Hilt). The
        // detekt plugin does not declare this input, and Gradle rejects the implicit dependency.
        val kspTask = "ksp${name.removePrefix("detekt")}Kotlin"
        dependsOn(tasks.matching { it.name == kspTask })
        exclude("dev/po4yka/pact/core/ffi/generated/**")
        reports {
            sarif.required.set(true)
            checkstyle.required.set(false)
            markdown.required.set(false)
            html.required.set(false)
        }
    }
}
