// SPDX-License-Identifier: MPL-2.0

import Foundation

nonisolated struct InvalidStatus: Error {}

nonisolated struct Revocations: Sendable {
    private static let endpoint = "https://android.googleapis.com/attestation/status"
    private static let limit = 2 * 1024 * 1024

    let timestamp: UInt64
    let maxAge: UInt64
    let body: Data

    @concurrent
    static func fetch() async throws -> Revocations {
        guard let url = URL(string: endpoint) else { throw InvalidStatus() }
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        config.urlCache = nil
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.timeoutIntervalForRequest = 20
        config.timeoutIntervalForResource = 45
        let session = URLSession(
            configuration: config,
            delegate: StatusDelegate(),
            delegateQueue: nil
        )
        defer { session.invalidateAndCancel() }
        try Task.checkCancellation()
        let start = Date.now
        let (bytes, response) = try await session.bytes(from: url)
        return try await withTaskCancellationHandler {
            guard let http = response as? HTTPURLResponse,
                http.url == url, http.statusCode == 200, http.expectedContentLength <= limit
            else { throw InvalidStatus() }
            var body = Data()
            for try await byte in bytes {
                guard body.count < limit else { throw InvalidStatus() }
                body.append(byte)
            }
            try Task.checkCancellation()
            guard !body.isEmpty else { throw InvalidStatus() }
            let time = try effectiveTime(http, started: start, ended: .now)
            return Revocations(timestamp: time.issued, maxAge: time.maxAge, body: body)
        } onCancel: {
            bytes.task.cancel()
        }
    }

    static func effectiveTime(
        _ http: HTTPURLResponse,
        started: Date,
        ended: Date
    ) throws -> (issued: UInt64, maxAge: UInt64) {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = .gmt
        format.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        guard let date = http.value(forHTTPHeaderField: "Date"),
            let issued = format.date(from: date), format.string(from: issued) == date,
            issued <= ended, started <= ended,
            let control = http.value(forHTTPHeaderField: "Cache-Control")
        else { throw InvalidStatus() }
        let lifetime = try maxAge(control)
        let age = try seconds(http.value(forHTTPHeaderField: "Age") ?? "0")
        guard lifetime > 0, let start = UInt64(exactly: floor(started.timeIntervalSince1970)),
            let issue = UInt64(exactly: floor(issued.timeIntervalSince1970)), start >= age
        else { throw InvalidStatus() }
        return (min(issue, start - age), lifetime)
    }

    private static func maxAge(_ control: String) throws -> UInt64 {
        guard control.utf8.allSatisfy({ (32...126).contains($0) && $0 != 34 }) else {
            throw InvalidStatus()
        }
        var result: UInt64?
        for field in control.lowercased().components(separatedBy: ",") {
            let parts = field.components(separatedBy: "=")
            switch parts[0].trimmingCharacters(in: .whitespaces) {
            case "max-age":
                guard result == nil, parts.count == 2 else { throw InvalidStatus() }
                result = try seconds(parts[1].trimmingCharacters(in: .whitespaces))
            case "no-cache", "no-store", "": throw InvalidStatus()
            default: continue
            }
        }
        guard let result else { throw InvalidStatus() }
        return result
    }

    private static func seconds(_ text: String) throws -> UInt64 {
        guard text.utf8.allSatisfy({ (48...57).contains($0) }),
            let value = UInt64(text)
        else { throw InvalidStatus() }
        return value
    }
}

private nonisolated final class StatusDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping @Sendable (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        didReceive challenge: URLAuthenticationChallenge,
        completionHandler:
            @escaping @Sendable (URLSession.AuthChallengeDisposition, URLCredential?) -> Void
    ) {
        if challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust {
            completionHandler(.performDefaultHandling, nil)
            return
        }
        completionHandler(.cancelAuthenticationChallenge, nil)
    }
}
