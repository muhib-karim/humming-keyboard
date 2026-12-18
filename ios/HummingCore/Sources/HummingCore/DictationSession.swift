/// Main-thread lifecycle shared by permission and recognition callbacks. Each async step has
/// its own ticket: a stopped or replaced step can never restart the mic or restore cleared text.
public struct DictationSession {
    public enum Phase: Equatable { case idle, preparing, listening, finishing, unavailable(String) }

    public private(set) var phase: Phase = .idle
    public private(set) var utterance = ""
    private var generation = 0

    public init() {}

    public var isActive: Bool { phase == .preparing || phase == .listening || phase == .finishing }

    public mutating func prepare() -> Int? {
        guard !isActive else { return nil }
        generation += 1
        phase = .preparing
        return generation
    }

    public func accepts(_ ticket: Int) -> Bool { isActive && generation == ticket }

    /// Reset the recording only after a successful start, not on a failed permission prompt
    /// or when the recognizer rolls over into a new chunk of the same recording.
    public mutating func nextChunk() -> Int? {
        guard phase == .preparing || phase == .listening else { return nil }
        if phase == .preparing { utterance = "" }
        generation += 1
        phase = .listening
        return generation
    }

    /// Stop accepting audio but keep this recognizer's ticket valid while it drains the last chunk.
    public mutating func beginFinishing() -> Int? {
        guard phase == .listening else { return nil }
        phase = .finishing
        return generation
    }

    /// Final text wins over a hypothesis. nil instead of an empty result signals a stale callback/timer.
    public func finishingText(for ticket: Int, final: String?, partial: String) -> String? {
        guard phase == .finishing, accepts(ticket) else { return nil }
        return final.flatMap { text in text.contains { !$0.isWhitespace } ? text : nil } ?? partial
    }

    public mutating func append(_ raw: String) {
        guard phase == .listening || phase == .finishing else { return }
        utterance = utterance.isEmpty ? raw : utterance + " " + raw
    }

    public mutating func end(error: String? = nil, discard: Bool = false) {
        phase = error.map(Phase.unavailable) ?? .idle
        if discard { utterance = "" }
    }

    /// AVAudioEngine can expose a disabled input during a route change. Never install a
    /// microphone tap for a zero-rate or zero-channel format.
    public static func validInput(sampleRate: Double, channels: UInt32) -> Bool {
        sampleRate.isFinite && sampleRate > 0 && channels > 0
    }
}
