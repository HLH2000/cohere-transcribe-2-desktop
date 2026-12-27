import SwiftUI
import UIKit

struct HistoryExportView: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    @State private var searchText = ""
    @State private var filterMode: InputMode?
    @State private var copiedItemId: String?
    @State private var showClearConfirm = false

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }
    private var strings: IOSAppStrings { prefs.strings }

    private var filteredItems: [IOSHistoryItem] {
        hub.historyItems.filter { item in
            if let filterMode, item.inputModeId != filterMode.rawValue {
                return false
            }
            let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
            if q.isEmpty { return true }
            return item.transcriptText.localizedCaseInsensitiveContains(q) ||
                item.translatedText.localizedCaseInsensitiveContains(q)
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Menu {
                    Button(strings.allModes) { filterMode = nil }
                    ForEach(InputMode.allCases) { mode in
                        Button(mode.displayName(in: lang)) { filterMode = mode }
                    }
                } label: {
                    Label(filterMode?.shortLabel(in: lang) ?? strings.allShort, systemImage: "line.3.horizontal.decrease.circle")
                        .font(.caption.bold())
                }
                .buttonStyle(.bordered)

                Spacer()

                if let srtURL = makeExportURL(ext: "srt") {
                    ShareLink(item: srtURL) {
                        Label(strings.exportSrt, systemImage: "captions.bubble")
                            .font(.caption.bold())
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(filteredItems.isEmpty)
                }

                if let txtURL = makeExportURL(ext: "txt") {
                    ShareLink(item: txtURL) {
                        Label(strings.exportTxt, systemImage: "doc.text")
                            .font(.caption.bold())
                    }
                    .buttonStyle(.bordered)
                    .disabled(filteredItems.isEmpty)
                }
            }
            .padding(.horizontal)
            .padding(.vertical, 8)

            if filteredItems.isEmpty {
                ContentUnavailableView(
                    strings.historyEmptyTitle,
                    systemImage: "text.bubble",
                    description: Text(strings.historyEmptyDesc)
                )
            } else {
                List {
                    ForEach(filteredItems) { item in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text("\(item.sourceLangCode) → \(item.targetLangCode)")
                                    .font(.caption2.bold())
                                    .foregroundColor(Color(red: 56/255, green: 189/255, blue: 248/255))
                                if !item.sourceLabel.isEmpty {
                                    Text(item.sourceLabel).font(.caption2).foregroundColor(.secondary).lineLimit(1)
                                }
                                Spacer()
                                Text(LatencyFormatter.formatMs(item.totalLatencyMs))
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                            Text(item.transcriptText)
                                .font(.subheadline)
                            if !item.translatedText.isEmpty && item.translatedText != item.transcriptText {
                                Text(item.translatedText)
                                    .font(.body.weight(.medium))
                                    .foregroundColor(Color(red: 125/255, green: 211/255, blue: 252/255))
                            }
                            HStack {
                                Button(copiedItemId == item.id ? "✓ \(strings.copiedShort)" : strings.copyBilingual) {
                                    let combined = item.translatedText.isEmpty
                                        ? item.transcriptText
                                        : "\(item.transcriptText)\n\(item.translatedText)"
                                    UIPasteboard.general.string = combined
                                    copiedItemId = item.id
                                    let itemId = item.id
                                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                                        if copiedItemId == itemId {
                                            copiedItemId = nil
                                        }
                                    }
                                }
                                .font(.caption2)
                                .foregroundColor(copiedItemId == item.id ? .green : Color(red: 56/255, green: 189/255, blue: 248/255))
                                Spacer()
                                if !item.backendLabel.isEmpty {
                                    Text(item.backendLabel).font(.caption2).foregroundColor(.secondary)
                                }
                            }
                        }
                        .padding(.vertical, 4)
                    }
                    .onDelete { offsets in
                        for idx in offsets {
                            hub.deleteHistoryItem(id: filteredItems[idx].id)
                        }
                    }
                }
                .listStyle(.plain)
            }
        }
        .searchable(text: $searchText, prompt: strings.searchPlaceholder)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if !hub.historyItems.isEmpty {
                    Button(strings.clear, role: .destructive) {
                        showClearConfirm = true
                    }
                }
            }
        }
        .alert(strings.clearHistoryTitle, isPresented: $showClearConfirm) {
            Button(strings.clear, role: .destructive) {
                hub.clearAllHistory()
            }
            Button(strings.cancel, role: .cancel) {}
        } message: {
            Text(strings.clearHistoryMessage)
        }
        .background(Color(red: 2/255, green: 6/255, blue: 23/255))
    }

    private func makeExportURL(ext: String) -> URL? {
        guard !filteredItems.isEmpty else { return nil }
        let content = ext == "srt"
            ? IOSHistoryRepository.exportToSrt(filteredItems, includeOriginal: true)
            : IOSHistoryRepository.exportToTxt(filteredItems)
        return IOSHistoryRepository.writeTempExportFile(content: content, filename: "cohere_subtitles.\(ext)")
    }
}
