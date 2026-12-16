import CoreGraphics
import Foundation
import Testing
@testable import CutCore

// Ported from :core's CaptionsTest, FrameTest, TextsTest and HistoryTest.

private func w(_ t: String, _ s: Int64, _ e: Int64) -> Word { Word(t, s, e) }
/// "a b c d e f g", one word every 300 ms, no pauses.
private let steady = "a b c d e f g".split(separator: " ").enumerated().map { i, t in
    w(String(t), Int64(i) * 300, Int64(i) * 300 + 250)
}

@Test func placeTurnsClipSecondsIntoTimelineMs() {
    let placed = Captions.place([RawWord(" Hi", 0.5, 0.9), RawWord(" ", 1, 1.1), RawWord("there.", 1.2, 9)],
                                offsetMs: 10_000, lengthMs: 2000)
    #expect(placed == [w("Hi", 10_500, 10_900), w("there.", 11_200, 12_000)])
}

@Test func chunkKeepsLinesWithinRange() {
    #expect(Captions.chunk(steady, perLine: 1, firstId: 1).map(\.text) == ["a b c d e", "f g"])
    #expect(Captions.chunk(steady, perLine: 0, firstId: 1).map(\.text) == ["a b c", "d e f", "g"])
}

@Test func chunkBreaksAtPausesAndSentences() {
    let words = [w("Hi", 0, 300), w("everyone.", 300, 800), w("Today", 900, 1100), w("I", 1100, 1200), w("show", 2500, 2800)]
    #expect(Captions.chunk(words, perLine: 1, firstId: 1).map(\.text) == ["Hi everyone.", "Today I", "show"])
}

@Test func lineHoldsUntilNextButNotAcrossPause() {
    let words = [w("one", 0, 400), w("two", 400, 800), w("three", 900, 1200), w("four", 5000, 5400)]
    let lines = Captions.chunk(words, perLine: 0, firstId: 1)
    #expect(lines.map { [$0.startMs, $0.endMs] } == [[0, 1500], [5000, 5700]])
}

@Test func spokenWordIsLastStarted() {
    let c = Captions.chunk(steady, perLine: 1, firstId: 1)[0]
    #expect(c.spoken(at: 0) == 0)
    #expect(c.spoken(at: 700) == 2)
    #expect(Caption(id: 1, words: steady, startMs: 100, endMs: 2000).spoken(at: 50) == -1)
}

@Test func retypeSplitMergeTrim() {
    let c = [Caption(id: 1, words: [w("this", 1000, 1400), w("gimmo", 1400, 2000)], startMs: 1000, endMs: 2200)]
    #expect(Captions.retype(c, id: 1, text: " This  Gymno is ")[0].words == [w("This", 1000, 1400), w("Gymno", 1400, 1800), w("is", 1800, 2200)])

    let two = [Caption(id: 1, words: Array(steady.prefix(4)), startMs: 0, endMs: 1200),
               Caption(id: 2, words: Array(steady.dropFirst(4)), startMs: 1200, endMs: 2100)]
    #expect(Captions.split(two, id: 1, at: 2, newId: 3).map(\.text) == ["a b", "c d", "e f g"])
    #expect(Captions.split(two, id: 1, at: 0, newId: 3) == two)
    #expect(Captions.mergeUp(two, id: 2).map(\.text) == ["a b c d e f g"])

    let gaps = [Caption(id: 1, words: [], startMs: 0, endMs: 1000), Caption(id: 2, words: [], startMs: 1500, endMs: 2500),
                Caption(id: 3, words: [], startMs: 3000, endMs: 4000)]
    let t = Captions.trim(gaps, id: 2, startMs: 200, endMs: 3900, totalMs: 10_000)[1]
    #expect([t.startMs, t.endMs] == [1000, 3000])
}

@Test func plainFramingFillsAndCentres() {
    // A landscape 1920×1080 into 1080×1920: scaled to the height, centred.
    let t = Frame.transform(display: CGSize(width: 1920, height: 1080), Framing(), out: CGSize(width: 1080, height: 1920))
    let mid = CGPoint(x: 960, y: 540).applying(t)
    #expect(abs(mid.x - 540) < 0.01 && abs(mid.y - 960) < 0.01)
    let top = CGPoint(x: 960, y: 0).applying(t)
    #expect(abs(top.y) < 0.01)
}

