// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The Duo sidebar can publish a button label without its identifier after a display change.
nonisolated enum AppTab: String, CaseIterable {
    case vault, requests, contacts, settings

    var labels: [String] {
        switch self {
        case .vault: ["Vault", "Хранилище"]
        case .requests: ["Requests", "Examples", "Запросы", "Примеры"]
        case .contacts:
            [
                "Contacts", "Codes", "Контакты", "Коды", "Koodit", "Kódok", "Codici", "კოდები",
                "Coduri", "الرموز", "Kode",
            ]
        case .settings: ["Settings", "Настройки"]
        }
    }
}

extension XCUIApplication {
    @MainActor
    func tab(_ tab: AppTab) -> XCUIElement {
        buttons.matching(
            NSPredicate(
                format: "identifier == %@ OR label IN %@",
                "tab.\(tab.rawValue)",
                tab.labels
            )
        ).firstMatch
    }
}
