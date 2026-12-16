// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import PactCoreFFI
import Security
import Testing

@testable import Stage

/// Recreates the Rust controller and SQLite connection with the same device-bound test keys.
private nonisolated struct AdmissionDevice {
    let vault: URL
    let signer: TestSigner
    let slots = TestSlots()

    init(_ folder: URL) throws {
        vault = folder.appending(path: "vault")
        signer = try TestSigner()
        try FileManager.default.createDirectory(at: vault, withIntermediateDirectories: true)
    }

    func open() throws -> Exchange {
        let journal = vault.deletingLastPathComponent().appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: journal, withIntermediateDirectories: true)
        return try Exchange(
            native: signer,
            directory: journal.path,
            vault: trialVault(vault, slots: slots).trialController,
            language: .english
        )
    }
}

nonisolated struct AdmissionTests {
    @Test
    func deviceOnlyKeyHandleAccessChecksTheStoredACL() throws {
        let policy = kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
        let presenceACL = SecAccessControlCreateWithFlags(nil, policy, .userPresence, nil)
        let weakACL = SecAccessControlCreateWithFlags(nil, policy, [], nil)
        let presence = try #require(presenceACL)
        let weak = try #require(weakACL)
        let reference = Data([42])
        let attributes: [CFString: Any] = [
            kSecAttrService: "dev.po4yka.pact.exchange.admission.handles",
            kSecAttrAccount: "admission-signers-v1",
            kSecAttrSynchronizable: false,
            kSecAttrAccessible: policy,
            kSecAttrAccessControl: presence,
            kSecValuePersistentRef: reference,
        ]
        #expect(try AdmissionKeys.checkedReference(in: attributes) == reference)
        let invalid: [CFString: Any] = [
            kSecAttrAccessControl: weak,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlock,
            kSecAttrSynchronizable: true,
            kSecAttrService: "some-other-trial",
            kSecValuePersistentRef: Data(),
        ]
        for (key, value) in invalid {
            var changed = attributes
            changed[key] = value
            #expect(throws: ExchangeError.Storage) {
                try AdmissionKeys.checkedReference(in: changed)
            }
        }
    }

    @Test
    func restoredSetupExportsExactlyTheSavedCapsule() throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let d1 = try AdmissionDevice(folder.appending(path: "broker"))
        let carol = try AdmissionDevice(folder.appending(path: "contact"))
        let peer = try carol.open()
        defer { peer.lock() }
        _ = try peer.admissionStart(role: .contact)

        let saved: Data
        do {
            let first = try d1.open()
            defer { first.lock() }
            _ = try first.admissionStart(role: .broker)
            let brokerCard = try first.admissionPacket()
            let contactCard = try peer.admissionPacket()
            try first.admissionHandoff(packet: brokerCard)
            try peer.admissionHandoff(packet: contactCard)
            let brokerView = try first.admissionSubmit(action: .readCard, input: contactCard)
            let contactView = try peer.admissionSubmit(action: .readCard, input: brokerCard)
            let code = try #require(brokerView.fingerprint)
            #expect(!code.isEmpty && code == contactView.fingerprint)
            let setup = try first.admissionSubmit(action: .confirmPeer, input: Data())
            #expect(setup.hasPacket)
            saved = try first.admissionPacket()
            try first.admissionHandoff(packet: saved)
        }

        let restored = try d1.open()
        defer { restored.lock() }
        let view = try restored.admissionResume()
        #expect(view.role == .broker && view.hasPacket)
        #expect(try restored.admissionPacket() == saved)
        try restored.admissionHandoff(packet: saved)
        var changed = saved
        changed[changed.startIndex] ^= 1
        #expect(throws: ExchangeError.Stale) { try restored.admissionHandoff(packet: changed) }
        try restored.admissionCancel()

        let closed = try d1.open()
        defer { closed.lock() }
        #expect(throws: ExchangeError.Stale) { try closed.admissionResume() }
    }

    @Test(arguments: [AdmissionAction.verify, .decline])
    func brokeredAdmissionContinuesDirectlyAfterBrokerRestarts(decision: AdmissionAction) throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let brokerKeys = try AdmissionDevice(folder.appending(path: "d1"))
        var broker = try brokerKeys.open()
        let second = try AdmissionDevice(folder.appending(path: "d2")).open()
        let contact = try AdmissionDevice(folder.appending(path: "carol")).open()
        defer {
            broker.lock()
            second.lock()
            contact.lock()
        }
        _ = try broker.admissionStart(role: .broker)
        _ = try second.admissionStart(role: .device)
        _ = try contact.admissionStart(role: .contact)
        try pair(broker, contact)
        try pair(broker, second)
        _ = try deliver(second, to: broker)
        _ = try broker.admissionSubmit(action: .admit, input: Data())
        _ = try deliver(broker, to: contact)
        _ = try contact.admissionSubmit(action: .consent, input: Data())
        _ = try deliver(contact, to: broker)
        _ = try deliver(broker, to: second)
        let submittedOffer = try packet(second)
        _ = try broker.admissionSubmit(action: .receive, input: submittedOffer)
        let introduction = try packet(broker)
        broker.lock()
        broker = try brokerKeys.open()
        _ = try broker.admissionResume()
        _ = try broker.admissionSubmit(action: .retry, input: submittedOffer)
        #expect(try packet(broker) == introduction)
        _ = try deliver(broker, to: contact)
        _ = try deliver(contact, to: second)
        try confirmDirectly(second, contact)
        let waiting = try second.admissionSubmit(action: .verify, input: Data())
        #expect(waiting.actions.contains(.resend))
        #expect(!waiting.actions.contains(.verify))
        let saved = try packet(second)
        _ = try second.admissionSubmit(action: .resend, input: Data())
        #expect(try packet(second) == saved)
        let review = try deliver(second, to: contact)
        #expect(review.actions.contains(.verify))
        #expect(review.actions.contains(.decline))
        let expiry = try #require(review.deadlineSeconds)
        #expect(expiry == waiting.deadlineSeconds)
        _ = try contact.admissionSubmit(action: decision, input: Data())
        let result = try deliver(contact, to: second)
        #expect(result.step.contains(decision == .verify ? "confirmed" : "declined"))
        #expect(!result.actions.contains(.verify) && !result.actions.contains(.receive))
    }

    private func pair(_ a: Exchange, _ b: Exchange) throws {
        for (receive, confirm) in [
            (AdmissionAction.readCard, AdmissionAction.confirmPeer), (.readSetup, .confirmLink),
        ] {
            let aPacket = try packet(a)
            let bPacket = try packet(b)
            let aView = try a.admissionSubmit(action: receive, input: bPacket)
            let bView = try b.admissionSubmit(action: receive, input: aPacket)
            let code = try #require(aView.fingerprint)
            #expect(!code.isEmpty && bView.fingerprint == code)
            _ = try a.admissionSubmit(action: confirm, input: Data())
            _ = try b.admissionSubmit(action: confirm, input: Data())
        }
    }

    private func confirmDirectly(_ device: Exchange, _ contact: Exchange) throws {
        _ = try device.admissionSubmit(action: .challenge, input: Data())
        _ = try contact.admissionSubmit(action: .challenge, input: Data())
        let first = try packet(device)
        let second = try packet(contact)
        _ = try device.admissionSubmit(action: .receive, input: second)
        _ = try contact.admissionSubmit(action: .receive, input: first)
        let deviceAck = try packet(device)
        let contactAck = try packet(contact)
        _ = try device.admissionSubmit(action: .receive, input: contactAck)
        _ = try contact.admissionSubmit(action: .receive, input: deviceAck)
    }

    private func packet(_ device: Exchange) throws -> Data {
        let bytes = try device.admissionPacket()
        try device.admissionHandoff(packet: bytes)
        return bytes
    }

    private func deliver(_ sender: Exchange, to recipient: Exchange) throws -> AdmissionView {
        try recipient.admissionSubmit(action: .receive, input: packet(sender))
    }
}
