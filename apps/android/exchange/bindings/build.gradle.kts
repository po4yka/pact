// SPDX-License-Identifier: MPL-2.0

plugins { id("pact.android.library") }

android {
    namespace = "dev.po4yka.pact.exchange.bindings"
    defaultConfig { ndk { abiFilters.retainAll(setOf("arm64-v8a")) } }
}

androidComponents.beforeVariants { it.enable = it.buildType == "debug" }

val root = rootProject.layout.projectDirectory.dir("../..")
val exchange = root.dir("tools/compatibility/approval-exchange")
val buildExchange =
    tasks.register<CargoNdkBuildTask>("buildExchange") {
        cargoExecutable.set("cargo")
        cargoNdkVersion.set(libs.versions.cargo.ndk)
        abis.set(listOf("arm64-v8a"))
        minSdk.set(libs.versions.android.minSdk.map(String::toInt))
        cargoPackage.set("approval-exchange")
        cargoProfile.set("release")
        ndkVersion.set(libs.versions.android.ndk)
        ndkDirectory.set(androidComponents.sdkComponents.ndkDirectory)
        workspaceDirectory.set(exchange)
        sources.from(
            root.file("Cargo.toml"),
            root.file("Cargo.lock"),
            root.file("rust-toolchain.toml"),
            root.dir("crates").asFileTree.matching { exclude("**/target/**") },
            exchange.asFileTree.matching { exclude("target/**") },
        )
        cargoTargetDirectory.set(layout.buildDirectory.dir("cargo-target"))
        jniLibsDirectory.set(layout.buildDirectory.dir("generated/jniLibs"))
        requiredExports.set(
            REQUIRED_EXPORTS +
                listOf(
                    "uniffi_pact_ffi_fn_constructor_vaultcontroller_new",
                    "uniffi_approval_exchange_fn_method_exchange_reply",
                    "uniffi_approval_exchange_fn_method_exchange_handoff_update",
                    "uniffi_approval_exchange_fn_method_exchange_quorum_handoff",
                ),
        )
    }

abstract class GenerateBindings : Exec() {
    @get:OutputDirectory abstract val bindings: DirectoryProperty
}

val generateBindings =
    tasks.register<GenerateBindings>("generateBindings") {
        val library = buildExchange.flatMap {
            it.jniLibsDirectory.file("arm64-v8a/libapproval_exchange.so")
        }
        inputs.files(
            library,
            layout.projectDirectory.file("bindings.sh"),
            layout.projectDirectory.file("uniffi.toml"),
            root.file("Cargo.lock"),
            root.dir("tools/packaging/uniffi-bindgen/src"),
        )
        bindings.set(layout.buildDirectory.dir("generated/bindings"))
        commandLine("bash", "bindings.sh", library.get().asFile, bindings.get().asFile)
    }

androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(
        buildExchange,
        CargoNdkBuildTask::jniLibsDirectory,
    )
    variant.sources.kotlin?.addGeneratedSourceDirectory(
        generateBindings,
        GenerateBindings::bindings,
    )
}

dependencies {
    implementation("${libs.jna.get()}@aar")
    compileOnly(libs.androidx.annotation)
}
