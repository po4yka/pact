// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.Lint
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/** The ABIs that the application ships (crates/README.md, tools/packaging). */
val pactAbis: List<String> = listOf("arm64-v8a", "x86_64")

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun Project.pactVersion(alias: String): String =
    libs
        .findVersion(alias)
        .orElseThrow { error("No version '$alias' in the catalog") }
        .requiredVersion

/**
 * Applies the advisory detekt check (docs/STATIC-ANALYSIS.md §4.5) when the Gradle property
 * `pact.detekt=true` is set. The plugin `pact.detekt` exists only in such a build.
 */
internal fun Project.applyPactDetektOnRequest() {
    if (providers.gradleProperty("pact.detekt").map(String::toBoolean).getOrElse(false)) {
        pluginManager.apply("pact.detekt")
    }
}

internal fun Project.pactLibrary(alias: String): Provider<MinimalExternalModuleDependency> =
    libs.findLibrary(alias).orElseThrow { error("No library '$alias' in the catalog") }

internal val Project.pactJavaVersion: JavaVersion
    get() = JavaVersion.toVersion(pactVersion("jvm-target"))

internal val Project.pactJvmTarget: JvmTarget
    get() = JvmTarget.fromTarget(pactVersion("jvm-target"))

/** The settings that each Android module of Pact has (docs/PLATFORM-STACK.md §3.1, §3.2). */
internal fun Project.configurePactAndroid(android: CommonExtension) {
    android.compileSdk = pactVersion("android-compileSdk").toInt()
    android.compileSdkMinor = pactVersion("android-compileSdkMinor").toInt()
    android.ndkVersion = pactVersion("android-ndk")
    android.compileOptions.sourceCompatibility = pactJavaVersion
    android.compileOptions.targetCompatibility = pactJavaVersion
    android.testOptions.unitTests.isIncludeAndroidResources = true
    configurePactLint(android.lint)
}

/**
 * Android Lint (docs/STATIC-ANALYSIS.md §4.3). There is no baseline file. AGP 9.5 always writes the
 * SARIF report, so the build does not set `sarifReport`.
 */
internal fun Project.configurePactLint(lint: Lint) {
    lint.warningsAsErrors = true
    lint.abortOnError = true
    lint.checkAllWarnings = true
    lint.checkReleaseBuilds = true
    lint.lintConfig = rootProject.layout.projectDirectory.file("lint.xml").asFile
}

/**
 * The Kotlin compiler options of each module (docs/STATIC-ANALYSIS.md §4.2). The `:core:*` modules
 * also use the explicit API mode. [UNIFFI_BINDINGS_MODULE] and [EXCHANGE_BINDINGS_MODULE] hold only
 * generated UniFFI files, so they have neither the extra warnings nor the explicit API mode.
 */
internal fun Project.configurePactKotlin(kotlin: KotlinAndroidProjectExtension) {
    val generated = path == UNIFFI_BINDINGS_MODULE || path == EXCHANGE_BINDINGS_MODULE
    kotlin.compilerOptions {
        jvmTarget.set(pactJvmTarget)
        allWarningsAsErrors.set(true)
        extraWarnings.set(!generated)
    }
    if (!generated && path.startsWith(":core:")) kotlin.explicitApi()
}

/** The module that holds the generated UniFFI Kotlin file and the native libraries. */
internal const val UNIFFI_BINDINGS_MODULE: String = ":core:ffi:bindings"

/** The module that holds the generated UniFFI Kotlin files of the Stage B exchange application. */
internal const val EXCHANGE_BINDINGS_MODULE: String = ":exchange:bindings"

/**
 * The release-like, profileable build type of `:app` that the Macrobenchmark module `:benchmark`
 * tests (docs/PERFORMANCE.md).
 */
internal const val BENCHMARK_BUILD_TYPE: String = "benchmark"
