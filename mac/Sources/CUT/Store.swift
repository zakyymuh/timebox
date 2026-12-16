import Foundation
import CutCore

/// A saved edit. Drafts keep the source files where they are; they only remember their paths.
struct Draft: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var createdAt: Date
    var updatedAt: Date
    var exported: Bool
    var edit: EditState
}

/// Text boxes, a caption style, an overlay box look and music to start new videos from.
struct Template: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var createdAt: Date
    var texts: [TextBox]
    var captionStyle: CaptionStyle
    /// Older templates have neither.
    var look: OverlayLook?
    var music: [Sound]?
}

/// JSON files in ~/Library/Application Support/CUT/{Drafts,Templates}.
enum Store {
    private static func folder(_ name: String) -> URL {
        let base = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                                 appropriateFor: nil, create: true))
            ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Library/Application Support")
        let dir = base.appendingPathComponent("CUT/\(name)", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private static let encoder: JSONEncoder = {
        let e = JSONEncoder()
        e.dateEncodingStrategy = .iso8601
        e.outputFormatting = [.prettyPrinted, .sortedKeys]
        return e
    }()

    private static let decoder: JSONDecoder = {
        let d = JSONDecoder()
        d.dateDecodingStrategy = .iso8601
        return d
    }()

    private static func load<T: Decodable>(_ dir: String) -> [T] {
        let url = folder(dir)
        let files = (try? FileManager.default.contentsOfDirectory(at: url, includingPropertiesForKeys: nil)) ?? []
        return files.filter { $0.pathExtension == "json" }.compactMap { f in
            (try? Data(contentsOf: f)).flatMap { try? decoder.decode(T.self, from: $0) }
        }
    }

    private static func write<T: Encodable>(_ value: T, _ dir: String, _ id: String) {
        guard let data = try? encoder.encode(value) else { return }
        try? data.write(to: folder(dir).appendingPathComponent("\(id).json"), options: .atomic)
    }

    private static func remove(_ dir: String, _ id: String) {
        try? FileManager.default.removeItem(at: folder(dir).appendingPathComponent("\(id).json"))
    }

    static func drafts() -> [Draft] { (load("Drafts") as [Draft]).sorted { $0.updatedAt > $1.updatedAt } }
    static func save(_ draft: Draft) { write(draft, "Drafts", draft.id) }
    static func delete(_ draft: Draft) { remove("Drafts", draft.id) }

    static func templates() -> [Template] { (load("Templates") as [Template]).sorted { $0.createdAt > $1.createdAt } }
    static func save(_ template: Template) { write(template, "Templates", template.id) }
    static func delete(_ template: Template) { remove("Templates", template.id) }
}
