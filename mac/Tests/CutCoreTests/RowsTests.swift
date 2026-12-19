import Foundation
import Testing
@testable import CutCore

private let a = URL(fileURLWithPath: "/a.mov")
private let song = URL(fileURLWithPath: "/song.m4a")

private func music(_ id: Int64, at: Int64, length: Int64, lane: Int) -> Sound {
    Sound(id: id, url: song, sourceMs: 60_000, startMs: 0, endMs: length, atMs: at, lane: lane)
}

@Test func aLanesMuteFollowsItWhenALaneBelowCloses() {
    var e = EditState(clips: [Clip(id: 1, url: a, sourceMs: 10_000)],
                      sounds: [music(2, at: 0, length: 1000, lane: 0), music(3, at: 0, length: 1000, lane: 1)])
    e.mutedLanes = [1]
    // Lane 0 empties: lane 1 closes down to 0 and keeps its mute.
    e.sounds.removeAll { $0.id == 2 }
    let settled = e.settled()
    #expect(settled.sounds[0].lane == 0)
    #expect(settled.mutedLanes == [0])
    #expect(settled.gain(settled.sounds[0]) == 0)
    // A lane that empties takes its mute with it.
    var gone = settled
    gone.sounds = []
    #expect(gone.settled().mutedLanes.isEmpty)
}

@Test func rowMutesSilenceWithoutTouchingPieces() throws {
    var e = EditState(clips: [Clip(id: 1, url: a, sourceMs: 10_000)],
                      overlays: [OverlayClip(id: 2, url: a, sourceMs: 10_000, endMs: 1000, atMs: 0, lane: 0)])
    #expect(e.gain(e.clips[0]) == 1 && e.gain(e.overlays[0]) == 1)
    e.mainMuted = true
    e.mutedLines = [0]
    #expect(e.gain(e.clips[0]) == 0 && e.gain(e.overlays[0]) == 0)
    #expect(!e.clips[0].muted && !e.overlays[0].muted)
    #expect(try JSONDecoder().decode(EditState.self, from: JSONEncoder().encode(e)) == e)
}

@Test func overlaysSavedBeforeTheyHadSoundStaySilent() throws {
    var o = OverlayClip(id: 3, url: a, sourceMs: 4000, endMs: 2000)
    var json = try JSONSerialization.jsonObject(with: JSONEncoder().encode(o)) as! [String: Any]
    json.removeValue(forKey: "volume")
    json.removeValue(forKey: "muted")
    let old = try JSONDecoder().decode(OverlayClip.self, from: JSONSerialization.data(withJSONObject: json))
    #expect(old.muted && old.gain == 0)
    o.volume = 1.5
    #expect(try JSONDecoder().decode(OverlayClip.self, from: JSONEncoder().encode(o)) == o)
    #expect(o.gain == 1.5)
}

@Test func freezeSplitsAndPutsASilentStillBetween() {
    let clips = [Clip(id: 1, url: a, sourceMs: 10_000, startMs: 0, endMs: 6000)]
    let (next, at) = Timeline.freeze(clips, atMs: 2000, stillId: 5, splitId: 6)!
    #expect(at == 1)
    #expect(next.map(\.id) == [1, 5, 6])
    #expect(next[0].endMs == 2000 && next[2].startMs == 2000)
    let still = next[1]
    #expect(still.isStill && still.freezeMs == 2000 && still.lengthMs == 3000 && still.gain == 0)
    #expect(Timeline.totalMs(next) == 9000)
    // Near the start of a clip it goes before it, no sliver split off.
    let (early, i) = Timeline.freeze(clips, atMs: 100, stillId: 5, splitId: 6)!
    #expect(i == 0 && early.map(\.id) == [5, 1])
    // A still trims like a clip, out to a minute.
    let longer = Timeline.trim(next, 1, startMs: still.startMs, endMs: still.startMs + 90_000)
    #expect(longer[1].lengthMs == Clip.maxStillMs)
}

@Test func aDuplicatedClipWithDetachedSoundGetsItsOwnLinkedSound() {
    let c = Clip(id: 1, url: a, sourceMs: 10_000, startMs: 0, endMs: 2000, soundDetached: true)
    let s = Sound(id: 2, url: a, sourceMs: 10_000, startMs: 0, endMs: 2000, atMs: 0, from: 1, linked: true)
    let e = EditState(clips: [c], sounds: [s])
    let next = e.reclipped(Timeline.duplicate(e.clips, 0, newId: 3), base: e)
    #expect(next.clips.map(\.id) == [1, 3])
    let copy = next.sounds.first { $0.from == 3 }
    #expect(copy?.linked == true && copy?.atMs == 2000)
}

@Test func copiesTakeTheFirstFreeLaneUpwards() {
    let lane = Lanes.freeFrom(0, [music(1, at: 0, length: 1000, lane: 0), music(2, at: 1000, length: 1000, lane: 1)],
                              atMs: 500, untilMs: 1500)
    #expect(lane == 2)
}
