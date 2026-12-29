// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactHandover
    import SwiftUI
    import UIKit
    import UniformTypeIdentifiers

    nonisolated enum TransferType: String, Sendable {
        case capsule = "pact"
        case device = "pactdevice"
        case invite = "pactinvite"
        case archive = "pactarchive"
        case paper = "pdf"

        var limit: Int {
            switch self {
            case .capsule: SharedCapsule.maximumLength
            case .device: 65_536
            case .invite: 32_768
            case .paper, .archive: 16 * 1024 * 1024
            }
        }

        var content: UTType {
            switch self {
            case .paper: .pdf
            case .capsule: UTType(exportedAs: "dev.po4yka.pact.capsule", conformingTo: .data)
            case .invite: UTType(exportedAs: "dev.po4yka.pact.invite", conformingTo: .data)
            case .device: UTType(exportedAs: "dev.po4yka.pact.device", conformingTo: .data)
            case .archive: UTType(exportedAs: "dev.po4yka.pact.archive", conformingTo: .data)
            }
        }

        /// The URL and the provider metadata are untrusted. Bound the read even
        /// when the provider replaces or extends the file after the size check.
        func read(_ url: URL) throws -> Data {
            guard url.isFileURL, url.pathExtension.lowercased() == rawValue else {
                throw CocoaError(.fileReadUnsupportedScheme)
            }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            var url = url
            url.removeAllCachedResourceValues()
            let info = try url.resourceValues(forKeys: [
                .isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey,
            ])
            guard info.isRegularFile == true, info.isSymbolicLink == false,
                let size = info.fileSize, (1...limit).contains(size)
            else { throw CocoaError(.fileReadCorruptFile) }
            let file = try FileHandle(forReadingFrom: url)
            defer { try? file.close() }
            var bytes = Data()
            while let chunk = try file.read(upToCount: min(size + 1 - bytes.count, 64 * 1024)),
                !chunk.isEmpty
            {
                bytes.append(chunk)
                guard bytes.count <= size else { throw CocoaError(.fileReadCorruptFile) }
            }
            guard bytes.count == size else { throw CocoaError(.fileReadCorruptFile) }
            return bytes
        }
    }

    nonisolated struct TransferFile: FileDocument, Sendable {
        static var readableContentTypes: [UTType] { [] }
        static var writableContentTypes: [UTType] {
            [
                TransferType.capsule.content, TransferType.archive.content,
                TransferType.device.content, TransferType.invite.content,
                TransferType.paper.content,
            ]
        }

        let bytes: Data
        let type: TransferType

        let filename: String

        init(_ bytes: Data, type: TransferType, filename: String = "Pact") {
            self.filename = filename
            self.bytes = bytes
            self.type = type
        }

        init(configuration: ReadConfiguration) throws {
            throw CocoaError(.fileReadUnsupportedScheme)
        }

        func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
            guard configuration.contentType == type.content, (1...type.limit).contains(bytes.count)
            else { throw CocoaError(.fileWriteUnknown) }
            return FileWrapper(regularFileWithContents: bytes)
        }

        @MainActor func share() {
            guard (1...type.limit).contains(bytes.count) else { return }
            let provider = NSItemProvider()
            provider.suggestedName = filename + "." + type.rawValue
            provider.registerDataRepresentation(for: type.content, visibility: .all) { reply in
                reply(bytes, nil)
                return nil
            }
            let items = UIActivityItemsConfiguration(itemProviders: [provider])
            SharePresenter.present(UIActivityViewController(activityItemsConfiguration: items))
        }
    }

    struct TransferExport: ViewModifier {
        @Binding var document: TransferFile?
        /// Runs when the user leaves the file picker: true only after the system wrote the file.
        var finished: (Bool) -> Void = { _ in }
        @State private var failed = false

        func body(content: Content) -> some View {
            content
                .fileExporter(
                    isPresented: Binding(
                        get: { document != nil },
                        set: { if !$0 { document = nil } }
                    ),
                    document: document,
                    contentTypes: document.map { [$0.type.content] } ?? [],
                    defaultFilename: document?.filename ?? "Pact"
                ) { result in
                    var saved = true
                    if case .failure = result { saved = false }
                    failed = !saved
                    document = nil
                    finished(saved)
                } onCancellation: {
                    document = nil
                    finished(false)
                }
                .alert(Text(requestsText("Could not save the file.")), isPresented: $failed) {}
        }
    }
#endif
