import XCTest
@testable import HummingCore

final class MicrophoneLevelTests: XCTestCase {
    private func meter(_ samples: [Float], stride: Int = 1) -> Float {
        samples.withUnsafeBufferPointer { MicrophoneLevel.displayValue($0, sampleStride: stride) }
    }

    func testSilenceAndInvalidInputStayFlat() {
        XCTAssertEqual(meter([]), 0)
        XCTAssertEqual(meter([0, 0, 0]), 0)
        XCTAssertEqual(meter([.nan, .infinity, -.infinity, 0]), 0)
        XCTAssertEqual(meter([1], stride: 0), 0)
        XCTAssertEqual(meter([0.0001, -0.0001]), 0)
    }

    func testMeterFollowsAmplitudeAndClipsAtFullScale() {
        XCTAssertEqual(meter([0.01, -0.01]), 20 / 48, accuracy: 0.0001)
        XCTAssertGreaterThan(meter([0.1, 0.1]), meter([0.01, 0.01]))
        XCTAssertEqual(meter([1, -1]), 1)
    }

    func testInterleavedChannelDoesNotBleedIntoMeter() {
        XCTAssertEqual(meter([0, 1, 0, 1, 0], stride: 2), 0)
        XCTAssertEqual(meter([0.1, 1, -0.1, -1, 0.1], stride: 2), meter([0.1, -0.1, 0.1]))
        XCTAssertEqual(meter([.nan, 0.01]), meter([0.01]))
    }
}
