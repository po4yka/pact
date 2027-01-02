// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactRequests
    import TrustInsights

    /// The Trust Insights trial (docs/research/2026-12-26-trust-insights.md). It runs only in a
    /// build that names `Trial-Insights.entitlements`, because the framework stops an app without
    /// the entitlement. Pact keeps no level, identifier or signed data of an evaluation, writes
    /// none to a log and sets no request identifier.
    enum TrialCallerAdvice {
        static func install() {
            let entitlements =
                Bundle.main.object(forInfoDictionaryKey: "PactTrialEntitlements") as? String
            CallerAdvice.check = check(for: entitlements)
        }

        static func check(for entitlements: String?) -> (() async -> Bool)? {
            guard #available(iOS 27.0, *),
                let entitlements,
                URL(filePath: entitlements).lastPathComponent == "Trial-Insights.entitlements"
            else { return nil }
            return { await evaluate() }
        }

        @available(iOS 27.0, *)
        private typealias Request = InsightEvaluator.InsightRequest<IsLikelyBeingCoachedInsight>

        @available(iOS 27.0, *)
        private static var context: InsightEvaluator.InsightContext<Request> {
            InsightEvaluator.InsightContext(
                operationCategory: .payment,
                requestedEvaluations: IsLikelyBeingCoachedInsight.request(schema: .version1)
            )
        }

        /// Shows the system question one time, away from a review.
        static func requestPermission() async {
            guard #available(iOS 27.0, *), CallerAdvice.check != nil else { return }
            let evaluator = InsightEvaluator()
            guard (try? await evaluator.authorizationStatus(for: context)) == .notDetermined,
                CallerAdvice.openReviews == 0
            else { return }
            _ = try? await evaluator.requestAuthorization(for: context)
        }

        /// Returns `true` for `medium` and `high`. Apple requires a usage report for each
        /// evaluation.
        @available(iOS 27.0, *)
        private static func evaluate() async -> Bool {
            let evaluator = InsightEvaluator()
            do {
                guard try await evaluator.authorizationStatus(for: context) == .authorized else {
                    return false
                }
                let evaluation = try await evaluator.requestEvaluation(context: context)
                let level = try? evaluation.insight.outcome.get()
                let advise = level == .medium || level == .high
                evaluation.reportConsumption(consumption(of: level, advised: advise))
                return advise
            } catch {
                return false
            }
        }

        @available(iOS 27.0, *)
        private static func consumption(
            of level: IsLikelyBeingCoachedInsight.Value?,
            advised: Bool
        ) -> InsightEvaluationConsumptionStatus {
            if Task.isCancelled { return .notUsedNotNeeded }
            if level == nil { return .notUsedError }
            return advised ? .usedIncreasedFriction : .usedUnchangedFriction
        }
    }
#endif
