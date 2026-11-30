// SPDX-License-Identifier: MPL-2.0

plugins {
    `kotlin-dsl`
}

dependencies {
    // The root build applies these plugins with `apply false`, so the
    // convention plugins need them only at compile time.
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.kotlin.compose.gradle.plugin)
    compileOnly(libs.kotlin.serialization.gradle.plugin)
    compileOnly(libs.ksp.gradle.plugin)
    compileOnly(libs.hilt.gradle.plugin)
    compileOnly(libs.roborazzi.gradle.plugin)

    testImplementation(libs.junit)
}
