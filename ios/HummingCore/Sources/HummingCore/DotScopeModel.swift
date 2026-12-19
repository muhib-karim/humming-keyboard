import Foundation

/// Active rendering mode for the 7-row scrolling Atelier dot-matrix waveform.
public enum DotScopeMode: Int, Sendable {
    case idle = 0
    case preparing = 1
    case recording = 2
    case processing = 3
}

/// Deterministic 7-row dot-matrix waveform math matching Android and Rust (`rust/humming-core/src/dot_scope.rs`).
public enum DotScopeModel {
    public static let rows = 7
    public static let halfRows = 3

    /// Returns a sanitized opacity in `[0, 1]` for the dot at `(col, rowOffset)`.
    public static func dotAlpha(
        col: Int,
        cols: Int,
        rowOffset: Int,
        levels: [Float],
        tick: Int,
        mode: DotScopeMode,
        sweepPos: Float,
        breath: Float
    ) -> Float {
        guard cols > 0, col >= 0, col < cols, abs(rowOffset) <= halfRows else {
            return 0
        }

        let alpha: Float
        switch mode {
        case .idle:
            return 0

        case .preparing:
            let b = clampUnit(breath)
            let y = abs(rowOffset)
            if y == 0 {
                alpha = (26.0 + 110.0 * (0.35 + 0.65 * b)) / 255.0
            } else if y == 1 {
                alpha = (14.0 + 36.0 * b) / 255.0
            } else {
                alpha = 12.0 / 255.0
            }

        case .recording:
            let sampleIndex = levels.count - cols + col
            let rawLevel = (sampleIndex >= 0 && sampleIndex < levels.count) ? levels[sampleIndex] : 0
            let level = clampUnit(rawLevel)
            let ripple: Float = 0.72 + 0.28 * sin(Float(col &+ tick) * 0.55)
            let span = level * 3.1 * ripple
            let lit: Float
            if rowOffset == 0 {
                lit = 0.35 + 0.65 * clampUnit(level * ripple)
            } else {
                lit = clampUnit((span - Float(abs(rowOffset)) + 0.85) / 1.85)
            }
            alpha = (20.0 + 235.0 * lit) / 255.0

        case .processing:
            let s = clampUnit(sweepPos)
            let x = cols > 1 ? Float(col) / Float(cols - 1) : 0.5
            var dist = abs(x - s)
            dist = min(dist, 1.0 - dist)
            let width: Float = 0.18
            let glow = exp(-(dist * dist) / (2.0 * width * width))
            let y = Float(abs(rowOffset))
            let rowFalloff = max(0, 1.0 - y * 0.35)
            let base: Float = rowOffset == 0 ? 36.0 / 255.0 : 14.0 / 255.0
            alpha = base + (210.0 / 255.0) * glow * rowFalloff
        }

        return clampUnit(alpha)
    }

    private static func clampUnit(_ value: Float) -> Float {
        guard value.isFinite else { return 0 }
        return min(1, max(0, value))
    }
}
