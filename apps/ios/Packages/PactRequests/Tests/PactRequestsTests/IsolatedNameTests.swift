// SPDX-License-Identifier: MPL-2.0

import Testing

@testable import PactRequests

@Suite struct IsolatedNameTests {
    @Test func aNameIsInAFirstStrongIsolate() {
        #expect("אבי 12".isolated == "\u{2068}אבי 12\u{2069}")
    }

    @Test func onlyTheNameOfAWitnessIsIsolated() {
        #expect("אבי · 01234567".isolatedWitness == "\u{2068}אבי\u{2069} · 01234567")
        #expect("Signal".isolatedWitness == "Signal")
    }
}
