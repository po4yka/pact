// SPDX-License-Identifier: MPL-2.0

val modulePathOfProject: String = path

val projectDependencies: Provider<List<String>> = provider {
    configurations
        .flatMap { configuration ->
            configuration.dependencies.withType<ProjectDependency>().map { it.path }
        }
        .distinct()
        .sorted()
}

val exportedProjectDependencies: Provider<List<String>> = provider {
    configurations
        .filter { it.name == "api" || it.name.endsWith("Api") }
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
        exportedDependencyPaths.set(exportedProjectDependencies)
        sources.from(
            fileTree("src") {
                include("**/*.so", "**/*.kt")
                exclude("**/build/**")
            },
        )
        report.set(layout.buildDirectory.file("reports/module-rules.txt"))
    }

pluginManager.withPlugin("base") { tasks.named("check") { dependsOn(checkModuleRules) } }
