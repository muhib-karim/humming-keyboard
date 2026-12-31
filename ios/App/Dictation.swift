import AVFoundation
import Combine
import Foundation
import HummingCore
import Speech
import UIKit

/// On-device dictation via `SFSpeechRecognizer(requiresOnDeviceRecognition: true)`. Never falls back to a server.
final class Dictation: ObservableObject {
    static let languageName = "English (US)"
    private static let speechLocale = Locale(identifier: "en-US")
    private static let finishGrace: TimeInterval = 2

    @Published private var session = DictationSession()
    var phase: DictationSession.Phase { session.phase }
    var canClear: Bool { !committed.isEmpty || !partial.isEmpty || !session.utterance.isEmpty }
    @Published var committed = ""
    @Published var partial = ""
    @Published var waveLevels: [Float] = Array(repeating: 0, count: VoiceWaveBuffer.barCount)
    @Published var currentLevel: Float = 0
    @Published var levelTick: Int = 0

    private var transcript = ""
    weak var settings: AppSettings?
    private let engine = AVAudioEngine(), recognizer = SFSpeechRecognizer(locale: Dictation.speechLocale), lock = NSLock(), levelLock = NSLock()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var hasTap = false, activatedAudio = false, failures = 0
    private var finishTimeout: DispatchWorkItem?
    private var peakLevel: Float?
    private var waveBuffer = VoiceWaveBuffer()
    private var levelTimer: Timer?
    private let tinyQueue = DispatchQueue(label: "com.humming.tinyasr.dictation")
    private var tinyPcm: [Float] = []
    private var tinyLock = NSLock()
    private var tinyTimer: Timer?
    private var tinyMode = false
    private var tinyBusy = false
    private var observers: [NSObjectProtocol] = []
    #if DEBUG && targetEnvironment(simulator)
    private var demoTimer: Timer?
    private var demoFinalOnStop: String?
    #endif

