import HummingCore
import SwiftUI

/// 7-row scrolling Atelier Rose Garnet dot-matrix waveform shared by the iOS app and keyboard strip.
struct DotScopeView: View {
    var phase: DictationSession.Phase
    var levels: [Float]
    var tick: Int = 0

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var mode: DotScopeMode {
        switch phase {
        case .idle, .unavailable: return .idle
        case .preparing: return .preparing
        case .listening: return .recording
        case .finishing: return .processing
        }
    }

    private var isAnimating: Bool {
        mode == .preparing || mode == .recording || mode == .processing
    }

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: reduceMotion || !isAnimating)) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate
            Canvas { ctx, size in
                guard !reduceMotion, mode != .idle else { return }
                let step: CGFloat = 5
                let radius: CGFloat = 1
                let cols = max(1, Int(size.width / step))
                let usedWidth = CGFloat(cols - 1) * step
                let startX = (size.width - usedWidth) * 0.5
                let centerY = size.height * 0.5
                let breath = Float((sin(t * 2.4) + 1) * 0.5)
                let rawSweep = Float((t * 0.9).truncatingRemainder(dividingBy: 1.0))
                let sweepPos = rawSweep < 0 ? rawSweep + 1 : rawSweep
                let effectiveTick = mode == .recording ? (tick > 0 ? tick : Int(t * 20)) : 0

                for col in 0..<cols {
                    let x = startX + CGFloat(col) * step
                    for rowOffset in -DotScopeModel.halfRows...DotScopeModel.halfRows {
                        let y = centerY + CGFloat(rowOffset) * step
                        guard y - radius >= 0, y + radius <= size.height else { continue }
                        let alpha = DotScopeModel.dotAlpha(
                            col: col,
                            cols: cols,
                            rowOffset: rowOffset,
                            levels: levels,
                            tick: effectiveTick,
                            mode: mode,
                            sweepPos: sweepPos,
                            breath: breath
                        )
                        guard alpha > 0.004 else { continue }
                        let rect = CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2)
                        ctx.fill(Path(ellipseIn: rect), with: .color(Brand.accent.opacity(Double(alpha))))
                    }
                }
            }
        }
        .accessibilityHidden(true)
    }
}
