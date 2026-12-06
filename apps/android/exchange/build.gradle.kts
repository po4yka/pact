// SPDX-License-Identifier: MPL-2.0

plugins {
    id("pact.android.application")
    id("pact.android.compose")
    id("pact.android.test")
}

android {
    namespace = "dev.po4yka.pact.exchange"
    defaultConfig {
        applicationId = "dev.po4yka.pact.exchange"
        versionCode = 1
        versionName = "0.1-stage-b"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.retainAll(setOf("arm64-v8a")) }
    }
    androidResources { localeFilters += "en" }
    packaging.jniLibs.excludes += "**/libpact_ffi.so"
}

kotlin { explicitApiWarning() }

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
            root.dir("apps/android/core/ffi/src/main/kotlin"),
            root.dir("apps/android/core/platform/src/main/kotlin"),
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
    tasks.named<VerifyPageAlignmentTask>("verifyDebugPageAlignment") {
        requiredAbis.set(listOf("arm64-v8a"))
        requiredLibraries.set(listOf("libapproval_exchange.so"))
    }
}

val lifecycleVersion = libs.versions.androidx.lifecycle.get()
val navigationEventVersion = libs.versions.androidx.navigationevent.get()

configurations.configureEach {
    resolutionStrategy.eachDependency {
        val verified =
            when (requested.group) {
                "androidx.lifecycle" -> lifecycleVersion
                "androidx.navigationevent" -> navigationEventVersion
                else -> return@eachDependency
            }
        useVersion(verified)
        because("Resolve the same AndroidX family versions as :app before fetching module metadata")
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation("${libs.jna.get()}@aar")
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
}
