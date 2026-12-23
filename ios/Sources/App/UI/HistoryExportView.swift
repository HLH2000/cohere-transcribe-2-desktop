import SwiftUI
import UIKit

struct HistoryExportView: View {
    @ObservedObject var hub: IOSEngineHub
    @State private var searchText = ""
    @State private var filterMode: InputMode?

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
                    Button("全部模式") { filterMode = nil }
                    ForEach(InputMode.allCases) { mode in
                        Button(mode.displayNameZh) { filterMode = mode }
                    }
                } label: {
                    Label(filterMode?.shortLabelZh ?? "全部", systemImage: "line.3.horizontal.decrease.circle")
                        .font(.caption.bold())
                }
                .buttonStyle(.bordered)

                Spacer()

                if let srtURL = makeExportURL(ext: "srt") {
                    ShareLink(item: srtURL) {
                        Label("匯出 SRT", systemImage: "captions.bubble")
                            .font(.caption.bold())
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(filteredItems.isEmpty)
                }

                if let txtURL = makeExportURL(ext: "txt") {
                    ShareLink(item: txtURL) {
                        Label("匯出 TXT", systemImage: "doc.text")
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
                    "尚無轉錄紀錄",
                    systemImage: "text.bubble",
                    description: Text("開始即時字幕或匯入影片轉錄後，紀錄會自動儲存在此。")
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
                                Button("複製雙語") {
                                    let combined = item.translatedText.isEmpty
                                        ? item.transcriptText
                                        : "\(item.transcriptText)\n\(item.translatedText)"
                                    UIPasteboard.general.string = combined
                                }
                                .font(.caption2)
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
        .searchable(text: $searchText, prompt: "搜尋原文或譯文...")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if !hub.historyItems.isEmpty {
                    Button("清空", role: .destructive) {
                        hub.clearAllHistory()
                    }
                }
            }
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
