// SPDX-License-Identifier: MPL-2.0

import CoreGraphics
import CoreImage
import Foundation
import Testing

@testable import PactRequests

/// The QR image of the pairing with the shared vectors of the core
/// (`crates/pact-trial/vectors/trial_qr_offer_parts.json`): each part goes
/// through `CIQRCodeGenerator` and the image of the app, then the barcode
/// detector of CoreImage reads it back. The Android application reads the same
/// file with its own QR image and scanner. The live camera is not in the
/// test: the simulator has none.
struct PairingQrImageTests {
    @MainActor @Test func aDivisionKeepsTheWholeCodeOnOnePanel() {
        let bounds = CGRect(x: 0, y: 0, width: 900, height: 360)
        let vertical = CGRect(x: 450, y: 0, width: 0, height: 360)
        let horizontal = CGRect(x: 0, y: 108, width: 900, height: 12)
        #expect(PairingQrImage.pane(in: bounds, avoiding: vertical).maxX == 450)
        #expect(PairingQrImage.pane(in: bounds, avoiding: horizontal).minY == 120)
        #expect(PairingQrImage.pane(in: bounds, avoiding: .zero) == bounds)
        let edge = CGRect(x: -5, y: 0, width: 15, height: 360)
        #expect(PairingQrImage.pane(in: bounds, avoiding: edge).minX == 10)
        let outside = CGRect(x: 450, y: 500, width: 0, height: 360)
        #expect(PairingQrImage.pane(in: bounds, avoiding: outside) == bounds)
        let lower = CGRect(x: 0, y: 350, width: 900, height: 20)
        #expect(PairingQrImage.pane(in: bounds, avoiding: lower).maxY == 350)
    }

    private struct Vectors: Decodable {
        let kind: String
        let parts: [String]
    }

    private static func vectors() throws -> Vectors {
        let file = URL(filePath: #filePath)
            .deletingLastPathComponent()
            .appending(
                path: "../../../../../../crates/pact-trial/vectors/trial_qr_offer_parts.json"
            )
            .standardized
        return try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: file))
    }

    @Test func eachVectorPartReadsBackFromTheImage() throws {
        let vectors = try Self.vectors()
        #expect(vectors.kind == "offer")
        #expect(!vectors.parts.isEmpty)
        for part in vectors.parts {
            let matrix = try #require(QrMatrix.make(part))
            let image = try #require(matrix.image(moduleScale: 6))
            let detector = try #require(
                CIDetector(
                    ofType: CIDetectorTypeQRCode,
                    context: nil,
                    options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]
                )
            )
            let found = detector.features(in: CIImage(cgImage: image))
                .compactMap { ($0 as? CIQRCodeFeature)?.messageString }
            #expect(found == [part])
        }
    }

    @Test func theImageHasAQuietZoneOfFourModulesAndTheFindersInPlace() throws {
        let part = try #require(Self.vectors().parts.first)
        let matrix = try #require(QrMatrix.make(part))
        #expect((matrix.size - 21) % 4 == 0)
        for (row, column) in [(0, 0), (0, matrix.size - 7), (matrix.size - 7, 0)] {
            for offset in 0..<7 {
                #expect(matrix.isDark(row: row, column: column + offset))
                #expect(matrix.isDark(row: row + offset, column: column))
            }
        }
        let scale = 3
        let image = try #require(matrix.image(moduleScale: scale))
        let side = (matrix.size + 2 * QrMatrix.quietZone) * scale
        #expect(image.width == side && image.height == side)
        let pixels = try #require(image.dataProvider?.data as Data?)
        let margin = QrMatrix.quietZone * scale
        for y in 0..<side {
            for x in 0..<side
            where y < margin || x < margin || y >= side - margin
                || x >= side - margin
            {
                #expect(pixels[y * side + x] == 255)
            }
        }
        #expect(pixels[margin * side + margin] == 0)
    }

    @Test func theCodeIsTheSameForTheSameText() throws {
        let part = try #require(Self.vectors().parts.first)
        #expect(QrMatrix.make(part) == QrMatrix.make(part))
    }

    @Test func theSideIsAWholeNumberOfPixelsForEachModule() {
        let side = PairingQrImage.side(available: 300, pixels: 61, displayScale: 3)
        #expect(Int((side * 3).rounded()) == 61 * 14)
        let smallest = PairingQrImage.side(available: 10, pixels: 61, displayScale: 3)
        #expect(smallest == 0)
        #expect(PairingQrImage.side(available: 21, pixels: 61, displayScale: 3) == 61.0 / 3)
        #expect(PairingQrImage.side(available: 300, pixels: 0, displayScale: 3) == 0)
    }
}
