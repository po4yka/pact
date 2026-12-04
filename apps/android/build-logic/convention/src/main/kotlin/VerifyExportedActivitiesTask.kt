// SPDX-License-Identifier: MPL-2.0

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails the build if the merged manifest does not have exactly one exported activity. */
@CacheableTask
abstract class VerifyExportedActivitiesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val defects = ExportedActivities.manifestDefects(mergedManifest.get().asFile)
        val lines = listOf("required: 1 exported activity") + defects.map { "DEFECT $it" }
        report.get().asFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
        if (defects.isNotEmpty()) {
            throw GradleException(
                "The merged manifest has a wrong set of exported activities:\n" +
                    defects.joinToString("\n"),
            )
        }
        logger.lifecycle("Exported activities: 1 in the merged manifest.")
    }
}
