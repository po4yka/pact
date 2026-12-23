// SPDX-License-Identifier: MPL-2.0

public import CoreGraphics
import CoreImage
import CoreImage.CIFilterBuiltins
import Foundation
import SwiftUI

/// The modules of one QR code: CoreImage `CIQRCodeGenerator`, error
/// correction level M. The value has no quiet zone; the image adds
/// ``quietZone`` light modules on each side.
public nonisolated struct QrMatrix: Sendable, Equatable {
    /// The light modules on each side of the code.
    public static let quietZone = 4

    /// The modules on one side, without the quiet zone.
    public let size: Int
    private let dark: [Bool]

    /// True when the module at `row` and `column` is dark. Row 0 is the top.
    public func isDark(row: Int, column: Int) -> Bool {
        dark[row * size + column]
    }

    /// Makes the code of `text`, or `nil` when CoreImage cannot.
    public static func make(_ text: String) -> QrMatrix? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let extent = output.extent.integral
        let width = Int(extent.width)
        guard width > 0, Int(extent.height) == width else { return nil }
        var pixels = [UInt8](repeating: 255, count: width * width)
        pixels.withUnsafeMutableBytes { buffer in
            guard let base = buffer.baseAddress else { return }
            unsafe CIContext(options: [.cacheIntermediates: false]).render(
                output,
                toBitmap: base,
                rowBytes: width,
                bounds: extent,
                format: .L8,
                colorSpace: nil
            )
        }
        let cells = pixels.map { $0 < 128 }
        guard
            let margin = (0..<width).first(where: { row in
                (0..<width).contains { cells[row * width + $0] }
            })
        else { return nil }
        let size = width - 2 * margin
        guard size >= 21 else { return nil }
        var dark = [Bool](repeating: false, count: size * size)
        for row in 0..<size {
            for column in 0..<size {
                dark[row * size + column] = cells[(row + margin) * width + column + margin]
            }
        }
        var matrix = QrMatrix(size: size, dark: dark)
        if matrix.hasFinder(row: size - 7, column: size - 7) {
            matrix = matrix.flipped()
        }
        return matrix
    }

    /// Makes the code of `text` away from the main thread.
    @concurrent public static func render(_ text: String) async -> QrMatrix? {
        make(text)
    }

    /// The image with the quiet zone, dark on light, `moduleScale` pixels
    /// for each module. Show it with no interpolation.
    public func image(moduleScale: Int = 1) -> CGImage? {
        let scale = max(1, moduleScale)
        let side = (size + 2 * Self.quietZone) * scale
        var pixels = [UInt8](repeating: 255, count: side * side)
        for row in 0..<size {
            for column in 0..<size where isDark(row: row, column: column) {
                let top = (row + Self.quietZone) * scale
                let left = (column + Self.quietZone) * scale
                for y in top..<(top + scale) {
                    for x in left..<(left + scale) { pixels[y * side + x] = 0 }
                }
            }
        }
        guard let provider = CGDataProvider(data: Data(pixels) as CFData) else { return nil }
        return unsafe CGImage(
            width: side,
            height: side,
            bitsPerComponent: 8,
            bitsPerPixel: 8,
            bytesPerRow: side,
            space: CGColorSpaceCreateDeviceGray(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue),
            provider: provider,
            decode: nil,
            shouldInterpolate: false,
            intent: .defaultIntent
        )
    }

    /// True when a finder pattern starts at `row` and `column`: a dark
    /// ring, a light ring, and a dark center of 3 × 3 modules.
    private func hasFinder(row: Int, column: Int) -> Bool {
        for y in 0..<7 {
            for x in 0..<7 {
                let ring = min(x, y, 6 - x, 6 - y)
                if isDark(row: row + y, column: column + x) != (ring != 1) { return false }
            }
        }
        return true
    }

    /// The same code upside down. The finder patterns of a QR code are at
    /// the top left, the top right and the bottom left.
    private func flipped() -> QrMatrix {
        var turned = [Bool](repeating: false, count: size * size)
        for row in 0..<size {
            for column in 0..<size {
                turned[row * size + column] = dark[(size - 1 - row) * size + column]
            }
        }
        return QrMatrix(size: size, dark: turned)
    }
}

/// One QR part of the show step. The image is made away from the main
/// thread, and the image of the previous part stays until the new one is
/// ready. The code is dark on light also in the dark appearance, with
/// whole pixels for each module and no interpolation. VoiceOver finds the
/// code, so that a person who cannot see the screen can point it.
struct PairingQrImage: View {
    let part: String

    @State private var image: CGImage?
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        Color.clear
            .aspectRatio(1, contentMode: .fit)
            .frame(maxWidth: 360)
            .frame(maxWidth: .infinity)
            .overlay {
                GeometryReader { proxy in
                    if let image {
                        let area = Self.area(in: proxy)
                        let side = Self.side(
                            available: min(area.width, area.height),
                            pixels: image.width,
                            displayScale: displayScale
                        )
                        Image(decorative: image, scale: displayScale)
                            .interpolation(.none)
                            .resizable()
                            .frame(width: side, height: side)
                            .position(x: area.midX, y: area.midY)
                    }
                }
            }
            .accessibilityElement()
            .accessibilityLabel(Text(requestsText("QR code for the other phone")))
            .accessibilityAddTraits(.isImage)
            .accessibilityIdentifier("pairing.qr")
            .task(id: part) {
                guard let matrix = await QrMatrix.render(part), let made = matrix.image(),
                    !Task.isCancelled
                else { return }
                image = made
            }
    }

    private static func area(in proxy: GeometryProxy) -> CGRect {
        let bounds = CGRect(origin: .zero, size: proxy.size)
        if #available(iOS 27.1, *),
            let fold = proxy.reservedRegions(kind: .division).first
        {
            return pane(in: bounds, avoiding: fold.frame)
        }
        return bounds
    }

    /// Keep the quiet zone on one side of an active division. A hinge can
    /// be a line of zero width, so a rectangle intersection is not enough.
    static func pane(in bounds: CGRect, avoiding fold: CGRect) -> CGRect {
        let vertical = fold.height > fold.width
        let start = vertical ? fold.minX - bounds.minX : fold.minY - bounds.minY
        let end = vertical ? bounds.maxX - fold.maxX : bounds.maxY - fold.maxY
        guard start > 0, end > 0 else { return bounds }
        let edge: CGRectEdge = vertical ? .minXEdge : .minYEdge
        if start >= end {
            return bounds.divided(atDistance: start, from: edge).slice
        }
        return bounds.divided(atDistance: end, from: vertical ? .maxXEdge : .maxYEdge).slice
    }

    /// The largest side in points that is a whole number of device pixels
    /// for each module.
    static func side(available: CGFloat, pixels: Int, displayScale: CGFloat) -> CGFloat {
        guard pixels > 0, displayScale > 0 else { return 0 }
        let multiple = max(1, Int(available * displayScale) / pixels)
        return CGFloat(multiple * pixels) / displayScale
    }
}

extension PairingQrImage {
    /// The hint for a code that moves. A Bluetooth or alert code stays the same.
    func changingCodeHint() -> some View {
        accessibilityHint(
            Text(
                requestsText(
                    "The code changes several times a second. Point the camera of the other phone at this screen."
                )
            )
        )
    }
}
