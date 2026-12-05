// SPDX-License-Identifier: MPL-2.0

import com.android.build.api.dsl.CommonExtension

plugins { id("org.jetbrains.kotlin.plugin.compose") }

the<CommonExtension>().buildFeatures.compose = true

dependencies {
    "implementation"(platform(pactLibrary("compose-bom")))
    "implementation"(pactLibrary("compose-ui"))
    "implementation"(pactLibrary("compose-material3"))
    "implementation"(pactLibrary("compose-ui-tooling-preview"))
    "debugImplementation"(platform(pactLibrary("compose-bom")))
    "debugImplementation"(pactLibrary("compose-ui-tooling"))
    "lintChecks"(pactLibrary("compose-lint-checks"))
}
