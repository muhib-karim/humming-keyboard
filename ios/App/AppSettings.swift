import Foundation

/// Voice settings persisted in shared defaults so the keyboard extension can read them too.
final class AppSettings: ObservableObject {
    private let d = SharedStore.defaults
    @Published var cleanMode: Bool { didSet { d.set(cleanMode, forKey: "clean_mode") } }
    @Published var accuracyMode: Bool { didSet { d.set(accuracyMode, forKey: "accuracy_mode") } }
    @Published var removeFillers: Bool { didSet { d.set(removeFillers, forKey: "remove_fillers") } }
    @Published var autoCorrect: Bool { didSet { SharedStore.autoCorrect = autoCorrect } }
    @Published var cancelAutoCorrectOnErase: Bool { didSet { SharedStore.cancelAutoCorrectOnErase = cancelAutoCorrectOnErase } }
    @Published var voiceEdit: Bool { didSet { SharedStore.voiceEdit = voiceEdit } }
    @Published var customWords: [String] { didSet { SharedStore.customWords = customWords } }
    /// The chosen TinyASR pack (nil: Apple on-device recognition). Stored in the shared defaults.
    @Published var tinyAsrPackId: String? { didSet { d.set(tinyAsrPackId, forKey: "tinyasr_pack") } }

    init() {
        cleanMode = d.object(forKey: "clean_mode") as? Bool ?? true
        accuracyMode = d.object(forKey: "accuracy_mode") as? Bool ?? false
        removeFillers = d.object(forKey: "remove_fillers") as? Bool ?? true
        autoCorrect = SharedStore.autoCorrect
        cancelAutoCorrectOnErase = SharedStore.cancelAutoCorrectOnErase
        voiceEdit = SharedStore.voiceEdit
        customWords = SharedStore.customWords
        tinyAsrPackId = d.string(forKey: "tinyasr_pack")
        #if DEBUG && targetEnvironment(simulator)
        if Demo.mode != nil { accuracyMode = true; customWords = ["Humming", "Okonkwo"] }
        #endif
    }
}
