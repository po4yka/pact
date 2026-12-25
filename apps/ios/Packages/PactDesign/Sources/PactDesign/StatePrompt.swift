// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The drawing of a locked or empty screen, in the primary text color (docs/DESIGN.md §2.3).
/// The coordinates are those of a 152 by 104 canvas, also in a right-to-left layout.
public enum StateDrawing: Sendable {
    /// A contact card and an envelope behind a lock.
    case locked
    /// A phone that shows a code and a phone that scans it.
    case noContacts

    fileprivate static let size = CGSize(width: 152, height: 104)

    fileprivate func draw(in context: GraphicsContext) {
        switch self {
        case .locked: drawLocked(context)
        case .noContacts: drawNoContacts(context)
        }
    }

    private func drawLocked(_ context: GraphicsContext) {
        context.turned(-8, x: 40, y: 48).ink { path in
            path.addRoundedRect(6, 22, 68, 52, radius: 10)
            path.addEllipse(in: CGRect(x: 19, y: 35, width: 14, height: 14))
            path.move(to: CGPoint(x: 15, y: 61))
            path.addCurve(
                to: CGPoint(x: 37, y: 61),
                control1: CGPoint(x: 17, y: 54),
                control2: CGPoint(x: 35, y: 54)
            )
            path.addLines(46, 40, 62, 40)
        }
        context.turned(8, x: 112, y: 48).ink { path in
            path.addRoundedRect(78, 22, 68, 52, radius: 10)
            path.addLines(90, 38, 112, 54, 134, 38)
        }
        var eraser = context
        eraser.blendMode = .destinationOut
        eraser.fill(
            Path(ellipseIn: CGRect(x: 44, y: 36, width: 64, height: 64)),
            with: .color(.black)
        )
        var body = Path()
        body.addRoundedRect(57, 62, 38, 30, radius: 8)
        context.fill(body, with: .foreground)
        context.ink { path in
            path.addPath(body)
            path.move(to: CGPoint(x: 65, y: 62))
            path.addLine(to: CGPoint(x: 65, y: 54))
            path.addArc(
                center: CGPoint(x: 76, y: 54),
                radius: 11,
                startAngle: .degrees(180),
                endAngle: .degrees(0),
                clockwise: false
            )
            path.addLine(to: CGPoint(x: 87, y: 62))
        }
        eraser.ink { $0.addLines(76, 73, 76, 81) }
    }

    private func drawNoContacts(_ context: GraphicsContext) {
        let code = context.turned(-8, x: 40, y: 52)
        code.ink { path in
            path.addRoundedRect(14, 8, 52, 88, radius: 12)
            path.addLines(34, 16, 46, 16)
        }
        var modules = Path()
        for (x, y, side) in [(26, 34, 12), (42, 34, 12), (26, 50, 12), (42, 50, 5), (49, 57, 5)] {
            modules.addRect(CGRect(x: x, y: y, width: side, height: side))
        }
        code.fill(modules, with: .foreground)
        context.turned(8, x: 112, y: 52).ink { path in
            path.addRoundedRect(86, 8, 52, 88, radius: 12)
            path.addLines(106, 16, 118, 16)
            path.addLines(98, 42, 98, 34, 106, 34)
            path.addLines(126, 42, 126, 34, 118, 34)
            path.addLines(98, 54, 98, 62, 106, 62)
            path.addLines(126, 54, 126, 62, 118, 62)
            path.addLines(102, 48, 122, 48)
        }
    }
}

extension GraphicsContext {
    fileprivate func turned(_ degrees: Double, x: CGFloat, y: CGFloat) -> Self {
        var copy = self
        copy.translateBy(x: x, y: y)
        copy.rotate(by: .degrees(degrees))
        copy.translateBy(x: -x, y: -y)
        return copy
    }

    fileprivate func ink(_ build: (inout Path) -> Void) {
        stroke(
            Path(build),
            with: .foreground,
            style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round)
        )
    }
}

extension Path {
    fileprivate mutating func addRoundedRect(
        _ x: CGFloat,
        _ y: CGFloat,
        _ width: CGFloat,
        _ height: CGFloat,
        radius: CGFloat
    ) {
        addRoundedRect(
            in: CGRect(x: x, y: y, width: width, height: height),
            cornerSize: CGSize(width: radius, height: radius)
        )
    }

    fileprivate mutating func addLines(_ coordinates: CGFloat...) {
        addLines(
            stride(from: 0, to: coordinates.count, by: 2).map {
                CGPoint(x: coordinates[$0], y: coordinates[$0 + 1])
            }
        )
    }
}

/// The content of a locked or empty screen: a drawing, a title, a sentence and the actions.
///
/// It is not `ContentUnavailableView`, because the system view cuts its texts and its button in
/// Russian and at large text sizes. The screen that shows it must scroll.
public struct StatePrompt<Actions: View>: View {
    private let drawing: StateDrawing
    private let title: LocalizedStringResource
    private let message: LocalizedStringResource
    private let actions: Actions
    @Environment(\.dynamicTypeSize) private var textSize

    /// The actions have at most one prominent button (docs/DESIGN.md §4).
    public init(
        _ drawing: StateDrawing,
        title: LocalizedStringResource,
        message: LocalizedStringResource,
        @ViewBuilder actions: () -> Actions
    ) {
        self.drawing = drawing
        self.title = title
        self.message = message
        self.actions = actions()
    }

    /// The drawing is decorative, thus VoiceOver starts at the title. At an accessibility text
    /// size there is no drawing and the actions are above the sentence. If not, the button can be
    /// fully below a small screen, and nothing shows that the page continues.
    public var body: some View {
        VStack(spacing: 0) {
            if !textSize.isAccessibilitySize {
                Canvas { context, _ in
                    context.drawLayer { drawing.draw(in: $0) }
                }
                .frame(width: StateDrawing.size.width, height: StateDrawing.size.height)
                .accessibilityHidden(true)
                .padding(.bottom, 16)
            }
            Text(title)
                .font(.title2.bold())
                .accessibilityAddTraits(.isHeader)
            if textSize.isAccessibilitySize {
                actions
                    .buttonBorderShape(.roundedRectangle)
                    .padding(.vertical, 24)
                Text(message)
            } else {
                Text(message)
                    .padding(.top, 8)
                    .padding(.bottom, 24)
                actions
            }
        }
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity)
    }
}
