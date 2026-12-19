import Foundation

/// Reduces an audio buffer to one display value (-60 dBFS..=-12 dBFS) without retaining samples.
public enum MicrophoneLevel {
    public static func displayValue(_ samples: UnsafeBufferPointer<Float>, sampleStride: Int = 1) -> Float {
        guard !samples.isEmpty, sampleStride > 0 else { return 0 }
        var squares = 0.0, count = 0
        for i in stride(from: 0, to: samples.count, by: sampleStride) {
            let sample = Double(samples[i])
            guard sample.isFinite else { continue }
            squares += sample * sample; count += 1
        }
        guard count > 0, squares > 0 else { return 0 }
        let db = 20 * log10((squares / Double(count)).squareRoot())
        return Float(min(1, max(0, (db + 60) / 48)))
    }
}

/// Fixed-length trailing ring of sanitized microphone levels for the radial voice orb.
public struct VoiceWaveBuffer: Equatable, Sendable {
    public static let barCount = 32
    public private(set) var samples: [Float]
    public private(set) var current: Float = 0

    public init() {
        samples = Array(repeating: 0, count: Self.barCount)
    }

    public mutating func push(_ rawLevel: Float) {
        let clamped = rawLevel.isFinite ? min(1, max(0, rawLevel)) : 0
        current = clamped
        if samples.count >= Self.barCount {
            samples.removeFirst(samples.count - Self.barCount + 1)
        }
        samples.append(clamped)
    }

    public mutating func reset() {
        samples = Array(repeating: 0, count: Self.barCount)
        current = 0
    }

    /// Deterministic non-zero waveform used only in simulator UI-test fixtures.
    public static func demoSamples() -> [Float] {
        (0..<barCount).map { i in
            let wave = abs(sin(Double(i) * 0.55))
            let weight = 0.5 + 0.5 * Double((i * 37) % 11) / 10.0
            return Float(min(1, max(0.22, 0.22 + 0.64 * wave * weight)))
        }
    }
}
