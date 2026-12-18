/// Main-thread lifecycle shared by permission and recognition callbacks.
public struct DictationSession {
    public enum Phase: Equatable { case idle, preparing, listening, finishing, unavailable(String) }
    public private(set) var phase: Phase = .idle
    public private(set) var utterance = ""
    private var generation = 0

    public init() {}
    public var isActive: Bool { phase == .preparing || phase == .listening || phase == .finishing }
    public func accepts(_ ticket: Int) -> Bool { isActive && generation == ticket }

    public mutating func prepare() -> Int? {
        guard !isActive else { return nil }
        generation += 1; phase = .preparing; return generation
    }

    public mutating func nextChunk() -> Int? {
        guard phase == .preparing || phase == .listening else { return nil }
        if phase == .preparing { utterance = "" }
        generation += 1; phase = .listening; return generation
    }

    public mutating func beginFinishing() -> Int? {
        guard phase == .listening else { return nil }
        phase = .finishing; return generation
    }

    public func finishingText(for ticket: Int, final: String?, partial: String) -> String? {
        guard phase == .finishing, accepts(ticket) else { return nil }
        return final.flatMap { $0.contains { !$0.isWhitespace } ? $0 : nil } ?? partial
    }

    public mutating func append(_ raw: String) {
        guard phase == .listening || phase == .finishing else { return }
        utterance = utterance.isEmpty ? raw : utterance + " " + raw
    }

    public mutating func end(error: String? = nil, discard: Bool = false) {
        phase = error.map(Phase.unavailable) ?? .idle
        if discard { utterance = "" }
    }

    public static func validInput(sampleRate: Double, channels: UInt32) -> Bool {
        sampleRate.isFinite && sampleRate > 0 && channels > 0
    }
}
