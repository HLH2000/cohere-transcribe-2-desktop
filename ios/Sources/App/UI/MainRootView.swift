import SwiftUI

enum AppTab: String, CaseIterable, Identifiable {
    case live = "live"
    case history = "history"
    case settings = "settings"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .live: return "即時與轉錄"
        case .history: return "紀錄與匯出"
        case .settings: return "模型與設定"
        }
    }

    var systemImage: String {
        switch self {
        case .live: return "waveform.badge.mic"
        case .history: return "doc.text.magnifyingglass"
        case .settings: return "slider.horizontal.3"
        }
    }
}

struct MainRootView: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    @ObservedObject var pipManager: PiPSubtitleManager
    @ObservedObject var downloadManager: IOSModelDownloadManager

    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var selectedTab: AppTab = .live

    var body: some View {
        Group {
            if horizontalSizeClass == .regular {
                // iPadOS Split View / Stage Manager adaptive sidebar
                NavigationSplitView {
                    List(selection: Binding<AppTab?>(
                        get: { selectedTab },
                        set: { if let newTab = $0 { selectedTab = newTab } }
                    )) {
                        ForEach(AppTab.allCases) { tab in
                            Label(tab.title, systemImage: tab.systemImage)
                                .tag(tab)
                        }
                    }
                    .navigationTitle("Cohere 2.0")
                    .listStyle(.sidebar)
                } detail: {
                    tabContent(selectedTab)
                }
            } else {
                // iPhone compact TabView
                TabView(selection: $selectedTab) {
                    ForEach(AppTab.allCases) { tab in
                        tabContent(tab)
                            .tabItem {
                                Label(tab.title, systemImage: tab.systemImage)
                            }
                            .tag(tab)
                    }
                }
            }
        }
        .tint(Color(red: 56/255, green: 189/255, blue: 248/255))
    }

    @ViewBuilder
    private func tabContent(_ tab: AppTab) -> some View {
        NavigationStack {
            switch tab {
            case .live:
                LiveTranscribeView(
                    hub: hub,
                    prefs: prefs,
                    pipManager: pipManager,
                    onGoToModels: { selectedTab = .settings }
                )
                .navigationTitle("即時與轉錄")
            case .history:
                HistoryExportView(hub: hub)
                    .navigationTitle("紀錄與匯出")
            case .settings:
                SettingsModelsView(
                    hub: hub,
                    prefs: prefs,
                    downloadManager: downloadManager
                )
                .navigationTitle("模型與設定")
            }
        }
    }
}
