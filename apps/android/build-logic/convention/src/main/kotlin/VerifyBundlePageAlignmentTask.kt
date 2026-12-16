// SPDX-License-Identifier: MPL-2.0

import com.android.tools.build.bundletool.androidtools.Aapt2Command
import com.android.tools.build.bundletool.commands.BuildApksCommand
import com.android.tools.build.bundletool.model.version.BundleToolVersion
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Fails the build if an APK that bundletool makes from the App Bundle has a native library without
 * 16 KB page support.
 */
@CacheableTask
abstract class VerifyBundlePageAlignmentTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val bundle: RegularFileProperty

    /** The `aapt2` executable that bundletool uses to convert the resources. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val aapt2: RegularFileProperty

    /**
     * The bundletool version of the version catalog. The plugin classpath MUST have this version.
     */
    @get:Input abstract val bundletoolVersion: Property<String>

    @get:Input abstract val requiredAbis: ListProperty<String>

    /** The file names of the libraries that each ABI of [requiredAbis] MUST have. */
    @get:Input abstract val requiredLibraries: ListProperty<String>

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val current = BundleToolVersion.getCurrentVersion().toString()
        if (current != bundletoolVersion.get()) {
            throw GradleException(
                "The plugin classpath has bundletool $current, not ${bundletoolVersion.get()}",
            )
        }
        val work = temporaryDir.apply { deleteRecursively() }.also { it.mkdirs() }
        val apkSet = File(work, "bundle.apks")
        BuildApksCommand.builder()
            .setBundlePath(bundle.get().asFile.toPath())
            .setOutputFile(apkSet.toPath())
            .setOverwriteOutput(true)
            .setAapt2Command(Aapt2Command.createFromExecutablePath(aapt2.get().asFile.toPath()))
            .build()
            .execute()
        val apks = extractApks(apkSet, File(work, "apks"))

        val lines = apks.flatMap { apk ->
            PageAlignment.nativeLibraries(apk).map {
                "${apk.name}: ${it.name} (offset ${it.dataOffset})"
            }
        }
        val defects = PageAlignment.apkSetDefects(apks, requiredAbis.get(), requiredLibraries.get())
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
                "Native libraries without 16 KB page support in the APKs of the bundle:\n" +
                    defects.joinToString("\n"),
            )
        }
        logger.lifecycle(
            "16 KB page alignment: ${lines.size} native libraries checked in ${apks.size} APKs.",
        )
    }

    private fun extractApks(apkSet: File, directory: File): List<File> {
        directory.mkdirs()
        val root = directory.toPath().toRealPath()
        return ZipFile(apkSet).use { zip ->
            zip.entries()
                .asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".apk") }
                .map { entry ->
                    val target = root.resolve(entry.name.replace('/', '_')).normalize()
                    if (!target.startsWith(root) || target.parent != root) {
                        throw GradleException("The APK set has the entry name ${entry.name}")
                    }
                    zip.getInputStream(entry).use { Files.copy(it, target) }
                    target.toFile()
                }
                .sortedBy { it.name }
                .toList()
        }
    }
}
