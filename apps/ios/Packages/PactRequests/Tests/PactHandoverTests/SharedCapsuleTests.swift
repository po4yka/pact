// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactHandover
import Testing

@Suite("Capsule from the share extension")
struct SharedCapsuleTests {
    private let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID()).pact")

    @Test("The file has the capsule and no other text of the message")
    func keepsOnlyTheCapsule() throws {
        defer { try? FileManager.default.removeItem(at: file) }
        let capsule = Data((0..<200).map { UInt8($0) })
        let text = "Private words\n\n\(CapsuleText.encode(capsule))\nMore words"
        #expect(try SharedCapsule.save(text, to: file))
        #expect(try Data(contentsOf: file) == capsule)
        let values = try file.resourceValues(forKeys: [.isExcludedFromBackupKey])
        #expect(values.isExcludedFromBackup == true)
    }

    @Test("A new capsule replaces the old one")
    func replaces() throws {
        defer { try? FileManager.default.removeItem(at: file) }
        #expect(try SharedCapsule.save(CapsuleText.encode(Data([1])), to: file))
        #expect(try SharedCapsule.save(CapsuleText.encode(Data([2])), to: file))
        #expect(try Data(contentsOf: file) == Data([2]))
    }

    @Test(
        "A text without exactly one capsule writes nothing",
        arguments: ["", "Hello", "pact1:", "pact1:AQ pact1:Ag", "pact1:A!"]
    )
    func refuses(text: String) throws {
        #expect(try !SharedCapsule.save(text, to: file))
        #expect(!FileManager.default.fileExists(atPath: file.path()))
    }

    @Test("A capsule that Pact cannot read writes nothing")
    func refusesALongCapsule() throws {
        let text = CapsuleText.encode(Data(count: SharedCapsule.maximumLength + 1))
        #expect(text.utf16.count <= CapsuleText.maximumLength)
        #expect(try !SharedCapsule.save(text, to: file))
        #expect(!FileManager.default.fileExists(atPath: file.path()))
    }
}
