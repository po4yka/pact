// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension

// Adds the Rust core to an Android library module: a task calls `cargo ndk`, and the result is
// a generated `jniLibs` directory of each variant (docs/PLATFORM-STACK.md §3.2).

// Only :core:ffi contains the native libraries (docs/STATIC-ANALYSIS.md §4.6).
check(path == ":core:ffi") { "Only :core:ffi can apply pact.android.rust, not $path" }

val workspace: Directory = rootProject.layout.projectDirectory.dir("../..")

val cargoNdkBuild =
    tasks.register<CargoNdkBuildTask>("cargoNdkBuild") {
        group = "build"
        description = "Builds libpact_ffi.so for each ABI with cargo ndk."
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
        cargoTargetDirectory.set(layout.buildDirectory.dir("cargo-target"))
        jniLibsDirectory.set(layout.buildDirectory.dir("generated/jniLibs"))
        requiredExports.set(REQUIRED_EXPORTS)
    }

extensions.configure<LibraryAndroidComponentsExtension> {
    cargoNdkBuild.configure { ndkDirectory.set(sdkComponents.ndkDirectory) }
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            cargoNdkBuild,
            CargoNdkBuildTask::jniLibsDirectory,
        )
    }
}

// The generated bindings load the library through JNA (docs/PLATFORM-STACK.md §3.3).
extensions.configure<LibraryExtension> {
    defaultConfig { ndk { abiFilters += pactAbis } }
}

dependencies { "implementation"("${pactLibrary("jna").get()}@aar") }
