import SwiftUI

enum AppTab: String, CaseIterable, Identifiable {
    case live = "live"
    case history = "history"
    case settings = "settings"

    var id: String { rawValue }

    func title(in strings: IOSAppStrings) -> String {
        switch self {
        case .live: return strings.tabLive
        case .history: return strings.tabHistory
        case .settings: return strings.tabSettings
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

    private var strings: IOSAppStrings { prefs.strings }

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
                            Label(tab.title(in: strings), systemImage: tab.systemImage)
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
                                Label(tab.title(in: strings), systemImage: tab.systemImage)
                            }
                            .tag(tab)
                    }
                }
            }
        }
        .tint(Color(red: 56/255, green: 189/255, blue: 248/255))
    }

    @ViewBuilder
    private var themeCycleButton: some View {
        Button {
            prefs.themeMode = prefs.themeMode.next()
        } label: {
            Image(systemName: prefs.themeMode.iconName)
        }
        .accessibilityLabel(prefs.themeMode.displayNameZh)
    }

    @ViewBuilder
    private var languageMenuButton: some View {
        Menu {
            ForEach(IOSUiLanguage.allCases) { option in
                Button {
                    prefs.uiLanguage = option
                    hub.refreshLocalizedPlaceholders()
                } label: {
                    if prefs.uiLanguage == option {
                        Label(option.nativeName, systemImage: "checkmark")
                    } else {
                        Text(option.nativeName)
                    }
                }
            }
        } label: {
            Image(systemName: "globe")
        }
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
                .navigationTitle(strings.tabLive)
                .toolbar {
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        themeCycleButton
                        languageMenuButton
                    }
                }
            case .history:
                HistoryExportView(hub: hub, prefs: prefs)
                    .navigationTitle(strings.tabHistory)
                    .toolbar {
                        ToolbarItemGroup(placement: .topBarTrailing) {
                            themeCycleButton
                            languageMenuButton
                        }
                    }
            case .settings:
                SettingsModelsView(
                    hub: hub,
                    prefs: prefs,
                    downloadManager: downloadManager
                )
                .navigationTitle(strings.tabSettings)
                .toolbar {
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        themeCycleButton
                        languageMenuButton
                    }
                }
            }
        }
    }
}
