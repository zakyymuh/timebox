import Foundation
import Testing
@testable import CutCore

private let a = URL(fileURLWithPath: "/a.mov")

@Test func aRightTrimAtTheShortestStopsInsteadOfSlidingBack() {
    let clips = [Clip(id: 1, url: a, sourceMs: 10_000, startMs: 4000, endMs: 6000)]
    // The end handle dragged far left: the start stays, the clip is the shortest.
    let c = Timeline.trim(clips, 0, startMs: 4000, endMs: 1000, right: true)[0]
    #expect(c.startMs == 4000 && c.endMs == 4000 + Timeline.minClipMs)
    // The left handle still gives way at the shortest without moving the end.
    let l = Timeline.trim(clips, 0, startMs: 9000, endMs: 6000)[0]
    #expect(l.endMs == 6000 && l.startMs == 6000 - Timeline.minClipMs)

    let t = TextBox(id: 2, text: "hi", startMs: 3000, endMs: 5000, x: 0.5, y: 0.5, size: 0.05, font: 0, weight: 0, color: 0, background: 0)
    let trimmed = Texts.trim([t], id: 2, startMs: 3000, endMs: 0, totalMs: 10_000, right: true)[0]
    #expect(trimmed.startMs == 3000 && trimmed.endMs == 3000 + Texts.minMs)

    let lines = [Caption(id: 3, words: [Word("a", 2000, 2500)], startMs: 2000, endMs: 4000)]
    let cap = Captions.trim(lines, id: 3, startMs: 2000, endMs: 0, totalMs: 10_000, right: true)[0]
    #expect(cap.startMs == 2000 && cap.endMs == 2000 + Captions.minMs)
}

@Test func oldCaptionStylesKeepTheirPresetSpot() throws {
    let json = #"{"font":0,"weight":2,"box":false,"color":4294967295,"highlight":4294827079,"highlightOn":true,"position":0,"perLine":1}"#
    let s = try JSONDecoder().decode(CaptionStyle.self, from: Data(json.utf8))
    #expect(s.x == 0.5 && s.y == 0.2 && s.effect == SpokenEffect.none)
    var moved = s
    moved.x = 0.3
    moved.y = 0.6
    moved.effect = SpokenEffect.pop
    #expect(try JSONDecoder().decode(CaptionStyle.self, from: JSONEncoder().encode(moved)) == moved)
    moved.preset(2)
    #expect(moved.x == 0.5 && moved.y == 0.74)
}

@Test func aLinesOwnLookAndChangesToAll() {
    var shared = CaptionStyle()
    var own = shared
    own.color = 0xFFFF_0000
    own.effect = SpokenEffect.pill
    own.x = 0.1   // where it sits never comes from a line
    let line = Caption(id: 1, words: [Word("hi", 0, 100)], startMs: 0, endMs: 500, style: own)
    let look = shared.look(for: line)
    #expect(look.color == 0xFFFF_0000 && look.effect == SpokenEffect.pill && look.x == 0.5)
    // A font change to all lines reaches the line too, keeping its colour.
    var next = shared
    next.font = Fonts.bebas
    let carried = own.carrying(from: shared, to: next)
    #expect(carried.font == Fonts.bebas && carried.color == 0xFFFF_0000)
    shared = next
    #expect(!carried.sameLook(shared))
    // Splitting and following keep a line's look.
    let two = Caption(id: 1, words: [Word("a", 0, 100), Word("b", 200, 300)], startMs: 0, endMs: 500, style: own)
    let split = Captions.split([two], id: 1, at: 1, newId: 2)
    #expect(split.allSatisfy { $0.style == own })
}

@Test func reversingFlipsTimesAndKeepsThingsInPlace() {
    let c = Clip(id: 1, url: a, sourceMs: 10_000, startMs: 2000, endMs: 5000, soundDetached: true)
    let f = c.flipped()
    #expect(f.reversed && f.startMs == 5000 && f.endMs == 8000 && f.lengthMs == c.lengthMs)
    #expect(f.flipped() == c)
    let o = OverlayClip(id: 2, url: a, sourceMs: 10_000, endMs: 1000, atMs: 1000, anchorClip: 1, anchorMs: 3000)
    let s = Sound(id: 3, url: a, sourceMs: 10_000, startMs: 2000, endMs: 5000, atMs: 0, from: 1, linked: true)
    let e = EditState(clips: [c], overlays: [o], sounds: [s])
    let r = e.flippingClip(1)
    #expect(r.clips[0].reversed)
    // The overlay stays 1 s into the clip; the linked sound flips with it.
    #expect(r.overlays[0].atMs == 1000 && r.overlays[0].anchorMs == 6000)
    #expect(r.sounds[0].reversed && r.sounds[0].startMs == 5000 && r.sounds[0].endMs == 8000)
    #expect(r.flippingClip(1) == e)
    // Old drafts have no `reversed`.
    let data = try! JSONEncoder().encode(c)
    var json = try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    json.removeValue(forKey: "reversed")
    #expect(try! JSONDecoder().decode(Clip.self, from: JSONSerialization.data(withJSONObject: json)).reversed == false)
}
