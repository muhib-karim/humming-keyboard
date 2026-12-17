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
                    LabeledContent("Speech language", value: Dictation.languageName)
                        .foregroundColor(Brand.ink)
                    LabeledContent("Speech engine", value: "Apple on-device")
                        .foregroundColor(Brand.ink)
                } header: {
                    sectionHeader("Offline dictation")
                } footer: {
                    Text("Humming can transcribe English (US) on this device when Apple’s on-device recognizer is available. Changing keyboard languages doesn’t change dictation. Humming never switches to online speech recognition.")
                        .foregroundColor(Brand.muted)
                }
                .listRowBackground(Brand.surface)
                .listRowSeparatorTint(Brand.line)

                Section {
                    Toggle("Clean mode", isOn: $settings.cleanMode)
                        .tint(Brand.accentStrong)
                    Toggle("Remove filler words", isOn: $settings.removeFillers)
                        .tint(Brand.accentStrong)
                        .disabled(!settings.cleanMode)
                    Toggle("Accuracy mode", isOn: $settings.accuracyMode)
                        .tint(Brand.accentStrong)
                        .disabled(!settings.cleanMode || !settings.removeFillers)
                    Toggle("Edit by voice", isOn: $settings.voiceEdit)
                        .tint(Brand.accentStrong)
                } header: {
                    sectionHeader("Voice")
                } footer: {
                    Text("Clean mode removes stutters and self-corrections (\"3, no, 4pm\" becomes \"4pm\") and turns \"bullet point\" and \"first, ... second, ...\" into lists; say \"scratch that\" to drop the sentence before. Remove filler words drops um, uh and \"you know\" between commas. Accuracy mode also removes hedge fillers like \"like\", \"basically\" and \"you know\" when they are set off by commas, and a spoken \"period\" at the end. Punctuation comes from the on-device recogniser.")
                        .foregroundColor(Brand.muted)
                }
                .listRowBackground(Brand.surface)
                .listRowSeparatorTint(Brand.line)

                Section {
                    ForEach(settings.customWords, id: \.self) {
                        Text($0).foregroundColor(Brand.ink)
                    }
                    .onDelete { settings.customWords.remove(atOffsets: $0) }
                    HStack {
                        TextField("Add a word, or spoken -> written", text: $newWord)
                            .textInputAutocapitalization(.never)
                            .foregroundColor(Brand.ink)
                            .onSubmit(add)
                        Button("Add", action: add)
                            .tint(Brand.accentText)
                            .disabled(newWord.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                } header: {
                    sectionHeader("Custom words")
                } footer: {
                    Text("Spelled your way every time, and passed to the recogniser as hints. To replace what you say, add \"spoken -> written\", e.g. \"cube cuddle -> kubectl\".")
                        .foregroundColor(Brand.muted)
                }
                .listRowBackground(Brand.surface)
                .listRowSeparatorTint(Brand.line)

                Section {
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: "lock.shield")
                            .foregroundColor(Brand.ok)
                        Text("Your voice is recognised on this device. Humming asks iOS for on-device recognition only and never falls back to a server.")
                            .foregroundColor(Brand.ink)
                    }
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: "wifi.slash")
                            .foregroundColor(Brand.ok)
                        Text("No account, no analytics, no ads, and no network code.")
                            .foregroundColor(Brand.ink)
                    }
                } header: {
                    sectionHeader("Privacy")
                }
                .listRowBackground(Brand.surface)
                .listRowSeparatorTint(Brand.line)

                Section {
                    LabeledContent {
                        Text(version)
                            .font(.system(.subheadline, design: .monospaced))
                            .foregroundColor(Brand.muted)
                    } label: {
                        Text("Version").foregroundColor(Brand.ink)
                    }
                    LabeledContent {
                        Text("Apache-2.0")
                            .font(.system(.subheadline, design: .monospaced))
                            .foregroundColor(Brand.muted)
                    } label: {
                        Text("Licence").foregroundColor(Brand.ink)
                    }
                } header: {
                    sectionHeader("About")
                }
                .listRowBackground(Brand.surface)
                .listRowSeparatorTint(Brand.line)
            }
            .scrollContentBackground(.hidden)
            .background(Brand.paper)
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(Brand.paper, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
        }
    }

    private func sectionHeader(_ title: String) -> some View {
        Text(title)
            .font(.system(.subheadline, design: .serif).weight(.semibold))
            .foregroundColor(Brand.ink)
            .textCase(nil)
    }

    private func add() {
        let w = newWord.trimmingCharacters(in: .whitespaces)
        guard !w.isEmpty, !settings.customWords.contains(w) else { return }
        settings.customWords.append(w)
        newWord = ""
    }
}
