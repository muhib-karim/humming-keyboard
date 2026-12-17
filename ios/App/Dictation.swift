import AVFoundation
import Combine
import Foundation
import HummingCore
import Speech

/// Offline dictation with Apple's on-device speech recogniser (`requiresOnDeviceRecognition`): audio never leaves
/// the phone, and when the on-device model is missing Humming says so instead of falling back to a server.
/// Each recognition request is restarted as it ends, so there is no length limit. Every finished phrase goes
/// through Humming's clean-up (the same rules as Android and desktop); accuracy mode turns on the strict rules.
final class Dictation: ObservableObject {
    static let languageName = "English (US)"
    private static let speechLocale = Locale(identifier: "en-US")
    private static let finishGrace: TimeInterval = 2

    @Published private var session = DictationSession()
    var phase: DictationSession.Phase { session.phase }
    var canClear: Bool { !committed.isEmpty || !partial.isEmpty || !session.utterance.isEmpty }
    @Published var committed = ""
    @Published var partial = ""

    // Keep list markers and sentence punctuation until commands from later chunks have been applied.
    private var transcript = ""

    weak var settings: AppSettings?

    private let engine = AVAudioEngine()
    private let recognizer = SFSpeechRecognizer(locale: Dictation.speechLocale)
    private let lock = NSLock()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var hasTap = false
    private var activatedAudio = false
    private var failures = 0
    private var finishTimeout: DispatchWorkItem?
    #if DEBUG && targetEnvironment(simulator)
    private var demoTimer: Timer?
    private var demoFinalOnStop: String?
    #endif

    // The audio tap publishes just a scalar. SwiftUI consumes it on its own short timer;
    // it never runs UI work or retains the live buffer on the audio thread.
    private let levelLock = NSLock()
    private var peakLevel: Float?

    func takeMicrophoneLevel() -> Float? {
        levelLock.lock()
        defer {
            peakLevel = nil
            levelLock.unlock()
        }
        return peakLevel
    }

    private func measureMicrophone(_ buffer: AVAudioPCMBuffer) {
        guard let channel = buffer.floatChannelData?[0],
              buffer.frameLength > 0, buffer.stride > 0 else { return }
        let stride = buffer.stride
        let count = (Int(buffer.frameLength) - 1) * stride + 1
        let samples = UnsafeBufferPointer(start: channel, count: count)
        let level = MicrophoneLevel.displayValue(samples, sampleStride: stride)
        guard levelLock.try() else { return }
        peakLevel = max(peakLevel ?? 0, level)
        levelLock.unlock()
    }

    func toggle() {
        switch phase {
        case .preparing: stop()
        case .listening: finish()
        case .finishing: break
        case .idle, .unavailable: start()
        }
    }

    func clear() {
        // The recognizer reports cumulative text. Merely blanking the view would bring
        // discarded words back on the very next partial or final result.
        stop(discard: true)
        committed = ""
        transcript = ""
        SharedStore.latestDictation = ""
        SharedStore.latestUtterance = ""
    }

    private func start() {
        guard let ticket = session.prepare() else { return }
        SFSpeechRecognizer.requestAuthorization { [weak self] status in
            DispatchQueue.main.async {
                guard let self = self, self.session.accepts(ticket) else { return }
                guard status == .authorized else {
                    self.stop(error: "Speech recognition is off for Humming. Turn it on in Settings > Privacy & Security > Speech Recognition.")
                    return
                }
                AVAudioSession.sharedInstance().requestRecordPermission { [weak self] ok in
                    DispatchQueue.main.async {
                        guard let self = self, self.session.accepts(ticket) else { return }
                        guard ok else {
                            self.stop(error: "Microphone access is off for Humming. Turn it on in Settings > Privacy & Security > Microphone.")
                            return
                        }
                        self.begin()
                    }
                }
            }
        }
    }

