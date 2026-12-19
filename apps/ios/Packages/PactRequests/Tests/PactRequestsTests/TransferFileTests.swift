// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import Testing

    @testable import PactRequests

    @Suite struct TransferFileTests {
        @Test(arguments: [TransferType.capsule, .device, .archive])
        func exactLimitAndUntrustedSources(type: TransferType) throws {
            let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
            try FileManager.default.createDirectory(at: root, withIntermediateDirectories: false)
            defer { try? FileManager.default.removeItem(at: root) }
            let url = root.appending(path: "payload." + type.rawValue)
            try Data().write(to: url)
            #expect(throws: (any Error).self) { try type.read(url) }
            let exact = Data(repeating: 3, count: type.limit)
            try exact.write(to: url)
            let result = try type.read(url)
            #expect(result == exact)
            let link = root.appending(path: "link." + type.rawValue)
            try FileManager.default.createSymbolicLink(at: link, withDestinationURL: url)
            #expect(throws: (any Error).self) { try type.read(link) }
            try (exact + Data([0])).write(to: url)
            #expect(throws: (any Error).self) { try type.read(url) }
        }

        @Test func rejectedDeviceFilesKeepTheirGuidanceAfterTheJournalCloses() {
            let id = Data(repeating: 1, count: 32)
            let file = Data([0])
            let imports: [(PortableAction, DeviceFileFailure)] = [
                (.previewIntroduction(id, file), .introduction),
                (.advanceIntroduction(id, file), .introduction),
                (.advanceRotation(id, file), .rotation),
                (.inspectReport(id, file), .circle),
                (.applyReport(id, id, file), .circle),
            ]
            for (action, expected) in imports {
                #expect(action.failureMessage(for: TrialFailure.rejected) == expected.message)
                for error in [ApprovalError.outcomeUnknown, .cancelled, .internalFailure] {
                    #expect(action.failureMessage(for: error) == error.journalMessage)
                }
            }
        }

        @Test func wrongExtensionAndRemoteFilesAreRejected() throws {
            let remote = try #require(URL(string: "https://example.invalid/data.pact"))
            #expect(throws: (any Error).self) { try TransferType.capsule.read(remote) }
            let archive = FileManager.default.temporaryDirectory.appending(path: "Pact.pactarchive")
            #expect(throws: (any Error).self) { try TransferType.capsule.read(archive) }
        }
    }
#endif
