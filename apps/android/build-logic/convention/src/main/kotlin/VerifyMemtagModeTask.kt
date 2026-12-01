// SPDX-License-Identifier: MPL-2.0

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails the build if the merged manifest does not set the required MTE mode. */
@CacheableTask
abstract class VerifyMemtagModeTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:Input abstract val requiredMode: Property<String>

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val defects = MemtagMode.manifestDefects(mergedManifest.get().asFile, requiredMode.get())
        val lines =
            listOf("required android:memtagMode=\"${requiredMode.get()}\"") +
                defects.map { "DEFECT $it" }
        report.get().asFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
        if (defects.isNotEmpty()) {
            throw GradleException(
                "The merged manifest has a wrong MTE mode:\n" + defects.joinToString("\n"),
            )
        }
        logger.lifecycle(
            "MTE mode: android:memtagMode=\"${requiredMode.get()}\" in the merged manifest.",
        )
    }
}
