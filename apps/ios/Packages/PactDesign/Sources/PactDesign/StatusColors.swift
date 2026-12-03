// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// An opaque sRGB color with 8-bit components.
public struct RGBColor: Sendable, Equatable {
    /// The red component.
    public let red: UInt8
    /// The green component.
    public let green: UInt8
    /// The blue component.
    public let blue: UInt8

    /// Creates a color from a value of the form `0xRRGGBB`.
    public nonisolated init(_ hex: UInt32) {
        red = UInt8((hex >> 16) & 0xFF)
        green = UInt8((hex >> 8) & 0xFF)
        blue = UInt8(hex & 0xFF)
    }

    /// The SwiftUI color.
    public nonisolated var color: Color {
        Color(
            .sRGB,
            red: Double(red) / 255,
            green: Double(green) / 255,
            blue: Double(blue) / 255,
            opacity: 1
        )
    }

    /// The relative luminance of WCAG 2.2.
    public nonisolated var relativeLuminance: Double {
        func linear(_ component: UInt8) -> Double {
            let value = Double(component) / 255
            return value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
    }

    /// The contrast ratio of WCAG 2.2 between this color and `other`.
    public nonisolated func contrastRatio(with other: RGBColor) -> Double {
        let lighter = max(relativeLuminance, other.relativeLuminance)
        let darker = min(relativeLuminance, other.relativeLuminance)
        return (lighter + 0.05) / (darker + 0.05)
    }
}

/// The container color and the content color of one status role in one
/// appearance.
public struct StatusTone: Sendable, Equatable {
    /// The color of the area behind the status text.
    public let container: RGBColor
    /// The color of the status text and symbol.
    public let content: RGBColor
}

/// A fixed color role of a trust status (docs/PLATFORM-STACK.md §4.4).
///
/// The colors are not semantic system colors, so they do not change with the
/// accent color or the wallpaper. Color is never the only signal: a status
/// view also shows a text label and a symbol (docs/ARCHITECTURE.md §16.7).
///
/// The four roles are those of docs/DESIGN.md §2.1. The color values are
/// candidates.
public nonisolated enum StatusRole: Sendable, CaseIterable {
    /// A fact that Pact verified.
    case verified
    /// A state that is not a verified fact and is not a warning, for example
    /// a contact that is not verified or that the user paused. The colors are
    /// gray, without a green or a red tone.
    case neutral
    /// A fact that needs the attention of the user, for example data that is
    /// not current.
    case attention
    /// A check that failed, or an object that Pact rejected.
    case rejected

    /// The colors of the role in the light or the dark appearance.
    public nonisolated func tone(for colorScheme: ColorScheme) -> StatusTone {
        switch (self, colorScheme) {
        case (.verified, .dark):
            StatusTone(container: RGBColor(0x0F3D1C), content: RGBColor(0xB6E8C0))
        case (.neutral, .dark):
            StatusTone(container: RGBColor(0x404040), content: RGBColor(0xD6D6D6))
        case (.attention, .dark):
            StatusTone(container: RGBColor(0x4A3200), content: RGBColor(0xFFDE9C))
        case (.rejected, .dark):
            StatusTone(container: RGBColor(0x5F1410), content: RGBColor(0xFFB4AB))
        case (.verified, _):
            StatusTone(container: RGBColor(0xD7F0DB), content: RGBColor(0x0B4F1E))
        case (.neutral, _):
            StatusTone(container: RGBColor(0xD0D0D0), content: RGBColor(0x242424))
        case (.attention, _):
            StatusTone(container: RGBColor(0xFFE9B8), content: RGBColor(0x5C3D00))
        case (.rejected, _):
            StatusTone(container: RGBColor(0xFFDAD6), content: RGBColor(0x7A0C0C))
        }
    }
}
