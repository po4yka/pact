// SPDX-License-Identifier: MPL-2.0

import Foundation

/// Each exercise uses sample data and its own tab.
public enum WelcomePractice {
    case codes, replies
}

enum WelcomeStep: Int, CaseIterable {
    case meet, compare, decide, ready
    case call, pair, request, reply, expiry, practice

    static let scenes = [Self.call, .pair, .request, .reply, .expiry]
    var sceneIndex: Int? { Self.scenes.firstIndex(of: self) }
    var previous: Self? { rawValue > Self.ready.rawValue ? Self(rawValue: rawValue - 1) : nil }
    var next: Self? { Self(rawValue: rawValue + 1) }
    var opening: Bool { rawValue < Self.ready.rawValue }

    /// Reading beats. The spring tokens control the movement between beats.
    var beat: Duration? {
        switch self {
        case .meet: .milliseconds(650)
        case .compare: .milliseconds(1_100)
        case .decide: .milliseconds(650)
        default: nil
        }
    }

    var scene: WelcomeScene? {
        switch self {
        case .call:
            WelcomeScene(
                lead: vaultText("Familiar voice."),
                focus: vaultText("Real request?"),
                body: vaultText(
                    """
                    Someone who sounds like Boris calls Anna and asks her to transfer money. She \
                    hangs up. How can she check who made the request?
                    """
                )
            )
        case .pair:
            WelcomeScene(
                lead: vaultText("It starts"),
                focus: vaultText("in person."),
                body: vaultText(
                    """
                    Anna and Boris met to link their phones. The edges of a split agreement fit \
                    together. Both codes must match on both phones. If one character differs, stop.
                    """
                )
            )
        case .request:
            WelcomeScene(
                lead: vaultText("One request."),
                focus: vaultText("Exact terms."),
                body: vaultText(
                    """
                    Anna sends an encrypted request to the phone she linked with Boris. It names \
                    the recipient, the amount and the deadline for a reply.
                    """
                )
            )
        case .reply:
            WelcomeScene(
                lead: vaultText("Signed reply."),
                focus: vaultText("The answer is no."),
                body: vaultText(
                    """
                    The phone Anna linked to Boris signed a refusal for this request. Anna \
                    sends no money.
                    """
                )
            )
        case .expiry:
            WelcomeScene(
                lead: vaultText("What if the reply"),
                focus: vaultText("is yes?"),
                body: vaultText(
                    """
                    Check the terms and the deadline. Approval applies only to that request. It \
                    cannot rule out fraud.
                    """
                )
            )
        case .practice:
            WelcomeScene(
                lead: vaultText("Try it"),
                focus: vaultText("yourself."),
                body: vaultText(
                    """
                    In this version, you can set up a vault on your phone. The exercises use \
                    sample data. They never link phones or send requests.
                    """
                )
            )
        default: nil
        }
    }
}

struct WelcomeScene {
    let lead: LocalizedStringResource
    let focus: LocalizedStringResource
    let body: LocalizedStringResource
}
