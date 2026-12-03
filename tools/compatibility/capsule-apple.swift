// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation

// This program reads only the public Go test fixture. It has no product keys.
struct Fixture: Decodable {
    let capsule: Data
    let plaintext: Data
    let seed: Data
    let pk: Data
    let infoInput: Data
    let aad: Data
}

enum CheckFailure: Error {
    case fields, publicKey, plaintext, tag
}

func exchange(_ input: Fixture) throws -> Data {
    let key = try XWingMLKEM768X25519.PrivateKey(seedRepresentation: input.seed, publicKey: nil)
    guard key.publicKey.rawRepresentation == input.pk else { throw CheckFailure.publicKey }

    let aad = Data([0xa4, 0, 1, 1, 2, 2, 0x58, 32]) + Data(repeating: 0x11, count: 32)
        + Data([3, 0x58, 32]) + Data(repeating: 0x22, count: 32)
    let preimage = Data([0x84, 0x6b]) + Data("Pact/HPKE/1".utf8) + Data([2, 0x58, 64])
        + Data(repeating: 0x33, count: 64) + Data([7])
    guard aad == input.aad, preimage == input.infoInput else { throw CheckFailure.fields }
    let info = Data(SHA512.hash(data: preimage))

    // Verify the exact framing of this one example before slicing it.
    let prefix = Data([0xa3, 0]) + aad + Data([1, 0x59, 0x04, 0x60])
    let encEnd = prefix.count + 1120
    let ctLength = input.plaintext.count + 16
    guard ctLength >= 256, ctLength <= 65535 else { throw CheckFailure.fields }
    let ctPrefix = Data([2, 0x59, UInt8(ctLength >> 8), UInt8(truncatingIfNeeded: ctLength)])
    guard input.capsule.count == encEnd + ctPrefix.count + ctLength,
          input.capsule.starts(with: prefix),
          input.capsule[encEnd...].starts(with: ctPrefix) else { throw CheckFailure.fields }

    let suite = HPKE.Ciphersuite.XWingMLKEM768X25519_SHA256_AES_GCM_256
    let enc = input.capsule[prefix.count..<encEnd]
    let ct = input.capsule.suffix(ctLength)
    var recipient = try HPKE.Recipient(privateKey: key, ciphersuite: suite, info: info, encapsulatedKey: enc)
    let message = try recipient.open(ct, authenticating: aad)
    guard message == input.plaintext else { throw CheckFailure.plaintext }
    var wrong = try HPKE.Recipient(privateKey: key, ciphersuite: suite, info: info, encapsulatedKey: enc)
    do {
        _ = try wrong.open(ct, authenticating: aad + Data([0]))
        throw CheckFailure.tag
    } catch CryptoKitError.authenticationFailure {
        // Recipient setup succeeded. Open rejected the authenticated data.
    }

    var sender = try HPKE.Sender(recipientKey: key.publicKey, ciphersuite: suite, info: info)
    let result = try sender.seal(message, authenticating: aad)
    return prefix + sender.encapsulatedKey + ctPrefix + result
}

let input = try JSONDecoder().decode(Fixture.self, from: FileHandle.standardInput.readDataToEndOfFile())
try FileHandle.standardOutput.write(contentsOf: exchange(input))
