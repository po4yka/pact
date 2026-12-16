// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import Testing

@testable import PactAbout

@Suite struct AboutModelTests {
    @Test func theModelStartsInTheLoadingState() {
        let model = AboutModel(core: FakePactCore(result: .success(sampleCoreInfo)))
        #expect(model.state == .loading)
    }

    @Test func theModelShowsTheDescriptionFromTheCore() async {
        let model = AboutModel(core: FakePactCore(result: .success(sampleCoreInfo)))
        await model.load()
        #expect(model.state == .loaded(sampleCoreInfo))
    }

    @Test(arguments: PactCoreError.allCases)
    func eachRejectionOfTheCoreIsShownAsItsError(error: PactCoreError) async {
        let model = AboutModel(core: FakePactCore(result: .failure(error)))
        await model.load()
        #expect(model.state == .failed(error))
    }

    @Test func theFailClosedCoreGivesTheUnsupportedCapabilityError() async {
        let model = AboutModel(core: UnavailablePactCore())
        await model.load()
        #expect(model.state == .failed(.unsupportedCapability))
    }
}

@Suite struct ProfileModelTests {
    @Test func theModelShowsTheProfileOfTheRoute() async {
        let model = ProfileModel(
            profileID: ProfileID(rawValue: "Pact-Seal-2"),
            core: FakePactCore(result: .success(sampleCoreInfo))
        )
        await model.load()
        #expect(model.state == .loaded(sampleCoreInfo.profiles[1]))
    }

    @Test(arguments: ["Pact-Sign-2", "pact-sign-1", ""])
    func anIdentifierThatTheCoreDoesNotKnowShowsNoProfile(identifier: String) async {
        let model = ProfileModel(
            profileID: ProfileID(rawValue: identifier),
            core: FakePactCore(result: .success(sampleCoreInfo))
        )
        await model.load()
        #expect(model.state == .unknownProfile)
    }

    @Test func retryAfterAReadFailureKeepsTheSelectedProfile() async {
        let model = ProfileModel(
            profileID: ProfileID(rawValue: "Pact-Vault-1"),
            core: FakePactCore(result: .success(sampleCoreInfo), firstFailure: .storageFailure)
        )
        await model.load()
        #expect(model.state == .failed(.storageFailure))
        await model.load()
        #expect(model.state == .loaded(sampleCoreInfo.profiles[2]))
    }

    @Test func aRejectionOfTheCoreShowsNoProfile() async {
        let model = ProfileModel(
            profileID: ProfileID(rawValue: "Pact-Sign-1"),
            core: FakePactCore(result: .failure(.locked))
        )
        await model.load()
        #expect(model.state == .failed(.locked))
    }
}

@Suite struct AboutRouterTests {
    @Test func theSplitViewReplacesTheSelectionAndPreservesItInTheStack() {
        let router = AboutRouter()
        let first = ProfileID(rawValue: "Pact-Sign-1")
        let second = ProfileID(rawValue: "Pact-Vault-1")
        #expect(router.selectedProfile == nil)
        router.open(.profile(first))
        #expect(router.selectedProfile == first)
        router.select(second)
        #expect(router.path == [.profile(second)])
        router.path.removeLast()
        #expect(router.selectedProfile == nil)
    }

    @Test func theRouterAppendsARouteToThePath() {
        let router = AboutRouter()
        #expect(router.path.isEmpty)

        router.open(.profile(ProfileID(rawValue: "Pact-Sign-1")))
        router.open(.profile(ProfileID(rawValue: "Pact-Vault-1")))

        #expect(
            router.path == [
                .profile(ProfileID(rawValue: "Pact-Sign-1")),
                .profile(ProfileID(rawValue: "Pact-Vault-1")),
            ]
        )
    }
}
