import SwiftUI
#if canImport(Translation)
import Translation
#endif

@main
struct CohereTranscribeIOSApp: App {
    @StateObject private var hub = IOSEngineHub()

    var body: some Scene {
        WindowGroup {
            MainRootView(hub: hub, prefs: hub.prefs, pipManager: hub.pipManager, downloadManager: hub.downloadManager)
                .preferredColorScheme(.dark)
                .background(TranslationTaskHost(coordinator: hub.appleTranslator))
        }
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
