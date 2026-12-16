// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation

extension Session {
    static func admissionExplanation(for error: any Error) -> String {
        switch error {
        case ExchangeError.AuthorizationTimeout:
            String(
                localized: "Authorization timed out. Check the saved state before you try again."
            )
        case ExchangeError.Unavailable:
            String(
                localized:
                    "Check the device passcode and Secure Enclave support for P-256 and ML-DSA-87."
            )
        case ExchangeError.Stale:
            String(
                localized:
                    "This step is no longer available. Resume a pending admission before its original deadline, or cancel it before starting again."
            )
        case ExchangeError.Cancelled, is CancellationError:
            String(
                localized: "Authorization stopped. Unlock the vault to resume a saved admission."
            )
        case ExchangeError.OutcomeUnknown, ExchangeError.Storage, is CocoaError:
            String(
                localized:
                    "Reopen the admission vault to check the saved step before another transfer."
            )
        default:
            String(
                localized:
                    "Pact rejected this operation. Check the device, role and input file before you resume."
            )
        }
    }

    static func explanation(for error: any Error) -> String {
        switch error {
        case is InvalidStatus, is URLError:
            String(
                localized:
                    "The test could not get fresh revocation data from Google. The session ended."
            )
        case ExchangeError.OutcomeUnknown:
            String(
                localized:
                    "The change may be saved. This session ended. End the test on all devices and pair again."
            )
        case ExchangeError.InternalFailure:
            String(localized: "The operation failed. Start a new test.")
        case ExchangeError.AuthorizationTimeout:
            String(
                localized: "Authorization timed out. Check the saved state before you try again."
            )
        case ExchangeError.Unavailable:
            String(
                localized:
                    "Check the device passcode and Secure Enclave support for P-256 and ML-DSA-87. The test ended."
            )
        case ExchangeError.Cancelled, is CancellationError:
            String(localized: "Authorization was cancelled. The test ended.")
        case ExchangeError.Stale:
            String(localized: "The request or session is no longer current. Start another test.")
        case ExchangeError.Storage, is CocoaError:
            String(
                localized:
                    "The test could not read or write a protected file. Check the files and start again."
            )
        default:
            String(localized: "Pact rejected the exchange. Start a new test with all participants.")
        }
    }
}
