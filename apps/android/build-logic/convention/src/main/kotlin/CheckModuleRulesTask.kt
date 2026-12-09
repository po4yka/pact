// SPDX-License-Identifier: MPL-2.0

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails the build if a module breaks a rule of [ModuleRules]. */
@CacheableTask
abstract class CheckModuleRulesTask : DefaultTask() {
    @get:Input abstract val modulePath: Property<String>

    @get:Input abstract val dependencyPaths: ListProperty<String>

    /** The project dependencies in an `api` configuration, which a consumer also sees. */
    @get:Input abstract val exportedDependencyPaths: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val files =
            sources.files.map { file ->
                ModuleFile(
                    name = file.name,
                    isUniffiBinding =
                        file.extension == "kt" &&
                            file.useLines { lines ->
                                lines.take(3).any(ModuleRules::isUniffiHeader)
                            },
                )
            }
        val violations =
            ModuleRules.violations(
                modulePath.get(),
                dependencyPaths.get(),
                files,
                exportedDependencyPaths.get(),
            )
        report
            .get()
            .asFile
            .writeText(
                violations.joinToString(separator = "\n", postfix = "\n").ifBlank {
                    "No violation.\n"
                },
            )
        if (violations.isNotEmpty()) {
            throw GradleException("Module rule violations:\n" + violations.joinToString("\n"))
        }
    }
}
