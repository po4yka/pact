// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI
import UIKit

/// One row of a fingerprint that the user can select in part. The text selection of SwiftUI has no
/// control of the clip, so this is a text view with its own copy action.
struct FingerprintRowText: UIViewRepresentable {
    let code: String
    let groups: Int
    let dimmed: Bool

    func makeUIView(context: Context) -> FingerprintTextView { FingerprintTextView() }

    func updateUIView(_ view: FingerprintTextView, context: Context) {
        let traits = UITraitCollection(
            preferredContentSizeCategory: UIContentSizeCategory(context.environment.dynamicTypeSize)
        )
        let size = UIFont.preferredFont(forTextStyle: .title3, compatibleWith: traits).pointSize
        view.show(
            code.fingerprintLines(of: groups),
            font: .monospacedSystemFont(ofSize: size, weight: .medium),
            color: dimmed ? .label.withAlphaComponent(0.6) : .label
        )
    }

    /// The code never wraps and never becomes smaller: the caller selects a layout that fits.
    func sizeThatFits(
        _ proposal: ProposedViewSize,
        uiView: FingerprintTextView,
        context: Context
    ) -> CGSize? {
        let size = uiView.attributedText.size()
        return CGSize(width: size.width.rounded(.up) + 1, height: size.height.rounded(.up))
    }
}

/// A text view that only selects and copies. Each copy has no spaces and stays on this device
/// (docs/ARCHITECTURE.md §16.3). The other actions of the edit menu, and a drag, give the text to
/// another application, so they are off.
final class FingerprintTextView: UITextView {
    var pasteboard = UIPasteboard.general

    init() {
        super.init(frame: .zero, textContainer: nil)
        isEditable = false
        isScrollEnabled = false
        backgroundColor = .clear
        textContainerInset = .zero
        textContainer.lineFragmentPadding = 0
        textContainer.lineBreakMode = .byClipping
        textDragInteraction?.isEnabled = false
        writingToolsBehavior = .none
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    /// An unchanged text keeps the selection of the user.
    func show(_ text: String, font: UIFont, color: UIColor) {
        let style = NSMutableParagraphStyle()
        style.baseWritingDirection = .leftToRight
        style.alignment = .left
        let next = NSAttributedString(
            string: text,
            attributes: [.font: font, .foregroundColor: color, .paragraphStyle: style]
        )
        guard !next.isEqual(to: attributedText) else { return }
        let selection = selectedRange
        attributedText = next
        if NSMaxRange(selection) <= next.length { selectedRange = selection }
    }

    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        switch action {
        case #selector(copy(_:)), #selector(select(_:)), #selector(selectAll(_:)):
            super.canPerformAction(action, withSender: sender)
        default: false
        }
    }

    override func copy(_ sender: Any?) {
        guard let range = selectedTextRange, let part = text(in: range),
            !part.fingerprintCode.isEmpty
        else { return }
        FingerprintClip(part).write(to: pasteboard)
    }
}
