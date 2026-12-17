import Foundation

/// Reduces an audio buffer to one display value without storing any samples.
public enum MicrophoneLevel {
    /// Normalized RMS amplitude. -60 dBFS is the display floor and -12 dBFS fills the meter.
    /// Sample stride lets callers pick one channel from an interleaved buffer.
    public static func displayValue(_ samples: UnsafeBufferPointer<Float>, sampleStride: Int = 1) -> Float {
        guard !samples.isEmpty, sampleStride > 0 else { return 0 }
        var squares = 0.0
        var count = 0
        for i in stride(from: 0, to: samples.count, by: sampleStride) {
            let sample = Double(samples[i])
            guard sample.isFinite else { continue }
            squares += sample * sample
            count += 1
        }
        guard count > 0, squares > 0 else { return 0 }
        let db = 20 * log10((squares / Double(count)).squareRoot())
        return Float(min(1, max(0, (db + 60) / 48)))
    }
}
