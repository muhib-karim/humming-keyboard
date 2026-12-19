import HummingCore
import SwiftUI

/// Animated Atelier Rose orb with measured radial bars, halo, and spinner shared by iOS app and keyboard.
struct VoiceOrbView: View {
    var phase: DictationSession.Phase
    var levels: [Float]
    var level: Float
    var actionLabel: String
    var diameter: CGFloat = 112
    var onTap: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var isListening: Bool { phase == .listening }
    private var isAnimating: Bool { phase == .listening || phase == .preparing || phase == .finishing }

    var body: some View {
        Button(action: onTap) {
            ZStack {
                TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: reduceMotion || !isAnimating)) { timeline in
                    let t = timeline.date.timeIntervalSinceReferenceDate
                    Canvas { ctx, size in
                        drawOrb(in: &ctx, size: size, time: t)
                    }
                }
                Image(systemName: iconName)
                    .font(.system(size: diameter * (isListening ? 0.23 : 0.27), weight: .semibold))
                    .foregroundColor(.white)
            }
            .frame(width: diameter, height: diameter)
            .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .disabled(phase == .finishing)
        .accessibilityLabel(actionLabel)
    }

    private var iconName: String {
        switch phase {
        case .listening: return "stop.fill"
        case .preparing: return "xmark"
        case .finishing: return "hourglass"
        case .unavailable: return "arrow.clockwise"
        case .idle: return "mic.fill"
        }
    }

    private func drawOrb(in ctx: inout GraphicsContext, size: CGSize, time: TimeInterval) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let orbR = diameter * 0.285
        let clampedLevel = CGFloat(min(1, max(0, level.isFinite ? level : 0)))
        let breath = CGFloat((sin(time * 2.3) + 1) * 0.5)

        if !reduceMotion {
            if isListening || phase == .preparing {
                let haloR = orbR * (1.18 + 0.26 * (isListening ? clampedLevel : 0) + 0.05 * breath)
                let haloRect = CGRect(x: center.x - haloR, y: center.y - haloR, width: haloR * 2, height: haloR * 2)
                ctx.fill(Path(ellipseIn: haloRect), with: .color(Brand.accent.opacity(0.15 + 0.08 * Double(clampedLevel))))
            }

            if isListening {
                let hasEnergy = levels.contains { $0.isFinite && $0 > 0.001 }
                if hasEnergy {
                    drawRadialBars(in: &ctx, center: center, orbR: orbR)
                } else {
                    let ringR = orbR + 4 + 4 * breath
                    let ringRect = CGRect(x: center.x - ringR, y: center.y - ringR, width: ringR * 2, height: ringR * 2)
                    ctx.stroke(Path(ellipseIn: ringRect), with: .color(Brand.accent.opacity(0.30 + 0.25 * Double(breath))), lineWidth: 2)
                }
            } else if phase == .preparing {
                let ringR = orbR + 4 + 4 * breath
                let ringRect = CGRect(x: center.x - ringR, y: center.y - ringR, width: ringR * 2, height: ringR * 2)
                ctx.stroke(Path(ellipseIn: ringRect), with: .color(Brand.accent.opacity(0.32 + 0.22 * Double(breath))), lineWidth: 2)
            } else if phase == .finishing {
                let ringR = orbR + 5
                let ringRect = CGRect(x: center.x - ringR, y: center.y - ringR, width: ringR * 2, height: ringR * 2)
                ctx.stroke(Path(ellipseIn: ringRect), with: .color(Brand.line), lineWidth: 3)
                let start = Angle.radians(time * 6.4)
                var arc = Path()
                arc.addArc(center: center, radius: ringR, startAngle: start, endAngle: start + .degrees(90), clockwise: false)
                ctx.stroke(arc, with: .color(Brand.accent), style: StrokeStyle(lineWidth: 3, lineCap: .round))
            }
        }

        let coreScale: CGFloat = (isListening && !reduceMotion) ? (1 + 0.04 * clampedLevel) : 1
        let coreR = orbR * coreScale
        let coreRect = CGRect(x: center.x - coreR, y: center.y - coreR, width: coreR * 2, height: coreR * 2)
        let gradient = Gradient(colors: [Brand.accent, Brand.accentStrong])
        ctx.fill(
            Path(ellipseIn: coreRect),
            with: .linearGradient(gradient, startPoint: CGPoint(x: coreRect.minX, y: coreRect.minY), endPoint: CGPoint(x: coreRect.maxX, y: coreRect.maxY))
        )
    }

    private func drawRadialBars(in ctx: inout GraphicsContext, center: CGPoint, orbR: CGFloat) {
        let count = VoiceWaveBuffer.barCount
        let r0 = orbR + 4
        let maxAdd = max(8, diameter * 0.13)
        let lineWidth: CGFloat = diameter < 100 ? 2.0 : 2.5
        let style = StrokeStyle(lineWidth: lineWidth, lineCap: .round)

        for i in 0..<count {
            let sampleIndex = levels.count - 1 - i
            let raw = (sampleIndex >= 0 && sampleIndex < levels.count) ? levels[sampleIndex] : 0
            let v = CGFloat(raw.isFinite ? min(1, max(0, raw)) : 0)
            let angle = -Double.pi / 2 + (2 * Double.pi * Double(i) / Double(count))
            let r1 = r0 + 2 + v * maxAdd
            let dx = CGFloat(cos(angle))
            let dy = CGFloat(sin(angle))
            var bar = Path()
            bar.move(to: CGPoint(x: center.x + r0 * dx, y: center.y + r0 * dy))
            bar.addLine(to: CGPoint(x: center.x + r1 * dx, y: center.y + r1 * dy))
            ctx.stroke(bar, with: .color(Brand.accent), style: style)
        }
    }
}
