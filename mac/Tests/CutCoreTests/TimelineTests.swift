import Foundation
import Testing
@testable import CutCore

private func clip(_ id: Int64, _ sourceMs: Int64, _ start: Int64 = 0, _ end: Int64? = nil) -> Clip {
    Clip(id: id, url: URL(fileURLWithPath: "/u\(id)"), sourceMs: sourceMs, startMs: start, endMs: end)
}

private let three = [clip(1, 5_000), clip(2, 3_000, 1_000, 3_000), clip(3, 4_000)]

@Test func totalAndStartsAddUpTrimmedLengths() {
    #expect(Timeline.totalMs(three) == 11_000)
    #expect(Timeline.startOf(three, 0) == 0)
    #expect(Timeline.startOf(three, 1) == 5_000)
    #expect(Timeline.startOf(three, 2) == 7_000)
}

@Test func moveReordersAndIgnoresBadPositions() {
    #expect(Timeline.move(three, from: 2, to: 0).map(\.id) == [3, 1, 2])
    #expect(Timeline.move(three, from: 0, to: 1).map(\.id) == [2, 1, 3])
    #expect(Timeline.move(three, from: 0, to: 5) == three)
}

@Test func removeDropsOneClip() {
    #expect(Timeline.remove(three, 1).map(\.id) == [1, 3])
    #expect(Timeline.remove(three, -1) == three)
}

@Test func trimClampsToTheSource() {
    let c = Timeline.trim(three, 0, startMs: -500, endMs: 9_000)[0]
    #expect(c.startMs == 0 && c.endMs == 5_000)
}

@Test func trimKeepsAMinimumLengthStartGivesWay() {
    let c = Timeline.trim(three, 0, startMs: 4_900, endMs: 5_000)[0]
    #expect(c.startMs == 5_000 - Timeline.minClipMs && c.endMs == 5_000)
}

@Test func trimOnASourceShorterThanTheMinimumKeepsTheWholeSource() {
    let c = Timeline.trim([clip(1, 200)], 0, startMs: 50, endMs: 100)[0]
    #expect(c.startMs == 0 && c.endMs == 200)
}

@Test func locateMapsTimelineTimeIntoTheRightSource() {
    #expect(Timeline.locate(three, 0) == Spot(0, 0))
    #expect(Timeline.locate(three, 4_999) == Spot(0, 4_999))
    #expect(Timeline.locate(three, 5_000) == Spot(1, 1_000))
    #expect(Timeline.locate(three, 7_500) == Spot(2, 500))
    #expect(Timeline.locate(three, 99_000) == Spot(2, 4_000))
    #expect(Timeline.locate([], 0) == nil)
}

@Test func splitMakesTwoClipsThatPlayTheSameFootage() {
    let out = Timeline.split(three, atMs: 6_000, newId: 9)
    #expect(out.map(\.id) == [1, 2, 9, 3])
    #expect(out[1].startMs == 1_000 && out[1].endMs == 2_000)
    #expect(out[2].startMs == 2_000 && out[2].endMs == 3_000)
    #expect(Timeline.totalMs(out) == Timeline.totalMs(three))
}

@Test func splitTooCloseToAnEdgeDoesNothing() {
    #expect(Timeline.split(three, atMs: 5_100, newId: 9) == three)
    #expect(Timeline.split(three, atMs: 6_900, newId: 9) == three)
}

@Test func exportIs60FpsOnlyWhenEveryClipIs() {
    var sixty = clip(1, 1_000); sixty.frameRate = 59.94
    var thirty = clip(2, 1_000); thirty.frameRate = 30
    #expect(ExportSpec.frameRate([sixty, sixty]) == 60)
    #expect(ExportSpec.frameRate([sixty, thirty]) == 30)
    #expect(ExportSpec.frameRate([]) == 30)
}
