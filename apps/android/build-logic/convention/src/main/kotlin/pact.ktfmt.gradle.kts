// SPDX-License-Identifier: MPL-2.0

import com.ncorti.ktfmt.gradle.KtfmtExtension
import com.ncorti.ktfmt.gradle.tasks.KtfmtBaseTask

// ktfmt with the Kotlin language style (docs/STATIC-ANALYSIS.md §4.4). The ktfmt Gradle plugin
// 0.29.0 calls a deprecated Gradle API, which fails a build with `--warning-mode=fail`. The
// plugin is therefore applied only with the Gradle property `pact.ktfmt=true`, as detekt is
// (§4.5). It then adds the tasks `ktfmtCheck` and `ktfmtFormat`. The generated UniFFI bindings are
// not formatted: the generator owns them.
if (providers.gradleProperty("pact.ktfmt").map(String::toBoolean).getOrElse(false)) {
    pluginManager.apply("com.ncorti.ktfmt.gradle")
    extensions.configure<KtfmtExtension> { kotlinLangStyle() }
    dependencies { "ktfmt"(pactLibrary("ktfmt")) }
    tasks.withType<KtfmtBaseTask>().configureEach {
        exclude("dev/po4yka/pact/core/ffi/generated/**")
    }
}
