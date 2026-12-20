import SwiftUI

@main
struct HummingApp: App {
    @StateObject private var settings: AppSettings
    @StateObject private var dictation: Dictation

    init() {
        let s = AppSettings()
        let d = Dictation()
        d.settings = s
        _settings = StateObject(wrappedValue: s)
        _dictation = StateObject(wrappedValue: d)
    }

    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(settings).environmentObject(dictation)
                .tint(Brand.accentText).onAppear { dictation.settings = settings }
        }
    }
}

#if DEBUG && targetEnvironment(simulator)
enum Demo {
    static var mode: String? { UserDefaults.standard.string(forKey: "demo") }
    static let sample = "Please send the quarterly report to the whole team by Friday afternoon."
}
#endif

struct RootView: View {
    @EnvironmentObject var settings: AppSettings
    @EnvironmentObject var dictation: Dictation
    @State private var tab = 0

    var body: some View {
        TabView(selection: $tab) {
            DictateView().tabItem { Label("Dictate", systemImage: "mic.fill") }.tag(0)
            KeyboardTab().tabItem { Label("Keyboard", systemImage: "keyboard") }.tag(1)
            SettingsView().tabItem { Label("Settings", systemImage: "gearshape") }.tag(2)
        }
        .onOpenURL { url in
            guard url.scheme?.lowercased() == "humming", url.host?.lowercased() == "dictate" else { return }
            tab = 0
            dictation.settings = settings
            dictation.startFromKeyboardHandoff()
        }
        #if DEBUG && targetEnvironment(simulator)
        .onAppear {
            switch Demo.mode {
            case "dictate": dictation.demo(committed: Demo.sample, partial: "")
            case "listening": dictation.demo(committed: "Meet at 4pm on Friday.", partial: "and bring the slides", listening: true)
            case "delayed-final": dictation.demoDelayedFinal()
            case "finishing": dictation.demoFinishingScreen()
            case "recovery": dictation.demoRecoveryScreen()
            case "walkthrough": dictation.demoWalkthrough()
            case "keyboard": dictation.demo(committed: Demo.sample, partial: ""); tab = 1
            case "settings": tab = 2
            default: break
            }
        }
        #endif
    }
}

extension View {
    func atelierNavBar(_ title: String, background: Color = Brand.paper) -> some View {
        navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(background, for: .navigationBar).toolbarBackground(.visible, for: .navigationBar)
    }
}
