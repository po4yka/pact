// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactDesign

/// Resolve strings in the feature bundle, including in standalone previews and tests.
nonisolated func vaultText(_ value: String.LocalizationValue) -> LocalizedStringResource {
    inLatinDigits(LocalizedStringResource(value, bundle: .atURL(Bundle.module.bundleURL)))
}
