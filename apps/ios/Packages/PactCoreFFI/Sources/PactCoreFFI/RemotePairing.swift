// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation
    #if canImport(PactTrialRustFFI)
        internal import PactTrialBindings
    #endif

    /// One explicit action on the open journal.
    public enum RemoteCommand: Sendable {
        case resume, create, open, compare, preview, endorse, delegate, sign, close
    }

    /// Only user display data and bytes intended for sharing.
    public struct RemoteProgress: Sendable, CustomStringConvertible {
        /// Current step after the journal commit.
        public let stage: String
        /// Device names and fingerprints for review.
        public let peer: String
        /// File to send to the other participant.
        public let packet: Data
        /// Request for a mutual witness.
        public let reference: Data
        /// Directional code to send through a separate verified chat.
        public let code: String
        /// Channel selected by the user or the witness identity.
        public let method: String
        /// Local display time for the exchange deadline.
        public let expires: Date
        /// Do not print the file, name or code.
        public var description: String { "RemoteProgress" }
    }

    #if canImport(PactTrialRustFFI)
        extension RemoteCommand {
            func apply(
                _ exchange: TrialExchange,
                _ input: Data,
                _ name: String,
                _ witness: Data,
                _ signer: any TrialManagementSigner
            ) throws -> PortableResult {
                let value = try exchange.remotePair(
                    action: trial,
                    input: input,
                    text: name,
                    witness: witness,
                    signer: ManagementBridge(signer)
                )
                return .remote(RemoteProgress(value))
            }

            var trial: TrialRemoteAction {
                switch self {
                case .resume: .resume
                case .create: .create
                case .open: .open
                case .compare: .compare
                case .preview: .preview
                case .endorse: .endorse
                case .delegate: .delegate
                case .sign: .sign
                case .close: .close
                }
            }
        }

        extension RemoteProgress {
            init(_ view: TrialRemoteView) {
                stage = view.stage
                peer = view.peer
                packet = view.packet
                reference = view.reference
                code = view.code
                method = view.method
                expires = Date(timeIntervalSince1970: Double(view.expires) / 1000)
            }
        }
    #endif
#endif
