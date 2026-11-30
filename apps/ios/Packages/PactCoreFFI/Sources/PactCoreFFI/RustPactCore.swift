// SPDX-License-Identifier: MPL-2.0

internal import PactCoreBindings

/// The ``PactCore`` that calls the Rust core through the generated UniFFI
/// bindings.
///
/// This file is the only hand-written source of the product that uses the
/// generated module. Each `switch`
/// over a generated type is exhaustive and has no `default` case, so a changed
/// binding is a compile error.
public struct RustPactCore: PactCore {
    /// Creates the core. The Rust library is part of the application.
    public init() {}

    /// The call into Rust blocks its thread, so it runs on the global
    /// concurrent executor and not on the actor of the caller.
    @concurrent
    public func coreInfo() async throws(PactCoreError) -> CoreInfo {
        try callCore { CoreInfo(try PactCoreBindings.coreInfo()) }
    }
}

/// Runs one call into the Rust core and maps each error of the bindings to a
/// ``PactCoreError``.
///
/// An error that is not the typed error of the bindings is an internal
/// failure. It is never a success.
func callCore<Value>(_ call: () throws -> Value) throws(PactCoreError) -> Value {
    do {
        return try call()
    } catch let error as PactCoreBindings.PactError {
        throw PactCoreError(error)
    } catch {
        throw .internalFailure
    }
}

extension PactCoreError {
    init(_ error: PactCoreBindings.PactError) {
        switch error {
        case .UnsupportedCapability: self = .unsupportedCapability
        case .Locked: self = .locked
        case .Cancelled: self = .cancelled
        case .InvalidEvidence: self = .invalidEvidence
        case .StaleState: self = .staleState
        case .StorageFailure: self = .storageFailure
        case .MalformedInput: self = .malformedInput
        case .InternalFailure: self = .internalFailure
        }
    }
}

extension CoreInfo {
    init(_ info: PactCoreBindings.CoreInfo) {
        self.init(coreVersion: info.coreVersion, profiles: info.profiles.map(CryptoProfile.init))
    }
}

extension CryptoProfile {
    init(_ descriptor: PactCoreBindings.ProfileDescriptor) {
        self.init(
            id: ProfileID(rawValue: descriptor.name),
            purpose: ProfilePurpose(descriptor.purpose),
            status: ProfileStatus(descriptor.status)
        )
    }
}

extension ProfilePurpose {
    init(_ purpose: PactCoreBindings.ProfilePurpose) {
        switch purpose {
        case .signature: self = .signature
        case .capsuleEncryption: self = .capsuleEncryption
        case .localStorageEncryption: self = .localStorageEncryption
        }
    }
}

extension ProfileStatus {
    init(_ status: PactCoreBindings.ProfileStatus) {
        switch status {
        case .candidate: self = .candidate
        }
    }
}
