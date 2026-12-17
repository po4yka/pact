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

/** Fails the build if the merged manifest asks for a permission in [ForbiddenPermissions]. */
@CacheableTask
abstract class VerifyForbiddenPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val defects = ForbiddenPermissions.manifestDefects(mergedManifest.get().asFile)
        val lines =
            listOf("forbidden: ${ForbiddenPermissions.FORBIDDEN.sorted().joinToString()}") +
                defects.map { "DEFECT $it" }
        report.get().asFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
        if (defects.isNotEmpty()) {
            throw GradleException(
                "The merged manifest asks for a forbidden permission:\n" +
                    defects.joinToString("\n"),
            )
        }
        logger.lifecycle("Forbidden permissions: none in the merged manifest.")
    }
}
