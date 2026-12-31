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
    androidResources {
        generateLocaleConfig = true
        localeFilters +=
            listOf(
                "ar",
                "cs",
                "da",
                "de",
                "el",
                "en",
                "fi",
                "fr",
                "hi",
                "hu",
                "in",
                "it",
                "iw",
                "ja",
                "ka",
                "ko",
                "ms",
                "nb",
                "nl",
                "pl",
                "pt-rBR",
                "ro",
                "ru",
                "sv",
                "th",
                "tr",
                "uk",
                "vi",
                "zh-rCN",
                "zh-rTW",
                "b+es+419",
            )
    }
    packaging.jniLibs.excludes += "**/libpact_ffi.so"
}

kotlin { explicitApi() }

androidComponents.beforeVariants { it.enable = it.buildType == "debug" }

val root = rootProject.layout.projectDirectory.dir("../..")

abstract class CopyCoreSources : Sync() {
    @get:OutputDirectory abstract val sources: DirectoryProperty
}

val copyCoreSources =
    tasks.register<CopyCoreSources>("copyCoreSources") {
        val ffi = "dev/po4yka/pact/core/ffi"
        val platform = "dev/po4yka/pact/core/platform"
        from(root.dir("apps/android/core/ffi/src/main/kotlin/$ffi")) {
            include(
                listOf(
                        "PactCoreException",
                        "SecureStorage",
                        "SecureStorageBridge",
                        "SlotTransfer",
                        "VaultCapacity",
                        "VaultJournal",
                        "VaultSession",
                    )
                    .map { "$it.kt" },
            )
            into(ffi)
        }
        from(root.dir("apps/android/core/platform/src/main/kotlin/$platform")) {
            include("*.kt")
            exclude(
                "ApprovalKeyStore.kt",
                "BiometricKeyStore.kt",
                "DeviceRequestStore.kt",
                "RequestJournal.kt",
            )
            into(platform)
        }
        sources.set(layout.buildDirectory.dir("generated/coreSources"))
        into(sources)
    }

androidComponents.onVariants { variant ->
    variant.sources.kotlin?.addGeneratedSourceDirectory(
        copyCoreSources,
        CopyCoreSources::sources,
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
    implementation(project(":exchange:bindings"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.coroutines.android)
    implementation("${libs.jna.get()}@aar")
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
}
