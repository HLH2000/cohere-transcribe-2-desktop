import SwiftUI
#if canImport(Translation)
import Translation
#endif

@main
struct CohereTranscribeIOSApp: App {
    @StateObject private var hub = IOSEngineHub()

    var body: some Scene {
        WindowGroup {
            ThemeRootWrapper(hub: hub, prefs: hub.prefs)
                .background(TranslationTaskHost(coordinator: hub.appleTranslator))
        }
    }
}

private struct ThemeRootWrapper: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences

    private var resolvedColorScheme: ColorScheme? {
        switch prefs.themeMode {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }

    var body: some View {
        MainRootView(hub: hub, prefs: prefs, pipManager: hub.pipManager, downloadManager: hub.downloadManager)
            .preferredColorScheme(resolvedColorScheme)
    }
}

private struct TranslationTaskHost: View {
    @ObservedObject var coordinator: AppleTranslationCoordinator

    var body: some View {
        #if canImport(Translation)
        Color.clear
            .frame(width: 0, height: 0)
            .translationTask(coordinator.configuration) { session in
                await coordinator.handle(session: session)
            }
        #else
        Color.clear.frame(width: 0, height: 0)
        #endif
    }
}
