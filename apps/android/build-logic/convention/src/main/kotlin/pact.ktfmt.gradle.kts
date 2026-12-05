// SPDX-License-Identifier: MPL-2.0

import com.ncorti.ktfmt.gradle.KtfmtExtension
import com.ncorti.ktfmt.gradle.tasks.KtfmtBaseTask

if (providers.gradleProperty("pact.ktfmt").map(String::toBoolean).getOrElse(false)) {
    pluginManager.apply("com.ncorti.ktfmt.gradle")
    extensions.configure<KtfmtExtension> { kotlinLangStyle() }
    dependencies { "ktfmt"(pactLibrary("ktfmt")) }
    tasks.withType<KtfmtBaseTask>().configureEach {
        exclude("dev/po4yka/pact/core/ffi/generated/**")
    }
}
