// SPDX-License-Identifier: MPL-2.0

// The module rules of docs/PLATFORM-STACK.md §3.7 (docs/STATIC-ANALYSIS.md §4.6):
// - a `:feature:*` module depends only on `:core:*` modules;
// - only `:core:ffi` contains native libraries and the generated UniFFI bindings.
// `check` depends on the task, so a violation fails the build.

val modulePathOfProject: String = path

// Each configuration counts, also the variant and test configurations such as
// `debugImplementation` and `testImplementation`.
val projectDependencies: Provider<List<String>> = provider {
    configurations
        .flatMap { configuration ->
            configuration.dependencies.withType<ProjectDependency>().map { it.path }
        }
        .distinct()
        .sorted()
}

val checkModuleRules =
    tasks.register<CheckModuleRulesTask>("checkModuleRules") {
        group = "verification"
        description = "Checks the module rules of docs/PLATFORM-STACK.md §3.7."
        modulePath.set(modulePathOfProject)
        dependencyPaths.set(projectDependencies)
        sources.from(
            fileTree("src") {
                include("**/*.so", "**/*.kt")
                exclude("**/build/**")
            },
        )
        report.set(layout.buildDirectory.file("reports/module-rules.txt"))
    }

pluginManager.withPlugin("base") { tasks.named("check") { dependsOn(checkModuleRules) } }
