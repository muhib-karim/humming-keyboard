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
