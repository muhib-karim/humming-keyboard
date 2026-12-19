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

    func testVoiceWaveBufferPushesClampsAndResets() {
        var buffer = VoiceWaveBuffer()
        XCTAssertEqual(buffer.samples.count, VoiceWaveBuffer.barCount)
        XCTAssertEqual(buffer.current, 0)

        buffer.push(.nan)
        XCTAssertEqual(buffer.current, 0)
        buffer.push(.infinity)
        XCTAssertEqual(buffer.current, 0)
        buffer.push(-1.5)
        XCTAssertEqual(buffer.current, 0)
        buffer.push(2.5)
        XCTAssertEqual(buffer.current, 1)
        XCTAssertEqual(buffer.samples.last, 1)
        buffer.push(0.42)
        XCTAssertEqual(buffer.samples.count, VoiceWaveBuffer.barCount)
        XCTAssertEqual(buffer.samples[VoiceWaveBuffer.barCount - 2], 1)
        XCTAssertEqual(buffer.samples.last ?? 0, 0.42, accuracy: 0.0001)

        buffer.reset()
        XCTAssertEqual(buffer.current, 0)
        XCTAssertTrue(buffer.samples.allSatisfy { $0 == 0 })

        let demo = VoiceWaveBuffer.demoSamples()
        XCTAssertEqual(demo.count, VoiceWaveBuffer.barCount)
        XCTAssertTrue(demo.allSatisfy { $0 >= 0.22 && $0 <= 1 })
    }
}
