import Foundation

/// Undo steps for an edit: each step is the whole edit as it was before one change. A run of
/// changes with the same non-nil key (typing in one text, one drag) is a single step until
/// `endSession`. Steps past `limit` fall off the old end.
public struct History<T: Equatable> {
    private var steps: [T] = []
    private var openKey: String?
    public let limit: Int

    public init(limit: Int = 50) { self.limit = limit }

    public var canUndo: Bool { !steps.isEmpty }
    public var count: Int { steps.count }

    /// The edit went from `before` to `after`. Nothing is recorded when nothing changed.
    public mutating func changed(_ before: T, _ after: T, key: String? = nil) {
        guard before != after else { return }
        if let key, key == openKey { return }
        steps.append(before)
        if steps.count > limit { steps.removeFirst() }
        openKey = key
    }

    /// The current run of changes is over (mouse up, field left).
    public mutating func endSession() { openKey = nil }

    /// The edit as it was before the last step, or nil when there is nothing to undo.
    public mutating func undo() -> T? {
        openKey = nil
        return steps.popLast()
    }

    /// The last step's change was taken back some other way (an empty text box dropped): forget it.
    public mutating func forgetIfBack(to current: T) {
        if steps.last == current { steps.removeLast() }
        openKey = nil
    }

    public mutating func clear() {
        steps.removeAll()
        openKey = nil
    }
}

/// Everything one undo step brings back.
public struct EditState: Equatable, Codable, Sendable {
    public var clips: [Clip]
    public var texts: [TextBox]
    public var captions: [Caption]
    public var captionStyle: CaptionStyle

    public init(clips: [Clip] = [], texts: [TextBox] = [], captions: [Caption] = [], captionStyle: CaptionStyle = CaptionStyle()) {
        self.clips = clips
        self.texts = texts
        self.captions = captions
        self.captionStyle = captionStyle
    }

    /// The next free id across clips, texts and captions.
    public var nextId: Int64 {
        ((clips.map(\.id) + texts.map(\.id) + captions.map(\.id)).max() ?? 0) + 1
    }
}
