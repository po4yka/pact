// SPDX-License-Identifier: MPL-2.0

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails the build if a native library of an APK does not support 16 KB pages. */
@CacheableTask
abstract class VerifyPageAlignmentTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Input abstract val requiredAbis: ListProperty<String>

    /** The file names of the libraries that each ABI of [requiredAbis] MUST have. */
    @get:Input abstract val requiredLibraries: ListProperty<String>

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val apks =
            apkDirectory
                .get()
                .asFileTree
                .files
                .filter { it.extension == "apk" }
                .sortedBy { it.name }
        if (apks.isEmpty()) {
            throw GradleException("No APK in ${apkDirectory.get().asFile}")
        }
        val lines = mutableListOf<String>()
        val defects = mutableListOf<String>()
        for (apk in apks) {
            for (library in PageAlignment.nativeLibraries(apk)) {
                lines += "${apk.name}: ${library.name} (offset ${library.dataOffset})"
            }
            defects += PageAlignment.apkDefects(apk, requiredAbis.get(), requiredLibraries.get())
        }
        report
            .get()
            .asFile
            .writeText(
                (lines + defects.map { "DEFECT $it" }).joinToString(
                    separator = "\n",
                    postfix = "\n",
                ),
            )
        if (defects.isNotEmpty()) {
            throw GradleException(
                "Native libraries without 16 KB page support:\n" + defects.joinToString("\n"),
            )
        }
        logger.lifecycle("16 KB page alignment: ${lines.size} native libraries checked.")
    }
}
