// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import UIKit

extension ScreenCapture {
    /// Maps the capture state of UIKit. An unspecified or a new value is
    /// unknown, and an unknown state shows the privacy cover.
    nonisolated init(_ state: UISceneCaptureState) {
        switch state {
        case .active: self = .captured
        case .inactive: self = .notCaptured
        case .unspecified: self = .unknown
        @unknown default: self = .unknown
        }
    }
}

/// Reports the `sceneCaptureState` trait of the window scene.
///
/// SwiftUI has no API for this trait, so this is the one use of UIKit for it
/// (docs/PLATFORM-STACK.md §4.4). The view draws nothing and takes no
/// touches.
struct SceneCaptureObserver: UIViewRepresentable {
    let onChange: (ScreenCapture) -> Void

    func makeUIView(context: Context) -> CaptureTraitView {
        let view = CaptureTraitView()
        view.onChange = onChange
        return view
    }

    func updateUIView(_ view: CaptureTraitView, context: Context) {
        view.onChange = onChange
    }
}

/// A view that observes the capture state trait. A view inherits the traits
/// of its window scene.
final class CaptureTraitView: UIView {
    var onChange: ((ScreenCapture) -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        registerForTraitChanges([UITraitSceneCaptureState.self]) {
            (view: CaptureTraitView, _: UITraitCollection) in
            view.report()
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        nil
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        report()
    }

    private func report() {
        // Out of a window, the trait has no value: the state is unknown.
        let capture =
            window == nil ? ScreenCapture.unknown : ScreenCapture(traitCollection.sceneCaptureState)
        onChange?(capture)
    }
}
