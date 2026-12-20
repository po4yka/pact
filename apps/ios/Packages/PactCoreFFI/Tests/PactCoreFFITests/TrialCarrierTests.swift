// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    import Foundation
    import PactCoreFFI
    import PactTrialBindings
    import Testing

    struct TrialCarrierTests {
        @Test func checkFileFraming() throws {
            #expect(throws: TrialError.Rejected) { try TrialTransfer(file: Data()) }
            if let path = ProcessInfo.processInfo.environment["PACT_TEST_FILE"] {
                let file = URL(filePath: path)
                let input = try Data(contentsOf: file)
                let transfer = try TrialTransfer(file: input)
                #expect(!transfer.revocation)
                #expect(throws: TrialError.Rejected) {
                    try TrialTransfer(file: input.dropLast())
                }
                let encoded = try TrialTransfer.file(
                    transfer.packet,
                    revocation: transfer.revocation
                )
                #expect(input == encoded)
                try encoded.write(
                    to: file.appendingPathExtension("ios"),
                    options: .withoutOverwriting
                )
            }
        }
    }
#endif
