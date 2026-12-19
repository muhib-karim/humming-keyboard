import Foundation
import XCTest
@testable import HummingCore

final class DotScopeModelTests: XCTestCase {
    func testConstantsAndIdleReturnZero() {
        XCTAssertEqual(DotScopeModel.rows, 7)
        XCTAssertEqual(DotScopeModel.halfRows, 3)

        for col in 0..<12 {
            for rowOffset in -DotScopeModel.halfRows...DotScopeModel.halfRows {
                let alpha = DotScopeModel.dotAlpha(
                    col: col,
                    cols: 12,
                    rowOffset: rowOffset,
                    levels: [0.8, 0.9, 1.0],
                    tick: 4,
                    mode: .idle,
                    sweepPos: 0.5,
                    breath: 0.5
                )
                XCTAssertEqual(alpha, 0)
            }
        }
    }

    func testBoundsAndInvalidFloatSanitization() {
        XCTAssertEqual(
            DotScopeModel.dotAlpha(col: -1, cols: 10, rowOffset: 0, levels: [1], tick: 0, mode: .recording, sweepPos: 0, breath: 0),
            0
        )
        XCTAssertEqual(
            DotScopeModel.dotAlpha(col: 10, cols: 10, rowOffset: 0, levels: [1], tick: 0, mode: .recording, sweepPos: 0, breath: 0),
            0
        )
        XCTAssertEqual(
            DotScopeModel.dotAlpha(col: 0, cols: 0, rowOffset: 0, levels: [1], tick: 0, mode: .recording, sweepPos: 0, breath: 0),
            0
        )
        XCTAssertEqual(
            DotScopeModel.dotAlpha(col: 0, cols: 10, rowOffset: 4, levels: [1], tick: 0, mode: .recording, sweepPos: 0, breath: 0),
            0
        )

        let badInputs: [Float] = [.nan, .infinity, -.infinity, -5, 5]
        for bad in badInputs {
            for mode in [DotScopeMode.preparing, .recording, .processing] {
                let alpha = DotScopeModel.dotAlpha(
                    col: 2,
                    cols: 6,
                    rowOffset: 0,
                    levels: [bad, bad, bad],
                    tick: 3,
                    mode: mode,
                    sweepPos: bad,
                    breath: bad
                )
                XCTAssertTrue(alpha.isFinite)
                XCTAssertGreaterThanOrEqual(alpha, 0)
                XCTAssertLessThanOrEqual(alpha, 1)
            }
        }
    }

    func testRecordingMatchesExactWaveFormula() {
        let levels: [Float] = [0.2, 0.5, 0.9]
        let cols = 3
        let col = 2
        let tick = 5
        let rowOffset = 1

        let ripple: Float = 0.72 + 0.28 * sin(Float(col + tick) * 0.55)
        let span = Float(0.9) * 3.1 * ripple
        let lit = max(0, min(1, (span - Float(abs(rowOffset)) + 0.85) / 1.85))
        let expectedAlpha = (20.0 + 235.0 * lit) / 255.0

        let actual = DotScopeModel.dotAlpha(
            col: col,
            cols: cols,
            rowOffset: rowOffset,
            levels: levels,
            tick: tick,
            mode: .recording,
            sweepPos: 0,
            breath: 0
        )
        let mirror = DotScopeModel.dotAlpha(
            col: col,
            cols: cols,
            rowOffset: -rowOffset,
            levels: levels,
            tick: tick,
            mode: .recording,
            sweepPos: 0,
            breath: 0
        )
        XCTAssertEqual(actual, expectedAlpha, accuracy: 0.0001)
        XCTAssertEqual(actual, mirror, accuracy: 0.0001)
    }

    func testPreparingBreathesCenterRowOnly() {
        let low = DotScopeModel.dotAlpha(col: 4, cols: 10, rowOffset: 0, levels: [], tick: 0, mode: .preparing, sweepPos: 0, breath: 0)
        let high = DotScopeModel.dotAlpha(col: 4, cols: 10, rowOffset: 0, levels: [], tick: 0, mode: .preparing, sweepPos: 0, breath: 1)
        let outerLow = DotScopeModel.dotAlpha(col: 4, cols: 10, rowOffset: 2, levels: [], tick: 0, mode: .preparing, sweepPos: 0, breath: 0)
        let outerHigh = DotScopeModel.dotAlpha(col: 4, cols: 10, rowOffset: 2, levels: [], tick: 0, mode: .preparing, sweepPos: 0, breath: 1)

        XCTAssertGreaterThan(high, low)
        XCTAssertGreaterThan(low, outerLow)
        XCTAssertEqual(outerLow, outerHigh, accuracy: 0.0001)
    }

    func testProcessingSweepsHorizontallyAcrossColumns() {
        let peakAtStart = DotScopeModel.dotAlpha(col: 0, cols: 11, rowOffset: 0, levels: [], tick: 0, mode: .processing, sweepPos: 0.0, breath: 0)
        let midAtStart = DotScopeModel.dotAlpha(col: 5, cols: 11, rowOffset: 0, levels: [], tick: 0, mode: .processing, sweepPos: 0.0, breath: 0)
        let peakAtMid = DotScopeModel.dotAlpha(col: 5, cols: 11, rowOffset: 0, levels: [], tick: 0, mode: .processing, sweepPos: 0.5, breath: 0)
        let edgeAtMid = DotScopeModel.dotAlpha(col: 0, cols: 11, rowOffset: 0, levels: [], tick: 0, mode: .processing, sweepPos: 0.5, breath: 0)

        XCTAssertGreaterThan(peakAtStart, midAtStart)
        XCTAssertGreaterThan(peakAtMid, edgeAtMid)
        XCTAssertEqual(peakAtStart, peakAtMid, accuracy: 0.0001)
    }
}
