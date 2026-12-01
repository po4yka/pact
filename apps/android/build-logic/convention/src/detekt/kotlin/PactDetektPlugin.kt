// SPDX-License-Identifier: MPL-2.0

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension
import dev.detekt.gradle.report.ReportMergeTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

/**
 * The plugin `pact.detekt`: detekt 2.0.0-alpha.7 as an advisory check (docs/STATIC-ANALYSIS.md
 * §4.5).
 *
 * build-logic compiles this class, and puts the detekt plugin on the classpath, only with
 * `-Ppact.detekt=true`. In the root project, the plugin registers one task that merges the SARIF
 * reports of each module for GitHub code scanning. In a module, it applies detekt with type
 * resolution (`detektMain`, `detektTest`). The findings do not fail the build. The generated UniFFI
 * bindings are not analyzed.
 */
class PactDetektPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        if (target == target.rootProject) {
            target.tasks.register<ReportMergeTask>(REPORT_MERGE_TASK) {
                output.set(target.layout.buildDirectory.file("reports/detekt/detekt.sarif"))
            }
        } else {
            target.configureModule()
        }
    }

    private fun Project.configureModule() {
        pluginManager.apply("dev.detekt")
        extensions.configure<DetektExtension> {
            buildUponDefaultConfig.set(true)
            ignoreFailures.set(true)
            config.setFrom(rootProject.file("config/detekt/detekt.yml"))
            // The SARIF paths are relative to the root of the repository, as GitHub code
            // scanning expects.
            basePath.set(rootProject.layout.projectDirectory.dir("../.."))
        }
        val reportMerge = rootProject.tasks.named<ReportMergeTask>(REPORT_MERGE_TASK)
        tasks.withType<Detekt>().configureEach {
            exclude("dev/po4yka/pact/core/ffi/generated/**")
            // The classpath of `detekt<Variant>` contains the classes that KSP generates, but
            // detekt 2.0.0-alpha.7 does not declare the dependency on `ksp<Variant>Kotlin`.
            // Gradle rejects such an implicit dependency.
            val kspTask = "ksp${name.removePrefix("detekt")}Kotlin"
            dependsOn(tasks.matching { it.name == kspTask })
            reports.sarif.required.set(true)
            // `detektDebug` and `detektRelease` both analyze `src/main`. Only the reports of the
            // debug variant go into the merged report, so each finding occurs once. No module
            // has a source set of the release build type.
            if (!name.contains(RELEASE_VARIANT)) {
                finalizedBy(reportMerge)
                val sarif = reports.sarif.outputLocation
                reportMerge.configure { input.from(sarif) }
            }
        }
    }

    private companion object {
        const val REPORT_MERGE_TASK = "detektReportMerge"
        const val RELEASE_VARIANT = "Release"
    }
}
