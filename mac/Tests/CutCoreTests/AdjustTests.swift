import Foundation
import Testing
@testable import CutCore

@Test func adjustKeepsItsRanges() {
    let a = Adjust(brightness: 3, contrast: -2, sharpen: -1, vignette: 1.5).clamped()
    #expect(a.brightness == 1 && a.contrast == -1 && a.sharpen == 0 && a.vignette == 1)
    #expect(Adjust().isPlain && !a.isPlain)
}

@Test func adjustSurvivesSavingAndOldOverlays() throws {
    // An overlay saved before colour settings existed.
    let json = """
    {"id":3,"url":"file:///a.mov","sourceMs":4000,"startMs":0,"endMs":2000,"frameRate":30,"width":1080,"height":1920,
     "atMs":500,"lane":0,"framing":{"quarterTurns":0,"angle":0,"zoom":1,"panX":0,"panY":0},
     "look":\(String(decoding: try JSONEncoder().encode(OverlayLook()), as: UTF8.self)),
     "soundDetached":false,"anchorMs":0}
    """
    let o = try JSONDecoder().decode(OverlayClip.self, from: Data(json.utf8))
    #expect(o.adjust.isPlain && o.anchorClip == nil)

    var clip = Clip(id: 1, url: URL(fileURLWithPath: "/a.mov"), sourceMs: 4000)
    clip.adjust = Adjust(brightness: 0.2, warmth: -0.5, vignette: 0.4)
    #expect(try JSONDecoder().decode(Clip.self, from: JSONEncoder().encode(clip)) == clip)
    // A partial set (say, from a newer draft missing one) fills in zeros.
    let partial = try JSONDecoder().decode(Adjust.self, from: Data(#"{"contrast":0.3}"#.utf8))
    #expect(partial == Adjust(contrast: 0.3))
}

@Test func splitHalvesKeepTheColour() {
    var clip = Clip(id: 1, url: URL(fileURLWithPath: "/a.mov"), sourceMs: 4000)
    clip.adjust = Adjust(saturation: -1)
    let halves = Timeline.split([clip], atMs: 2000, newId: 2)
    #expect(halves.count == 2 && halves.allSatisfy { $0.adjust == clip.adjust })
}
