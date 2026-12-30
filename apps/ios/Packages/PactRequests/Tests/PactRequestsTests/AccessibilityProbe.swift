// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

/// The labels that SwiftUI gives to VoiceOver, with the headers and rows of a list from top to bottom. A
/// list makes no rows without a window, and SwiftUI makes no accessibility elements while no
/// accessibility client runs. The function has no suspension point, so no other test of the main
/// actor sees the changed state.
@MainActor
func accessibilityLabels(of view: some View, height: CGFloat = 200) throws -> [String] {
    let library = unsafe dlopen("/usr/lib/libAccessibility.dylib", RTLD_NOW)
    guard let read = unsafe dlsym(library, "_AXSAutomationEnabled"),
        let write = unsafe dlsym(library, "_AXSSetAutomationEnabled")
    else {
        Issue.record("The accessibility library has no automation switch")
        return []
    }
    let isEnabled = unsafe unsafeBitCast(read, to: (@convention(c) () -> Int32).self)
    let setEnabled = unsafe unsafeBitCast(write, to: (@convention(c) (Int32) -> Void).self)
    let previous = isEnabled()
    setEnabled(1)
    defer { setEnabled(previous) }
    let host = UIHostingController(rootView: view)
    let hosted = try #require(host.view)
    hosted.frame = CGRect(x: 0, y: 0, width: 440, height: height)
    let window = windowWithoutScene(frame: hosted.frame)
    window.rootViewController = host
    window.isHidden = false
    defer { window.isHidden = true }
    window.layoutIfNeeded()
    if let list = firstList(in: hosted) {
        list.layoutIfNeeded()
        let headers = list.visibleSupplementaryViews(
            ofKind: UICollectionView.elementKindSectionHeader
        )
        return (headers + list.visibleCells).sorted { $0.frame.minY < $1.frame.minY }
            .flatMap(labels(in:))
    }
    return labels(in: hosted)
}

@diagnose(DeprecatedDeclaration, as: ignored, reason: "A package test has no window scene")
@MainActor
func windowWithoutScene(frame: CGRect) -> UIWindow {
    UIWindow(frame: frame)
}

@MainActor
private func firstList(in view: UIView) -> UICollectionView? {
    if let list = view as? UICollectionView { return list }
    return view.subviews.lazy.compactMap(firstList(in:)).first
}

@MainActor
private func labels(in object: NSObject) -> [String] {
    if object.isAccessibilityElement { return [object.accessibilityLabel].compactMap(\.self) }
    if let elements = object.accessibilityElements as? [NSObject], !elements.isEmpty {
        return elements.flatMap(labels(in:))
    }
    return (object as? UIView)?.subviews.flatMap(labels(in:)) ?? []
}