    init() {
        let center = NotificationCenter.default
        observers = [
            center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
                let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
                guard raw == AVAudioSession.InterruptionType.began.rawValue else { return }
                DispatchQueue.main.async { [weak self] in
                    guard let self = self else { return }
                    if self.phase == .listening { self.finish() }
                    else if self.phase == .preparing { self.stop() }
                }
            },
            center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
                let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
                guard raw == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue else { return }
                DispatchQueue.main.async { [weak self] in
                    guard let self = self else { return }
                    if self.phase == .listening { self.finish() }
                }
            },
            center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
                DispatchQueue.main.async { [weak self] in
                    guard let self = self else { return }
                    if self.phase == .listening { self.finish() }
                    else if self.phase == .preparing { self.stop() }
                }
            },
        ]
    }

    deinit {
        observers.forEach(NotificationCenter.default.removeObserver)
    }

    private func withLock<T>(_ l: NSLock, _ body: () -> T) -> T { l.lock(); defer { l.unlock() }; return body() }
    private func onMainIfActive(_ ticket: Int, _ body: @escaping (Dictation) -> Void) {
        DispatchQueue.main.async { [weak self] in guard let self = self, self.session.accepts(ticket) else { return }; body(self) }
    }
    func takeMicrophoneLevel() -> Float? { withLock(levelLock) { let v = peakLevel; peakLevel = nil; return v } }

    private var tinyPack: TinyAsrPack? {
        guard let pack = TinyAsrCatalog.pack(settings?.tinyAsrPackId), TinyAsrModelStore.isInstalled(pack) else { return nil }
        return pack
    }

    /// The language label shown in the dictation screen and settings.
    var languageLabel: String {
        guard let pack = tinyPack else { return Dictation.languageName }
        return pack.label.replacingOccurrences(of: " · TinyASR", with: "")
    }

    private func measureMicrophone(_ buffer: AVAudioPCMBuffer) {
        guard let channel = buffer.floatChannelData?[0], buffer.frameLength > 0, buffer.stride > 0 else { return }
        let level = MicrophoneLevel.displayValue(UnsafeBufferPointer(start: channel, count: (Int(buffer.frameLength) - 1) * buffer.stride + 1), sampleStride: buffer.stride)
        guard levelLock.try() else { return }
        peakLevel = max(peakLevel ?? 0, level); levelLock.unlock()
    }

    func toggle() {
        #if DEBUG && targetEnvironment(simulator)
        if Demo.mode == "keyboard" {
            if phase == .listening {
                let text = partial.isEmpty ? "Meet at 4pm on Friday." : partial
                commit(text)
                stop()
            } else {
                demo(committed: committed, partial: "Meet at 4pm on Friday.", listening: true)
            }
            return
        }
        #endif
        switch phase {
        case .preparing: stop()
        case .listening: finish()
        case .finishing: break
        case .idle, .unavailable: start()
        }
    }

    func startFromKeyboardHandoff() {
        switch phase {
        case .idle, .unavailable: start()
        case .preparing, .listening, .finishing: break
        }
    }

    func cancelCurrent() {
        stop(discard: true)
    }

    func clear() {
        stop(discard: true); committed = ""; transcript = ""; SharedStore.latestDictation = ""; SharedStore.latestUtterance = ""
    }

    private func start() {
        guard let ticket = session.prepare() else { return }
        tinyMode = tinyPack != nil
        if tinyMode {
            AVAudioSession.sharedInstance().requestRecordPermission { [weak self] ok in
                self?.onMainIfActive(ticket) { d in
                    guard ok else { d.stop(error: "Microphone access is off for Humming. Turn it on in Settings > Privacy & Security > Microphone."); return }
                    d.begin()
                }
            }
            return
        }
        SFSpeechRecognizer.requestAuthorization { [weak self] status in
            self?.onMainIfActive(ticket) { d in
                guard status == .authorized else { d.stop(error: "Speech recognition is off for Humming. Turn it on in Settings > Privacy & Security > Speech Recognition."); return }
                AVAudioSession.sharedInstance().requestRecordPermission { [weak d] ok in
                    d?.onMainIfActive(ticket) { d in
                        guard ok else { d.stop(error: "Microphone access is off for Humming. Turn it on in Settings > Privacy & Security > Microphone."); return }
                        d.begin()
                    }
                }
            }
        }
    }

    private func availableOfflineRecognizer() -> SFSpeechRecognizer? {
        guard let rec = recognizer, rec.supportsOnDeviceRecognition else {
            stop(error: "On-device English (US) dictation isn’t supported on this device right now. Check the Dictation options in Settings > General > Keyboard. Humming won’t switch to online recognition."); return nil
        }
        guard rec.isAvailable else {
            stop(error: "On-device dictation is temporarily unavailable. Try again in a moment. Humming won’t switch to online recognition."); return nil
        }
        return rec
    }

    private func begin() {
        if !tinyMode { guard availableOfflineRecognizer() != nil else { return } }
        do {
            let audio = AVAudioSession.sharedInstance()
            try audio.setCategory(.record, mode: .measurement, options: []); try audio.setActive(true); activatedAudio = true
            let input = engine.inputNode, hw = input.inputFormat(forBus: 0), fmt = input.outputFormat(forBus: 0)
            guard audio.isInputAvailable,
                  DictationSession.validInput(sampleRate: hw.sampleRate, channels: hw.channelCount),
                  DictationSession.validInput(sampleRate: fmt.sampleRate, channels: fmt.channelCount) else {
                stop(error: "No microphone is available. Check the audio input, then tap the mic to try again."); return
            }
            _ = takeMicrophoneLevel()
            input.installTap(onBus: 0, bufferSize: 1024, format: fmt) { [weak self] buffer, _ in
                guard let self = self else { return }
                if self.tinyMode { self.appendTiny(buffer) } else { self.withLock(self.lock) { self.request }?.append(buffer) }
                self.measureMicrophone(buffer)
            }
            hasTap = true; engine.prepare(); try engine.start(); failures = 0; startLevelTimer()
            if tinyMode { startTinyTimer() } else { startTask() }
        } catch { stop(error: "Couldn't start the microphone: \(error.localizedDescription)") }
    }

    private func startLevelTimer() {
        levelTimer?.invalidate()
        waveBuffer.reset()
        waveLevels = waveBuffer.samples
        currentLevel = 0
        levelTick = 0
        levelTimer = Timer.scheduledTimer(withTimeInterval: 0.032, repeats: true) { [weak self] _ in
            guard let self = self else { return }
            guard let next = self.takeMicrophoneLevel() else { return }
            self.waveBuffer.push(next)
            self.waveLevels = self.waveBuffer.samples
            self.currentLevel = self.waveBuffer.current
            self.levelTick = self.levelTick == Int.max ? 1 : self.levelTick + 1
        }
    }

    private func appendTiny(_ buffer: AVAudioPCMBuffer) {
        guard let data = buffer.floatChannelData?[0], buffer.frameLength > 0, buffer.stride > 0 else { return }
        let frames = Int(buffer.frameLength), stride = buffer.stride
        var mono = [Float](repeating: 0, count: frames)
        for i in 0..<frames { mono[i] = data[i * stride] }
        let rate = buffer.format.sampleRate
        let pcm = rate == 16_000 ? mono : Dictation.resample16k(mono, from: rate)
        withLock(tinyLock) { tinyPcm.append(contentsOf: pcm) }
    }

    private static func resample16k(_ input: [Float], from rate: Double) -> [Float] {
        guard rate > 0, rate != 16_000, !input.isEmpty else { return input }
        let outCount = max(1, Int(Double(input.count) * 16_000 / rate))
        var out = [Float](repeating: 0, count: outCount)
        let step = rate / 16_000
        for i in 0..<outCount {
            let pos = Double(i) * step
            let idx = Int(pos)
            let frac = Float(pos - Double(idx))
            let a = input[min(idx, input.count - 1)], b = input[min(idx + 1, input.count - 1)]
            out[i] = a + (b - a) * frac
        }
        return out
    }

    private func startTinyTimer() {
        tinyTimer?.invalidate()
        tinyTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in self?.refreshTinyPartial() }
    }

    /// Drafts the text heard so far while the user is still speaking (one re-decode a second, skipped when busy).
    private func refreshTinyPartial() {
        guard tinyMode, phase == .listening, !tinyBusy, let pack = tinyPack else { return }
        let snapshot = withLock(tinyLock) { tinyPcm }
        guard snapshot.count >= 4_000 else { return }
        let phrases = TextCleanup.vocabulary(settings?.customWords ?? []).terms
        tinyBusy = true
        tinyQueue.async { [weak self] in
            let text = (try? TinyAsrRuntime.shared.engine(for: pack))?.transcribe(pcm: snapshot, phrases: phrases) ?? ""
            DispatchQueue.main.async {
                guard let self = self else { return }
                self.tinyBusy = false
                if self.tinyMode, self.phase == .listening, !text.isEmpty { self.partial = text }
            }
        }
    }

    private func finishTiny(ticket: Int) {
        tinyTimer?.invalidate(); tinyTimer = nil
        let snapshot = withLock(tinyLock) { tinyPcm }
        guard !snapshot.isEmpty, let pack = tinyPack else { finishRecording(ticket: ticket); return }
        let phrases = TextCleanup.vocabulary(settings?.customWords ?? []).terms
        tinyQueue.async { [weak self] in
            let text = (try? TinyAsrRuntime.shared.engine(for: pack))?.transcribe(pcm: snapshot, phrases: phrases) ?? ""
            DispatchQueue.main.async {
                self?.onMainIfActive(ticket) { d in d.finishRecording(ticket: ticket, final: text) }
            }
        }
    }

    private func startTask() {
        let newRecording = phase == .preparing
        guard session.isActive, let rec = availableOfflineRecognizer(), let ticket = session.nextChunk() else { return }
        if newRecording { SharedStore.latestUtterance = "" }
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true; req.requiresOnDeviceRecognition = true; req.addsPunctuation = true
        if let lines = settings?.customWords, !lines.isEmpty { req.contextualStrings = TextCleanup.vocabulary(lines).terms }
        withLock(lock) { request = req }
        var heard = false
        task = rec.recognitionTask(with: req) { [weak self] result, error in
            self?.onMainIfActive(ticket) { d in
                if d.phase == .finishing {
                    if result?.isFinal == true { d.finishRecording(ticket: ticket, final: result?.bestTranscription.formattedString) }
                    else {
                        if let latest = result?.bestTranscription.formattedString, !latest.isEmpty { d.partial = latest }
                        if error != nil { d.finishRecording(ticket: ticket) }
                    }
                    return
                }
                if let r = result { heard = true; let s = r.bestTranscription.formattedString; if r.isFinal { d.commit(s) } else { d.partial = s } }
                guard error != nil || (result?.isFinal ?? false) else { return }
                if !d.partial.isEmpty { d.commit(d.partial) }
                d.failures = heard ? 0 : d.failures + 1
                if d.failures >= 3 { d.stop(error: "On-device recognition stopped responding. Tap the mic to try again.") }
                else { d.startTask() }
            }
        }
    }

    private func finish() {
        guard let ticket = session.beginFinishing() else { return }
        releaseMicrophone()
        #if DEBUG && targetEnvironment(simulator)
        demoTimer?.invalidate(); demoTimer = nil
        if let final = demoFinalOnStop { demoFinalOnStop = nil; scheduleFinish(ticket: ticket, delay: Self.finishGrace, final: final); return }
        #endif
        if tinyMode { finishTiny(ticket: ticket); return }
        guard let task = task else { finishRecording(ticket: ticket); return }
        scheduleFinish(ticket: ticket, delay: Self.finishGrace); task.finish()
    }

    private func scheduleFinish(ticket: Int, delay: TimeInterval, final: String? = nil) {
        let work = DispatchWorkItem { [weak self] in self?.finishRecording(ticket: ticket, final: final) }
        finishTimeout = work; DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
    }

    private func finishRecording(ticket: Int, final: String? = nil) {
        guard let text = session.finishingText(for: ticket, final: final, partial: partial) else { return }
        partial = text; stop()
    }

    private func stop(error: String? = nil, discard: Bool = false) {
        finishTimeout?.cancel(); finishTimeout = nil
        #if DEBUG && targetEnvironment(simulator)
        demoTimer?.invalidate(); demoTimer = nil; demoFinalOnStop = nil
        #endif
        if !discard, !partial.isEmpty { commit(partial) }
        partial = ""; session.end(error: error, discard: discard)
        tinyTimer?.invalidate(); tinyTimer = nil
        withLock(tinyLock) { tinyPcm.removeAll() }
        tinyMode = false; tinyBusy = false
        releaseMicrophone(); task?.cancel(); task = nil
    }

    private func releaseMicrophone() {
        levelTimer?.invalidate(); levelTimer = nil
        waveBuffer.reset(); waveLevels = waveBuffer.samples; currentLevel = 0; levelTick = 0
        if hasTap { engine.stop(); engine.inputNode.removeTap(onBus: 0); engine.reset(); hasTap = false }
        let previous = withLock(lock) { let r = request; request = nil; return r }
        _ = takeMicrophoneLevel(); previous?.endAudio()
        if activatedAudio { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation); activatedAudio = false }
    }

    private func commit(_ raw: String) {
        partial = ""
        let vocab = TextCleanup.vocabulary(settings?.customWords ?? [])
        committed = TextCleanup.appendChunk(raw, to: &transcript, clean: settings?.cleanMode ?? true,
                                            dictionary: vocab.terms, strict: settings?.accuracyMode ?? false,
                                            fillers: settings?.removeFillers ?? true, replacements: vocab.replacements,
                                            devVocab: settings?.cleanMode ?? true, locale: Self.speechLocale.identifier)
        SharedStore.latestDictation = committed; session.append(raw); SharedStore.latestUtterance = session.utterance
    }

    #if DEBUG && targetEnvironment(simulator)
    func demo(committed: String, partial: String, listening: Bool = false) {
        self.committed = committed; transcript = committed; self.partial = partial; session.end()
        if listening {
            _ = session.prepare(); _ = session.nextChunk()
            waveLevels = VoiceWaveBuffer.demoSamples(); currentLevel = 0.62; levelTick = 0
        } else {
            waveBuffer.reset(); waveLevels = waveBuffer.samples; currentLevel = 0; levelTick = 0
        }
    }
    func demoDelayedFinal() { demo(committed: "", partial: "Meet at four", listening: true); demoFinalOnStop = "Meet at 4pm on Friday." }
    func demoFinishingScreen() { demo(committed: "", partial: "Meet at 4pm on Friday", listening: true); _ = session.beginFinishing() }
    func demoRecoveryScreen() {
        demo(committed: "Meet at 4pm on Friday.", partial: "")
        session.end(error: "Microphone access is off for Humming. Turn it on in Settings > Privacy & Security > Microphone.")
    }
    func demoWalkthrough() {
        let spoken = "um so I was like thinking we could meet at 3 no 4pm on Friday".split(separator: " ").map(String.init)
        var i = 0; demo(committed: "", partial: ""); demoTimer?.invalidate()
        demoTimer = Timer.scheduledTimer(withTimeInterval: 0.35, repeats: true) { [weak self] t in
            guard let self = self else { t.invalidate(); return }
            if i == 0 { _ = self.session.prepare(); _ = self.session.nextChunk() }
            if i < spoken.count { self.partial = spoken[0...i].joined(separator: " ") }
            else if i == spoken.count + 2 {
                self.commit("Um, so, I was, like, thinking we could meet at 3, no, 4pm on Friday"); self.session.end(); t.invalidate()
            }
            i += 1
        }
    }
    #endif
}
