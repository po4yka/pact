// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
    id("com.android.application")
    id("pact.ktfmt")
    id("pact.module-rules")
}

applyPactDetektOnRequest()

extensions.configure<ApplicationExtension> {
    configurePactAndroid(this)
    lint.checkDependencies = true

    defaultConfig {
        minSdk = pactVersion("android-minSdk").toInt()
        targetSdk = pactVersion("android-targetSdk").toInt()
        ndk { abiFilters += pactAbis }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // The native libraries stay uncompressed and page-aligned in the APK.
    packaging { jniLibs { useLegacyPackaging = false } }
}

configurePactKotlin(extensions.getByType<KotlinAndroidProjectExtension>())

// Each variant checks the 16 KB alignment of each `.so` file in its APK, including the files
// of JNA (docs/PLATFORM-STACK.md §3.2, docs/ARCHITECTURE.md §14.11).
extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar(Char::uppercaseChar)
        val verify =
            tasks.register<VerifyPageAlignmentTask>("verify${variantName}PageAlignment") {
                group = "verification"
                description = "Checks the 16 KB alignment of each native library in the APK."
                apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
                requiredAbis.set(pactAbis)
                requiredLibraries.set(listOf("libpact_ffi.so"))
                report.set(layout.buildDirectory.file("reports/page-alignment/${variant.name}.txt"))
            }
        // The check runs after each task that packages the APK, so `assemble` and `install`
        // cannot skip it. An Android App Bundle is not checked yet.
        tasks.matching { it.name == "package$variantName" }.configureEach { finalizedBy(verify) }
        tasks.matching { it.name == "assemble$variantName" }.configureEach { dependsOn(verify) }

        // Each variant uses MTE in the `sync` mode (docs/ARCHITECTURE.md §14.10). The check
        // reads the merged manifest, so it also sees a source set or a library manifest. The
        // APK, the App Bundle, and `install<Variant>` (through `package<Variant>`) depend on it.
        val verifyMemtag =
            tasks.register<VerifyMemtagModeTask>("verify${variantName}MemtagMode") {
                group = "verification"
                description = "Checks android:memtagMode in the merged manifest."
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                requiredMode.set("sync")
                report.set(layout.buildDirectory.file("reports/memtag-mode/${variant.name}.txt"))
            }
        // The application has one exported activity, the one with the screen protection of its
        // window (docs/ARCHITECTURE.md §14.9). A library manifest MUST NOT add a second one.
        val verifyExported =
            tasks.register<VerifyExportedActivitiesTask>("verify${variantName}ExportedActivities") {
                group = "verification"
                description = "Checks that the merged manifest has exactly one exported activity."
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                report.set(
                    layout.buildDirectory.file("reports/exported-activities/${variant.name}.txt"),
                )
            }
        val manifestConsumers =
            setOf("package$variantName", "bundle$variantName", "assemble$variantName")
        tasks
            .matching { it.name in manifestConsumers }
            .configureEach { dependsOn(verifyMemtag, verifyExported) }
    }
}
