import Foundation
import Testing
@testable import CutCore

private let a = URL(fileURLWithPath: "/a.mov")
private let b = URL(fileURLWithPath: "/b.mov")
private let song = URL(fileURLWithPath: "/song.m4a")

private func clip(_ id: Int64, _ url: URL, _ start: Int64, _ end: Int64, detached: Bool = false) -> Clip {
    Clip(id: id, url: url, sourceMs: 10_000, startMs: start, endMs: end, soundDetached: detached)
}

private func music(_ id: Int64, at: Int64, length: Int64, lane: Int = 0) -> Sound {
    Sound(id: id, url: song, sourceMs: 60_000, startMs: 0, endMs: length, atMs: at, lane: lane)
}

@Test func overlappingPiecesGoToNewLanesAndEmptyLanesClose() {
    let settled = Lanes.settle([music(1, at: 0, length: 2000), music(2, at: 1000, length: 2000), music(3, at: 5000, length: 500, lane: 4)])
    #expect(settled.map(\.lane) == [0, 1, 2])
}

@Test func theDroppedPieceKeepsItsLane() {
    let settled = Lanes.settle([music(1, at: 0, length: 2000), music(2, at: 1000, length: 2000)], first: 2)
    #expect(settled.map(\.lane) == [1, 0])
}

@Test func trimKeepsInsideSourceAndVideo() {
    let s = [Sound(id: 1, url: song, sourceMs: 3000, startMs: 1000, endMs: 2000, atMs: 500)]
    // Left edge back past the source start stops at it.
    let left = Lanes.trim(s, id: 1, fromMs: -2000, untilMs: 1500, totalMs: 10_000)[0]
    #expect([left.atMs, left.startMs, left.endMs] == [0, 500, 2000])
    // Right edge past the video end stops there.
    let right = Lanes.trim(s, id: 1, fromMs: 500, untilMs: 9000, totalMs: 2500)[0]
    #expect([right.atMs, right.startMs, right.endMs] == [500, 1000, 3000])
}

@Test func fitCutsAndDropsPastTheEnd() {
    let fitted = Lanes.fit([music(1, at: 0, length: 5000), music(2, at: 4900, length: 500)], totalMs: 3000)
    #expect(fitted.map(\.id) == [1])
    #expect(fitted[0].untilMs == 3000)
}

@Test func linkedSoundFollowsItsClipAndGoesWithIt() {
    let old = [clip(1, a, 0, 4000), clip(2, b, 0, 3000, detached: true)]
    let sound = Sound(id: 10, url: b, sourceMs: 10_000, startMs: 0, endMs: 3000, atMs: 4000, from: 2, linked: true)
    // Reordered and trimmed: the sound sits under the clip again.
    var moved = Timeline.move(old, from: 1, to: 0)
    moved = Timeline.trim(moved, 0, startMs: 500, endMs: 3000)
    let followed = Pieces.follow([sound], clips: moved, overlays: [], oldClips: old, nextId: 20)
    #expect(followed.count == 1)
    #expect([followed[0].atMs, followed[0].startMs, followed[0].endMs] == [0, 500, 3000])
    // Deleted with its clip.
    #expect(Pieces.follow([sound], clips: [old[0]], overlays: [], oldClips: old, nextId: 20).isEmpty)
    // Unlinked sound stays put.
    var free = sound
    free.linked = false
    #expect(Pieces.follow([free], clips: [old[0]], overlays: [], oldClips: old, nextId: 20) == [free])
}

@Test func splittingADetachedClipGivesTheNewHalfItsSound() {
    let old = [clip(1, a, 0, 4000, detached: true)]
    let sound = Sound(id: 10, url: a, sourceMs: 10_000, startMs: 0, endMs: 4000, atMs: 0, lane: 0, volume: 0.5, from: 1, linked: true)
    let split = Timeline.split(old, atMs: 1500, newId: 11)
    let followed = Pieces.follow([sound], clips: split, overlays: [], oldClips: old, nextId: 12)
    #expect(followed.map { [$0.from!, $0.atMs, $0.startMs, $0.endMs] } == [[1, 0, 0, 1500], [11, 1500, 1500, 4000]])
    #expect(followed[1].volume == 0.5)
}