    private func availableOfflineRecognizer() -> SFSpeechRecognizer? {
        guard let rec = recognizer, rec.supportsOnDeviceRecognition else {
            stop(error: "On-device English (US) dictation isn’t supported on this device right now. Check the Dictation options in Settings > General > Keyboard. Humming won’t switch to online recognition.")
            return nil
        }
        guard rec.isAvailable else {
            stop(error: "On-device dictation is temporarily unavailable. Try again in a moment. Humming won’t switch to online recognition.")
            return nil
        }
        return rec
    }

    private func begin() {
        guard availableOfflineRecognizer() != nil else { return }
        do {
            let audio = AVAudioSession.sharedInstance()
            // .duckOthers is not supported for a record-only session.
            try audio.setCategory(.record, mode: .measurement, options: [])
            try audio.setActive(true)
            activatedAudio = true
            let input = engine.inputNode
            let hardware = input.inputFormat(forBus: 0)
            let format = input.outputFormat(forBus: 0)
            guard audio.isInputAvailable,
                  DictationSession.validInput(sampleRate: hardware.sampleRate, channels: hardware.channelCount),
                  DictationSession.validInput(sampleRate: format.sampleRate, channels: format.channelCount) else {
                stop(error: "No microphone is available. Check the audio input, then tap the mic to try again.")
                return
            }
            _ = takeMicrophoneLevel()
            input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
                guard let self = self else { return }
                self.lock.lock()
                let r = self.request
                self.lock.unlock()
                r?.append(buffer)
                self.measureMicrophone(buffer)
            }
            hasTap = true
            engine.prepare()
            try engine.start()
            failures = 0
            startTask()
        } catch {
            stop(error: "Couldn't start the microphone: \(error.localizedDescription)")
        }
    }

    private func startTask() {
        // The framework honors requiresOnDeviceRecognition only while the recognizer
        // supports it, so recheck on every chunk, not just when opening the microphone.
        let newRecording = phase == .preparing
        guard session.isActive, let rec = availableOfflineRecognizer(),
              let ticket = session.nextChunk() else { return }
        if newRecording { SharedStore.latestUtterance = "" }
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true
        req.requiresOnDeviceRecognition = true
        req.addsPunctuation = true
        // Hints are the written forms only ("cube cuddle -> kubectl" hints "kubectl").
        if let lines = settings?.customWords, !lines.isEmpty { req.contextualStrings = TextCleanup.vocabulary(lines).terms }
        lock.lock()
        request = req
        lock.unlock()
        var heard = false
        task = rec.recognitionTask(with: req) { [weak self] result, error in
            DispatchQueue.main.async {
                guard let self = self, self.session.accepts(ticket) else { return }
                if self.phase == .finishing {
                    // Finalize this chunk exactly once; no new recognition task after Stop.
                    if result?.isFinal == true {
                        self.finishRecording(ticket: ticket, final: result?.bestTranscription.formattedString)
                    } else {
                        if let latest = result?.bestTranscription.formattedString, !latest.isEmpty {
                            self.partial = latest
                        }
                        if error != nil { self.finishRecording(ticket: ticket) }
                    }
                    return
                }
                if let r = result {
                    heard = true
                    let s = r.bestTranscription.formattedString
                    if r.isFinal { self.commit(s) } else { self.partial = s }
                }
                let ended = error != nil || (result?.isFinal ?? false)
                guard ended else { return }
                if !self.partial.isEmpty { self.commit(self.partial) }
                self.failures = heard ? 0 : self.failures + 1
                if self.failures >= 3 {
                    self.stop(error: "On-device recognition stopped responding. Tap the mic to try again.")
                } else {
                    self.startTask()   // keep going: no length limit
                }
            }
        }
    }

    private func finish() {
        guard let ticket = session.beginFinishing() else { return }
        releaseMicrophone()
        #if DEBUG && targetEnvironment(simulator)
        demoTimer?.invalidate()
        demoTimer = nil
        if let final = demoFinalOnStop {
            demoFinalOnStop = nil
            scheduleFinish(ticket: ticket, delay: Self.finishGrace, final: final)
            return
        }
        #endif
        guard let task else {
            finishRecording(ticket: ticket)
            return
        }
        scheduleFinish(ticket: ticket, delay: Self.finishGrace)
        task.finish()
    }

    private func scheduleFinish(ticket: Int, delay: TimeInterval, final: String? = nil) {
        let work = DispatchWorkItem { [weak self] in self?.finishRecording(ticket: ticket, final: final) }
        finishTimeout = work
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
    }

    private func finishRecording(ticket: Int, final: String? = nil) {
        guard let text = session.finishingText(for: ticket, final: final, partial: partial) else { return }
        partial = text
        stop()
    }

    private func stop(error: String? = nil, discard: Bool = false) {
        finishTimeout?.cancel()
        finishTimeout = nil
        #if DEBUG && targetEnvironment(simulator)
        demoTimer?.invalidate()
        demoTimer = nil
        demoFinalOnStop = nil
        #endif
        if !discard, !partial.isEmpty { commit(partial) }
        partial = ""
        session.end(error: error, discard: discard)
        releaseMicrophone()
        task?.cancel()
        task = nil
    }

    private func releaseMicrophone() {
        if hasTap {
            engine.stop()
            engine.inputNode.removeTap(onBus: 0)
            hasTap = false
        }
        lock.lock()
        let previous = request
        request = nil
        lock.unlock()
        _ = takeMicrophoneLevel()
        previous?.endAudio()
        if activatedAudio {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            activatedAudio = false
        }
    }

    private func commit(_ raw: String) {
        partial = ""
        let vocab = TextCleanup.vocabulary(settings?.customWords ?? [])
        committed = TextCleanup.appendChunk(raw, to: &transcript, clean: settings?.cleanMode ?? true,
                                            dictionary: vocab.terms, strict: settings?.accuracyMode ?? false,
                                            fillers: settings?.removeFillers ?? true, replacements: vocab.replacements,
                                            devVocab: settings?.cleanMode ?? true,
                                            locale: Self.speechLocale.identifier)
        SharedStore.latestDictation = committed
        session.append(raw)
        SharedStore.latestUtterance = session.utterance
    }

    #if DEBUG && targetEnvironment(simulator)
    // MARK: CI screenshots (the simulator has no microphone)

    func demo(committed: String, partial: String, listening: Bool = false) {
        self.committed = committed
        transcript = committed
        self.partial = partial
        session.end()
        if listening {
            _ = session.prepare()
            _ = session.nextChunk()
        }
    }

    func demoDelayedFinal() {
        demo(committed: "", partial: "Meet at four", listening: true)
        demoFinalOnStop = "Meet at 4pm on Friday."
    }

    func demoFinishingScreen() {
        demo(committed: "", partial: "Meet at 4pm on Friday", listening: true)
        _ = session.beginFinishing()
    }

    func demoRecoveryScreen() {
        demo(committed: "Meet at 4pm on Friday.", partial: "")
        session.end(error: "Microphone access is off for Humming. Turn it on in Settings > Privacy & Security > Microphone.")
    }

    /// Plays a spoken sentence word by word, then the cleaned result, for the walkthrough recording.
    func demoWalkthrough() {
        let spoken = "um so I was like thinking we could meet at 3 no 4pm on Friday".split(separator: " ").map(String.init)
        var i = 0
        committed = ""
        transcript = ""
        partial = ""
        session.end()
        demoTimer?.invalidate()
        demoTimer = Timer.scheduledTimer(withTimeInterval: 0.35, repeats: true) { [weak self] t in
            guard let self = self else { t.invalidate(); return }
            if i == 0 {
                _ = self.session.prepare()
                _ = self.session.nextChunk()
            }
            if i < spoken.count {
                self.partial = spoken[0...i].joined(separator: " ")
            } else if i == spoken.count + 2 {
                self.commit("Um, so, I was, like, thinking we could meet at 3, no, 4pm on Friday")
                self.session.end()
                t.invalidate()
            }
            i += 1
        }
    }
    #endif
}