@Test func windowStaysInsideAndPanClamps() {
    let f = Frame.panBy(1920, 1080, Framing(), outX: 10_000, outY: 0)
    #expect(f.panX == 1)
    #expect(Frame.panBy(1080, 1920, Framing(), outX: 0, outY: 500).panY == 0)
    let w = Frame.window(1920, 1080, Framing(zoom: 2))
    #expect(abs(w.boxH - 540) < 0.01)
    #expect(Frame.angle(0.6) == 0)
    #expect(Frame.angle(12.26) == 12.5)
    #expect(Frame.angle(99) == 45)
}

@Test func quarterTurnPortraitBecomesLandscapeFill() {
    // A portrait clip turned a quarter: it's now landscape, so the window is the full height.
    let w = Frame.window(1080, 1920, Framing(quarterTurns: 1))
    #expect(abs(w.boxH - 1080) < 0.01)
}

@Test func textRules() {
    var texts = Texts.add([], id: 1, atMs: 9000, totalMs: 10_000)
    #expect([texts[0].startMs, texts[0].endMs] == [9000, 10_000])
    texts = Texts.update(texts, id: 1) { $0.size = 9; $0.x = -3 }
    #expect(texts[0].size == Texts.maxSize && texts[0].x == 0)
    texts = Texts.add([], id: 1, atMs: 0, totalMs: 10_000)
    #expect(Texts.split(texts, id: 1, atMs: 1000, newId: 2).map(\.startMs) == [0, 1000])
    #expect(Texts.split(texts, id: 1, atMs: 100, newId: 2) == texts)
    #expect(Texts.moveTo(texts, id: 1, startMs: 9000, totalMs: 10_000)[0].startMs == 7000)
    #expect(Texts.fit(Texts.copy(texts, id: 1, newId: 2, totalMs: 10_000), totalMs: 2000).map(\.endMs) == [2000])
}

@Test func historyGroupsKeyedRuns() {
    var h = History<Int>(limit: 2)
    h.changed(0, 1, key: "drag")
    h.changed(1, 2, key: "drag")
    #expect(h.count == 1)
    h.endSession()
    h.changed(2, 3)
    h.changed(3, 4)
    #expect(h.count == 2)
    #expect(h.undo() == 3)
    h.changed(3, 3)
    #expect(h.count == 1)
    h.forgetIfBack(to: 2)
    #expect(!h.canUndo)
}

private func clip(_ id: Int64, _ name: String, _ ms: Int64) -> Clip {
    Clip(id: id, url: URL(fileURLWithPath: "/\(name).mov"), sourceMs: ms)
}

@Test func captionsFollowReorderedClips() {
    let a = clip(1, "a", 2000), b = clip(2, "b", 3000)
    let lines = [Caption(id: 1, words: [w("hi", 500, 900)], startMs: 500, endMs: 1200),
                 Caption(id: 2, words: [w("there", 2500, 2900)], startMs: 2500, endMs: 3200)]
    let moved = Captions.follow(lines, from: [a, b], to: [b, a])
    // b now plays first: "there" (0.5 s into b) is at 0.5 s; "hi" moves after b's 3 s.
    #expect(moved.map(\.text) == ["there", "hi"])
    #expect(moved.map(\.startMs) == [500, 3500])
}

@Test func captionsFollowTrimsSplitsAndDeletes() {
    let a = clip(1, "a", 4000)
    let lines = [Caption(id: 1, words: [w("one", 500, 900)], startMs: 500, endMs: 1000),
                 Caption(id: 2, words: [w("two", 2500, 2900)], startMs: 2500, endMs: 3000)]
    // The first second trimmed off: "one" stays at 0.5 s of nothing → gone; "two" moves 1 s earlier.
    let trimmed = Captions.follow(lines, from: [a], to: Timeline.trim([a], 0, startMs: 1000, endMs: 4000))
    #expect(trimmed.map(\.text) == ["two"])
    #expect(trimmed[0].startMs == 1500)
    // A split changes nothing on screen.
    let split = Timeline.split([a], atMs: 2000, newId: 5)
    #expect(Captions.follow(lines, from: [a], to: split) == lines)
    // Deleting the second half takes its line with it.
    #expect(Captions.follow(lines, from: split, to: [split[0]]).map(\.text) == ["one"])
}
