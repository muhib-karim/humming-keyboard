import SwiftUI

/// Speech engine settings: Apple's on-device recognizer (English) or an installed TinyASR language pack.
struct TinyAsrPacksView: View {
    @EnvironmentObject var settings: AppSettings
    @ObservedObject private var store = TinyAsrModelStore.shared

    var body: some View {
        List {
            Section {
                Button {
                    settings.tinyAsrPackId = nil
                    TinyAsrRuntime.shared.unload()
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Apple on-device recognition").foregroundColor(Brand.ink)
                            Text("English (US) · built into iOS").font(.caption).foregroundColor(Brand.muted)
                        }
                        Spacer()
                        if settings.tinyAsrPackId == nil {
                            Image(systemName: "checkmark").foregroundColor(Brand.ok)
                        }
                    }
                }
            } footer: {
                Text("TinyASR packs download once and run offline on this device. Multi-language packs detect the spoken language automatically.")
                    .foregroundColor(Brand.muted)
            }
            if let error = store.error {
                Section {
                    Text(error).foregroundColor(.red).font(.footnote)
                }
            }
            Section("TinyASR language packs") {
                ForEach(TinyAsrCatalog.packs) { pack in
                    row(pack)
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Brand.paper)
        .navigationTitle("Speech engine")
        .onAppear { store.refresh() }
    }

    @ViewBuilder
    private func row(_ pack: TinyAsrPack) -> some View {
        let installed = store.installed.contains(pack.id)
        let active = settings.tinyAsrPackId == pack.id
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(pack.label).foregroundColor(Brand.ink)
                Text(subtitle(pack, installed: installed)).font(.caption).foregroundColor(Brand.muted)
            }
            Spacer()
            if store.downloading == pack.id {
                ProgressView(value: store.progress).frame(width: 70)
            } else if installed {
                if active {
                    Image(systemName: "checkmark").foregroundColor(Brand.ok)
                } else {
                    Button("Use") {
                        settings.tinyAsrPackId = pack.id
                        TinyAsrRuntime.shared.unload()
                    }
                    .buttonStyle(.borderless)
                    .tint(Brand.accentText)
                }
                Button(role: .destructive) {
                    if TinyAsrCatalog.pack(settings.tinyAsrPackId)?.id == pack.id {
                        settings.tinyAsrPackId = nil
                    }
                    store.remove(pack)
                } label: {
                    Image(systemName: "trash")
                }
                .buttonStyle(.borderless)
                .accessibilityLabel("Delete \(pack.label)")
            } else {
                Button("Download") {
                    store.download(pack)
                }
                .buttonStyle(.borderless)
                .tint(Brand.accentText)
                .disabled(store.downloading != nil)
            }
        }
    }

    private func subtitle(_ pack: TinyAsrPack, installed: Bool) -> String {
        let languages = pack.languages.joined(separator: ", ")
        if installed { return "Installed · \(languages)" }
        let size = ByteCountFormatter.string(fromByteCount: pack.bytes, countStyle: .file)
        return "\(languages) · \(size)"
    }
}
