// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactRequests

    enum TrialCloudAlerts {
        static func install() {
            guard
                Bundle.main.object(forInfoDictionaryKey: "PactTrialEntitlements") as? String
                    == "Trial-Cloud.entitlements"
            else { return }
            let item = DeviceItem(account: "cloud-alerts-v1")
            CloudAlerts.install(
                read: { try item.read() },
                write: { data in
                    if try item.read() == nil {
                        try item.add(data)
                    } else {
                        try item.replace(data)
                    }
                }
            )
        }
    }
#endif
