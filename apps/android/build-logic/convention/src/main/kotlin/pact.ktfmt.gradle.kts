// SPDX-License-Identifier: MPL-2.0

// ktfmt with the Kotlin language style (docs/PLATFORM-STACK.md §3.11). The generated UniFFI
// bindings are not formatted: the generator owns them.

// The JVM attribute rules, for a project that has no Java or Android plugin.
plugins { `jvm-ecosystem` }

val ktfmt: Configuration =
    configurations.create("ktfmt") {
        isCanBeConsumed = false
        isCanBeResolved = true
        // ktfmt has a variant with its dependencies inside one JAR. The build uses the variant
        // with ordinary dependencies, so each artifact is in the dependency verification.
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
            attribute(
                LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                objects.named(LibraryElements.JAR),
            )
            attribute(
                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(TargetJvmEnvironment.STANDARD_JVM),
            )
        }
    }

dependencies { add(ktfmt.name, pactLibrary("ktfmt")) }

val kotlinSources: FileTree =
    fileTree(projectDir) {
        include("src/**/*.kt", "*.gradle.kts")
        if (project == rootProject) {
            include("build-logic/*.gradle.kts", "build-logic/convention/*.gradle.kts")
            include("build-logic/convention/src/**/*.kt", "build-logic/convention/src/**/*.kts")
        }
        exclude("**/generated/**", "**/build/**")
    }

fun JavaExec.configureKtfmt(vararg options: String) {
    group = "formatting"
    classpath = ktfmt
    mainClass.set("com.facebook.ktfmt.cli.Main")
    inputs
        .files(kotlinSources)
        .withPropertyName("sources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    val sources: FileCollection = kotlinSources
    argumentProviders.add(
        CommandLineArgumentProvider { options.toList() + sources.files.map(File::getPath).sorted() }
    )
    onlyIf("the project has Kotlin sources") { !sources.isEmpty }
}

tasks.register<JavaExec>("ktfmtFormat") {
    description = "Formats the Kotlin sources of this project."
    configureKtfmt("--kotlinlang-style")
}

val ktfmtCheck =
    tasks.register<JavaExec>("ktfmtCheck") {
        description = "Fails if a Kotlin source of this project is not formatted."
        configureKtfmt("--kotlinlang-style", "--dry-run", "--set-exit-if-changed")
    }

pluginManager.withPlugin("base") { tasks.named("check") { dependsOn(ktfmtCheck) } }
