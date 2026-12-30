import Foundation

public struct IOSHistoryItem: Identifiable, Codable, Equatable, Sendable {
    public let id: String
    public let timestampMs: Int64
    public let sourceLangCode: String
    public let targetLangCode: String
    public let transcriptText: String
    public let translatedText: String
    public let audioDurationSec: Double
    public let inferenceTimeMs: Int64
    public let rtf: Double
    public let backendLabel: String
    public let inputModeId: String
    public let sourceLabel: String
    public let decodeLatencyMs: Int64
    public let firstTokenLatencyMs: Int64
    public let translateLatencyMs: Int64
    public let totalLatencyMs: Int64

    public init(
        id: String = UUID().uuidString,
        timestampMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        sourceLangCode: String,
        targetLangCode: String,
        transcriptText: String,
        translatedText: String,
        audioDurationSec: Double,
        inferenceTimeMs: Int64,
        rtf: Double,
        backendLabel: String = "",
        inputModeId: String = "system_audio",
        sourceLabel: String = "",
        decodeLatencyMs: Int64 = 0,
        firstTokenLatencyMs: Int64 = 0,
        translateLatencyMs: Int64 = 0,
        totalLatencyMs: Int64 = 0
    ) {
        self.id = id
        self.timestampMs = timestampMs
        self.sourceLangCode = sourceLangCode
        self.targetLangCode = targetLangCode
        self.transcriptText = transcriptText
        self.translatedText = translatedText
        self.audioDurationSec = audioDurationSec
        self.inferenceTimeMs = inferenceTimeMs
        self.rtf = rtf
        self.backendLabel = backendLabel
        self.inputModeId = inputModeId
        self.sourceLabel = sourceLabel
        self.decodeLatencyMs = decodeLatencyMs
        self.firstTokenLatencyMs = firstTokenLatencyMs
        self.translateLatencyMs = translateLatencyMs
        self.totalLatencyMs = totalLatencyMs
    }
}

public final class IOSHistoryRepository {
    private static let maxItems = 500
    private let fileURL: URL

    public init(fileURL: URL? = nil) {
        if let fileURL {
            self.fileURL = fileURL
        } else {
            let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            self.fileURL = docs.appendingPathComponent("history.json")
        }
    }

    public func loadAll() -> [IOSHistoryItem] {
        guard let data = try? Data(contentsOf: fileURL) else { return [] }
        return (try? JSONDecoder().decode([IOSHistoryItem].self, from: data)) ?? []
    }

    public func saveAll(_ items: [IOSHistoryItem]) {
        let trimmed = Array(items.prefix(Self.maxItems))
        guard let data = try? JSONEncoder().encode(trimmed) else { return }
        try? data.write(to: fileURL, options: [.atomic])
    }

    public static func exportToSrt(_ items: [IOSHistoryItem], includeOriginal: Bool = true) -> String {
        let ordered = items.sorted { $0.timestampMs < $1.timestampMs }
        guard !ordered.isEmpty else { return "" }
        var lines: [String] = []
        var cursorMs: Int64 = 0
        for (idx, item) in ordered.enumerated() {
            let durMs = max(Int64(1_500), Int64(item.audioDurationSec * 1000.0))
            let startMs = cursorMs
            let endMs = startMs + durMs
            cursorMs = endMs + 150
            lines.append("\(idx + 1)")
            lines.append("\(formatSrtTime(startMs)) --> \(formatSrtTime(endMs))")
            let orig = item.transcriptText.trimmingCharacters(in: .whitespacesAndNewlines)
            let trans = item.translatedText.trimmingCharacters(in: .whitespacesAndNewlines)
            if includeOriginal && !orig.isEmpty {
                lines.append(orig)
            }
            if !trans.isEmpty && trans != orig {
                lines.append(trans)
            } else if !includeOriginal && !orig.isEmpty {
                lines.append(orig)
            }
            lines.append("")
        }
        return lines.joined(separator: "\n") + "\n"
    }

    public static func exportToTxt(_ items: [IOSHistoryItem]) -> String {
        let ordered = items.sorted { $0.timestampMs < $1.timestampMs }
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd HH:mm:ss"

        return ordered.map { item in
            let ts = df.string(from: Date(timeIntervalSince1970: Double(item.timestampMs) / 1000.0))
            var block = "[\(ts)] (\(item.sourceLangCode) → \(item.targetLangCode))"
            let orig = item.transcriptText.trimmingCharacters(in: .whitespacesAndNewlines)
            let trans = item.translatedText.trimmingCharacters(in: .whitespacesAndNewlines)
            if !orig.isEmpty { block += "\n\(orig)" }
            if !trans.isEmpty && trans != orig { block += "\n\(trans)" }
            return block
        }.joined(separator: "\n\n")
    }

    public static func exportWithFormat(
        _ items: [IOSHistoryItem],
        format: SubtitleExportFormat,
        trackMode: SubtitleTrackMode = .bilingual
    ) -> String {
        let ordered = items.sorted { $0.timestampMs < $1.timestampMs }
        guard !ordered.isEmpty else { return "" }
        var segments: [TimedTranscriptSegment] = []
        var cursorMs: Int64 = 0
        for (idx, item) in ordered.enumerated() {
            let durMs = max(Int64(1_500), Int64(item.audioDurationSec * 1000.0))
            let startMs = cursorMs
            let endMs = startMs + durMs
            cursorMs = endMs + 150
            segments.append(
                TimedTranscriptSegment(
                    index: idx + 1,
                    startMs: startMs,
                    endMs: endMs,
                    originalText: item.transcriptText.trimmingCharacters(in: .whitespacesAndNewlines),
                    translatedText: item.translatedText.trimmingCharacters(in: .whitespacesAndNewlines)
                )
            )
        }
        return SubtitleExporter.export(segments: segments, format: format, trackMode: trackMode, title: "Cohere Transcribe History")
    }

    public static func writeTempExportFile(
        content: String,
        filename: String,
        format: SubtitleExportFormat? = nil
    ) -> URL? {
        let safeName = format.map { SubtitleExporter.ensureExtension(fileName: filename, format: $0) } ?? filename
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(safeName)
        do {
            if let format {
                let data = SubtitleExporter.encodeForFile(content: content, format: format)
                try data.write(to: url, options: .atomic)
            } else {
                try content.write(to: url, atomically: true, encoding: .utf8)
            }
            return url
        } catch {
            return nil
        }
    }

    private static func formatSrtTime(_ ms: Int64) -> String {
        let safe = max(0, ms)
        let hours = safe / 3_600_000
        let minutes = (safe % 3_600_000) / 60_000
        let seconds = (safe % 60_000) / 1_000
        let millis = safe % 1_000
        return String(format: "%02lld:%02lld:%02lld,%03lld", hours, minutes, seconds, millis)
    }
}
