import SwiftUI

struct SettingsView: View {
    @EnvironmentObject var settings: AppSettings
    @State private var newWord = ""

    private var version: String {
        let v = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
        let b = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"
        return "\(v) (\(b))"
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent("Speech language", value: speechLanguage).foregroundColor(Brand.ink)
                    NavigationLink {
                        TinyAsrPacksView()
                    } label: {
                        LabeledContent("Speech engine", value: speechEngine).foregroundColor(Brand.ink)
                    }
                } header: { AtelierHeading(text: "Offline dictation", style: .subheadline) } footer: {
                    footerText("Apple’s on-device recognizer transcribes English (US). TinyASR packs add 73 languages across 38 packs, including Bangla, fully offline once downloaded. Changing keyboard languages doesn’t change dictation. Humming never switches to online speech recognition.")
                }.atelierSection()

                Section {
                    Group {
                        Toggle("Clean mode", isOn: $settings.cleanMode)
                        Toggle("Remove filler words", isOn: $settings.removeFillers).disabled(!settings.cleanMode)
                        Toggle("Accuracy mode", isOn: $settings.accuracyMode).disabled(!settings.cleanMode || !settings.removeFillers)
                        Toggle("Edit by voice", isOn: $settings.voiceEdit)
                    }.tint(Brand.accentStrong)
                } header: { AtelierHeading(text: "Voice", style: .subheadline) } footer: {
                    footerText("Clean mode removes stutters and self-corrections (\"3, no, 4pm\" becomes \"4pm\") and turns \"bullet point\" and \"first, ... second, ...\" into lists; say \"scratch that\" to drop the sentence before. Remove filler words drops um, uh and \"you know\" between commas. Accuracy mode also removes hedge fillers like \"like\", \"basically\" and \"you know\" when they are set off by commas, and a spoken \"period\" at the end. Punctuation comes from the on-device recogniser.")
                }.atelierSection()

                Section {
                    Group {
                        Toggle("Auto-correct on Space", isOn: $settings.autoCorrect)
                        Toggle("Cancel autocorrect on erase", isOn: $settings.cancelAutoCorrectOnErase).disabled(!settings.autoCorrect)
                    }.tint(Brand.accentStrong)
                } header: { AtelierHeading(text: "Keyboard", style: .subheadline) } footer: {
                    footerText("Fixes common typos, developer terms, and single-word custom replacements when you type Space or punctuation. Press Backspace immediately after to revert to what you typed.")
                }.atelierSection()

                Section {
                    ForEach(settings.customWords, id: \.self) { Text($0).foregroundColor(Brand.ink) }
                        .onDelete { settings.customWords.remove(atOffsets: $0) }
                    HStack {
                        TextField("Add a word, or spoken -> written", text: $newWord)
                            .textInputAutocapitalization(.never).foregroundColor(Brand.ink).onSubmit(add)
                        Button("Add", action: add).tint(Brand.accentText).disabled(newWord.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                } header: { AtelierHeading(text: "Custom words", style: .subheadline) } footer: {
                    footerText("Spelled your way every time, and passed to the recogniser as hints. To replace what you say, add \"spoken -> written\", e.g. \"cube cuddle -> kubectl\".")
                }.atelierSection()

                Section {
                    privacyRow("lock.shield", "Your voice is recognised on this device. Humming asks iOS for on-device recognition only and never falls back to a server.")
                    privacyRow("wifi.slash", "No account, no analytics, no ads. The only network use is downloading the optional TinyASR speech packs you choose.")
                } header: { AtelierHeading(text: "Privacy", style: .subheadline) }.atelierSection()

                Section {
                    aboutRow("Version", version); aboutRow("Licence", "Apache-2.0")
                } header: { AtelierHeading(text: "About", style: .subheadline) }.atelierSection()
            }
            .scrollContentBackground(.hidden).background(Brand.paper).atelierNavBar("Settings")
        }
    }

    private func footerText(_ s: String) -> some View { Text(s).foregroundColor(Brand.muted) }

    private var selectedPack: TinyAsrPack? {
        guard let pack = TinyAsrCatalog.pack(settings.tinyAsrPackId), TinyAsrModelStore.isInstalled(pack) else { return nil }
        return pack
    }

    private var speechEngine: String {
        selectedPack == nil ? "Apple on-device" : "TinyASR"
    }

    private var speechLanguage: String {
        selectedPack?.label.replacingOccurrences(of: " · TinyASR", with: "") ?? Dictation.languageName
    }

    private func privacyRow(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 10) { Image(systemName: icon).foregroundColor(Brand.ok); Text(text).foregroundColor(Brand.ink) }
    }

    private func aboutRow(_ label: String, _ value: String) -> some View {
        LabeledContent { Text(value).font(.system(.subheadline, design: .monospaced)).foregroundColor(Brand.muted) }
            label: { Text(label).foregroundColor(Brand.ink) }
    }

    private func add() {
        let w = newWord.trimmingCharacters(in: .whitespaces)
        guard !w.isEmpty, !settings.customWords.contains(w) else { return }
        settings.customWords.append(w); newWord = ""
    }
}

private extension View {
    func atelierSection() -> some View { listRowBackground(Brand.surface).listRowSeparatorTint(Brand.line) }
}
