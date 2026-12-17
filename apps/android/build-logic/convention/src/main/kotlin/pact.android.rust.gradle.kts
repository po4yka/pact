// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension

check(path == UNIFFI_BINDINGS_MODULE) {
    "Only $UNIFFI_BINDINGS_MODULE can apply pact.android.rust, not $path"
}

val workspace: Directory = rootProject.layout.projectDirectory.dir("../..")

/**
 * Registers the build of `libpact_ffi.so` for one build type. The debug build adds the Cargo
 * feature `trial` (ADR-038). The release build has no feature, and it fails when the library
 * exports a symbol of the trial path (ARCHITECTURE.md §18.2).
 */
fun registerCargoNdkBuild(buildType: String, trial: Boolean): TaskProvider<CargoNdkBuildTask> =
    tasks.register<CargoNdkBuildTask>(
        "cargoNdkBuild${buildType.replaceFirstChar(Char::uppercaseChar)}",
    ) {
        group = "build"
        description = "Builds libpact_ffi.so of the $buildType build for each ABI with cargo ndk."
        cargoExecutable.set(providers.gradleProperty("pact.cargo").orElse("cargo"))
        cargoNdkVersion.set(pactVersion("cargo-ndk"))
        abis.set(pactAbis)
        minSdk.set(pactVersion("android-minSdk").toInt())
        cargoPackage.set("pact-ffi")
        cargoProfile.set("android-jni")
        ndkVersion.set(pactVersion("android-ndk"))
        workspaceDirectory.set(workspace)
        sources.from(
            workspace.file("Cargo.toml"),
            workspace.file("Cargo.lock"),
            workspace.file("rust-toolchain.toml"),
            workspace.dir("crates").asFileTree.matching { exclude("**/target/**") },
        )
        cargoTargetDirectory.set(layout.buildDirectory.dir("cargo-target/$buildType"))
        jniLibsDirectory.set(layout.buildDirectory.dir("generated/jniLibs/$buildType"))
        if (trial) {
            cargoFeatures.set(listOf("trial"))
            requiredExports.set(REQUIRED_EXPORTS + TRIAL_REQUIRED_EXPORTS)
        } else {
            requiredExports.set(REQUIRED_EXPORTS)
            forbiddenExportPrefixes.set(listOf(TRIAL_EXPORT_PREFIX))
        }
    }

val cargoNdkBuilds: Map<String, TaskProvider<CargoNdkBuildTask>> =
    mapOf(
        "debug" to registerCargoNdkBuild("debug", trial = true),
        "release" to registerCargoNdkBuild("release", trial = false),
    )

extensions.configure<LibraryAndroidComponentsExtension> {
    cargoNdkBuilds.values.forEach { build ->
        build.configure { ndkDirectory.set(sdkComponents.ndkDirectory) }
    }
    onVariants { variant ->
        val build =
            cargoNdkBuilds[variant.buildType]
                ?: throw GradleException("No Rust build for the build type ${variant.buildType}")
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            build,
            CargoNdkBuildTask::jniLibsDirectory,
        )
    }
}

extensions.configure<LibraryExtension> {
    defaultConfig { ndk { abiFilters += pactAbis } }
}

dependencies { "implementation"("${pactLibrary("jna").get()}@aar") }
