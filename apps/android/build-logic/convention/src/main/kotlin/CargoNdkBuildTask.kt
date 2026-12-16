// SPDX-License-Identifier: MPL-2.0

import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault

/**
 * Builds the Rust core for Android with `cargo ndk` and writes one `libpact_ffi.so` for each ABI
 * into [jniLibsDirectory] (docs/PLATFORM-STACK.md §3.2).
 *
 * The build uses the committed `Cargo.lock` and the toolchain of `rust-toolchain.toml`.
 */
@DisableCachingByDefault(because = "The result depends on the Rust toolchain outside the inputs")
abstract class CargoNdkBuildTask : DefaultTask() {
    @get:Inject abstract val execOperations: ExecOperations

    /** The `cargo` executable. `rustup` selects the pinned toolchain in the workspace. */
    @get:Input abstract val cargoExecutable: Property<String>

    /** The pinned version of cargo-ndk. The task rejects a different installed version. */
    @get:Input abstract val cargoNdkVersion: Property<String>

    @get:Input abstract val abis: ListProperty<String>

    @get:Input abstract val minSdk: Property<Int>

    @get:Input abstract val cargoPackage: Property<String>

    @get:Input abstract val cargoProfile: Property<String>

    @get:Input abstract val ndkVersion: Property<String>

    @get:Internal abstract val ndkDirectory: DirectoryProperty

    @get:Internal abstract val workspaceDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal abstract val cargoTargetDirectory: DirectoryProperty

    @get:OutputDirectory abstract val jniLibsDirectory: DirectoryProperty

    /** The C symbols that each library MUST export ([REQUIRED_EXPORTS]). */
    @get:Input abstract val requiredExports: ListProperty<String>

    /** The Cargo features of the package. The default is no feature. */
    @get:Input abstract val cargoFeatures: ListProperty<String>

    /** The prefixes that no exported symbol can have ([TRIAL_EXPORT_PREFIX]). */
    @get:Input abstract val forbiddenExportPrefixes: ListProperty<String>

    init {
        cargoFeatures.convention(emptyList())
        forbiddenExportPrefixes.convention(emptyList())
    }

    @TaskAction
    fun build() {
        requirePinnedCargoNdk()

        val output = jniLibsDirectory.get().asFile
        output.deleteRecursively()
        output.mkdirs()

        val command =
            mutableListOf(cargoExecutable.get(), "ndk", "--platform", minSdk.get().toString())
        abis.get().forEach { abi -> command += listOf("--target", abi) }
        command += listOf("--output-dir", output.absolutePath)
        command += listOf("build", "--locked", "--package", cargoPackage.get())
        command += listOf("--profile", cargoProfile.get())
        if (cargoFeatures.get().isNotEmpty()) {
            command += listOf("--features", cargoFeatures.get().joinToString(","))
        }

        execOperations.exec {
            workingDir = workspaceDirectory.get().asFile
            environment("ANDROID_NDK_HOME", ndkDirectory.get().asFile.absolutePath)
            environment("CARGO_TARGET_DIR", cargoTargetDirectory.get().asFile.absolutePath)
            commandLine(command)
        }

        for (abi in abis.get()) {
            val library = output.resolve("$abi/lib${cargoPackage.get().replace('-', '_')}.so")
            check(library.isFile) { "cargo ndk did not write $library" }
            requireExports(library)
        }
    }

    /** Lists the dynamic symbols of [library] with the `llvm-nm` of the NDK. */
    private fun requireExports(library: File) {
        val prebuilt = ndkDirectory.get().asFile.resolve("toolchains/llvm/prebuilt")
        val nm =
            prebuilt
                .listFiles()
                .orEmpty()
                .map { it.resolve("bin/llvm-nm") }
                .singleOrNull(File::canExecute)
                ?: throw GradleException("The NDK in $prebuilt has no single llvm-nm")
        val stdout = ByteArrayOutputStream()
        execOperations.exec {
            commandLine(
                nm.absolutePath,
                "--dynamic",
                "--defined-only",
                "--format=just-symbols",
                library.absolutePath,
            )
            standardOutput = stdout
        }
        val symbols = stdout.toString(Charsets.UTF_8)
        val missing = ExportedSymbols.missing(symbols, requiredExports.get())
        if (missing.isNotEmpty()) {
            throw GradleException("$library does not export $missing (SlotTransfer.kt)")
        }
        val forbidden = ExportedSymbols.forbidden(symbols, forbiddenExportPrefixes.get())
        if (forbidden.isNotEmpty()) {
            throw GradleException(
                "$library exports ${forbidden.size} symbols of the trial path, for example " +
                    "${forbidden.first()} (ADR-038)",
            )
        }
    }

    private fun requirePinnedCargoNdk() {
        val stdout = ByteArrayOutputStream()
        execOperations.exec {
            workingDir = workspaceDirectory.get().asFile
            commandLine(cargoExecutable.get(), "ndk", "--version")
            standardOutput = stdout
        }
        val installed = stdout.toString(Charsets.UTF_8).trim().substringAfterLast(' ')
        if (installed != cargoNdkVersion.get()) {
            throw GradleException(
                "cargo-ndk ${cargoNdkVersion.get()} is necessary, but '$installed' is installed. " +
                    "Install the pinned version (docs/PLATFORM-STACK.md §2).",
            )
        }
    }
}
