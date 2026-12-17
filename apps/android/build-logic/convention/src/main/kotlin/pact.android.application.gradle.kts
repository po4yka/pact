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

    packaging { jniLibs { useLegacyPackaging = false } }
}

configurePactKotlin(extensions.getByType<KotlinAndroidProjectExtension>())

extensions.configure<ApplicationAndroidComponentsExtension> {
    project.checkConnectedTests(sdkComponents.adb)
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
        tasks.matching { it.name == "package$variantName" }.configureEach { finalizedBy(verify) }
        tasks.matching { it.name == "assemble$variantName" }.configureEach { dependsOn(verify) }
        val verifyBundle =
            tasks.register<VerifyBundlePageAlignmentTask>(
                "verify${variantName}BundlePageAlignment",
            ) {
                group = "verification"
                description =
                    "Checks the 16 KB alignment of each native library in the APKs of the bundle."
                bundle.set(variant.artifacts.get(SingleArtifact.BUNDLE))
                aapt2.set(sdkComponents.aapt2.flatMap { it.executable })
                bundletoolVersion.set(project.pactVersion("bundletool"))
                requiredAbis.set(pactAbis)
                requiredLibraries.set(listOf("libpact_ffi.so"))
                report.set(
                    layout.buildDirectory.file("reports/page-alignment/${variant.name}-bundle.txt"),
                )
            }
        tasks
            .matching { it.name == "bundle$variantName" }
            .configureEach { finalizedBy(verifyBundle) }

        val verifyMemtag =
            tasks.register<VerifyMemtagModeTask>("verify${variantName}MemtagMode") {
                group = "verification"
                description = "Checks android:memtagMode in the merged manifest."
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                requiredMode.set("sync")
                report.set(layout.buildDirectory.file("reports/memtag-mode/${variant.name}.txt"))
            }
        val verifyExported =
            tasks.register<VerifyExportedActivitiesTask>("verify${variantName}ExportedActivities") {
                group = "verification"
                description = "Checks that the merged manifest has exactly one exported activity."
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                report.set(
                    layout.buildDirectory.file("reports/exported-activities/${variant.name}.txt"),
                )
            }
        val verifyPermissions =
            tasks.register<VerifyForbiddenPermissionsTask>(
                "verify${variantName}ForbiddenPermissions",
            ) {
                group = "verification"
                description = "Checks that the merged manifest has no INTERNET permission."
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                report.set(
                    layout.buildDirectory.file("reports/forbidden-permissions/${variant.name}.txt"),
                )
            }
        val manifestConsumers =
            setOf("package$variantName", "bundle$variantName", "assemble$variantName")
        tasks
            .matching { it.name in manifestConsumers }
            .configureEach { dependsOn(verifyMemtag, verifyExported, verifyPermissions) }
    }
}