@Test func overlayStaysWithTheFootageItIsAnchoredTo() {
    let old = [clip(1, a, 0, 4000), clip(2, b, 0, 4000)]
    // Anchored 1 s into clip 2, which starts at 4 s.
    let o = OverlayClip(id: 5, url: a, sourceMs: 10_000, endMs: 2000, atMs: 5000, anchorClip: 2, anchorMs: 1000)
    // Clip 1 trimmed by a second: the overlay comes a second earlier.
    let trimmed = Timeline.trim(old, 0, startMs: 1000, endMs: 4000)
    #expect(Pieces.follow([o], from: old, to: trimmed)[0].atMs == 4000)
    // Clips swapped: it's now 1 s in.
    #expect(Pieces.follow([o], from: old, to: Timeline.move(old, from: 1, to: 0))[0].atMs == 1000)
    // Its moment trimmed off the start of clip 2: it holds to the new start.
    let cut = Timeline.trim(old, 1, startMs: 2000, endMs: 4000)
    let held = Pieces.follow([o], from: old, to: cut)[0]
    #expect([held.atMs, held.anchorMs] == [4000, 2000])
    // Clip 2 deleted: so is the overlay.
    #expect(Pieces.follow([o], from: old, to: [old[0]]).isEmpty)
    // Clip 2 split before the anchor: it re-anchors to the second half.
    let split = Timeline.split(old, atMs: 4500, newId: 9)
    let re = Pieces.follow([o], from: old, to: split)[0]
    #expect(re.anchorClip == 9)
    #expect(re.atMs == 5000)
}

@Test func reclippedKeepsEverythingTogether() {
    var e = EditState(clips: [clip(1, a, 0, 4000, detached: true), clip(2, b, 0, 4000)])
    e.sounds = [Sound(id: 10, url: a, sourceMs: 10_000, startMs: 0, endMs: 4000, atMs: 0, from: 1, linked: true),
                music(11, at: 0, length: 8000)]
    e.overlays = [OverlayClip(id: 12, url: b, sourceMs: 10_000, endMs: 3000, atMs: 4500, anchorClip: 2, anchorMs: 500)]
    let next = e.reclipped(Timeline.move(e.clips, from: 1, to: 0), base: e)
    #expect(next.overlays[0].atMs == 500)
    #expect(next.sounds.first { $0.id == 10 }?.atMs == 4000)
    // The music didn't move, and the detached sound bumped to a lane of its own.
    #expect(next.sounds.first { $0.id == 11 }?.atMs == 0)
    #expect(Set(next.sounds.map(\.lane)) == [0, 1])
}

@Test func soundFadesNeverOverlap() {
    var s = music(1, at: 0, length: 3000)
    s.fadeInMs = 3000
    s.fadeOutMs = 3000
    let c = Pieces.clampFades(s)
    #expect(c.fadeInMs + c.fadeOutMs == 3000)
}

@Test func overlayBoxAndFades() {
    var o = OverlayClip(id: 1, url: a, sourceMs: 10_000, endMs: 4000, width: 1920, height: 1080, atMs: 1000)
    o.look = OverlayLook(x: 0.5, y: 0.5, size: 0.5, fadeInMs: 1000, fadeOutMs: 500)
    let box = o.box(in: CGSize(width: 1080, height: 1920))
    #expect(box.width == 540)
    #expect(abs(box.height - 303.75) < 0.01)
    #expect(o.opacity(at: 1500) == 0.5)
    #expect(o.opacity(at: 3000) == 1)
    #expect(o.opacity(at: 4750) == 0.5)
    #expect(o.opacity(at: 900) == 0)
    // Turned a quarter, the box stands up.
    o.framing.quarterTurns = 1
    #expect(o.box(in: CGSize(width: 1080, height: 1920)).height > 540)
}

@Test func magnetSnapsToTheSafeZoneNearItsLines() {
    // A box whose left edge is just inside the left line snaps onto it.
    let w = 0.2, h = 0.05
    let near = SafeZone.magnet(x: SafeZone.left + w / 2 + 0.005, y: 0.5, w: w, h: h, reachX: 0.01, reachY: 0.01)
    #expect(abs(near.x - (SafeZone.left + w / 2)) < 1e-9)
    #expect(near.snapped == [.left])
    // Far from every line: untouched.
    let far = SafeZone.magnet(x: 0.5, y: 0.5, w: w, h: h, reachX: 0.01, reachY: 0.01)
    #expect(far.snapped.isEmpty && far.x == 0.5)
    // Below the bottom line it reads as outside.
    #expect(SafeZone.outside(x: 0.5, y: 0.9, w: w, h: h) == [.bottom])
}

@Test func oldDraftsStillOpen() throws {
    let json = """
    {"clips":[{"id":1,"url":"file:///a.mov","sourceMs":1000,"startMs":0,"endMs":1000,"frameRate":30,"width":1080,
    "height":1920,"framing":{"quarterTurns":0,"angle":0,"zoom":1,"panX":0,"panY":0},"volume":1,"muted":false}],
    "texts":[],"captions":[],"captionStyle":{"font":0,"weight":2,"box":false,"color":4294967295,"highlight":4294827079,
    "highlightOn":true,"position":2,"perLine":1}}
    """
    let e = try JSONDecoder().decode(EditState.self, from: Data(json.utf8))
    #expect(e.clips[0].soundDetached == false)
    #expect(e.clips[0].adjust.isPlain)
    #expect(e.overlays.isEmpty && e.sounds.isEmpty && e.look == nil)
    // And round-trips with the new fields.
    var n = e
    n.sounds = [music(5, at: 0, length: 500)]
    #expect(try JSONDecoder().decode(EditState.self, from: JSONEncoder().encode(n)) == n)
}
