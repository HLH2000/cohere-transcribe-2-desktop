import Foundation

public enum SubtitleExportFormat: String, CaseIterable, Identifiable, Sendable {
    case srt = "srt"
    case vtt = "vtt"
    case ass = "ass"
    case txt = "txt"
    case txtTimestamps = "txt_ts"
    case lrc = "lrc"
    case json = "json"

    public var id: String { rawValue }

    public var fileExtension: String {
        switch self {
        case .srt: return "srt"
        case .vtt: return "vtt"
        case .ass: return "ass"
        case .txt, .txtTimestamps: return "txt"
        case .lrc: return "lrc"
        case .json: return "json"
        }
    }

    public var displayNameZh: String {
        switch self {
        case .srt: return "SRT"
        case .vtt: return "WebVTT (.vtt)"
        case .ass: return "ASS 雙語字幕"
        case .txt: return "TXT 純文字"
        case .txtTimestamps: return "TXT 含時間軸"
        case .lrc: return "LRC (.lrc)"
        case .json: return "JSON (.json)"
        }
    }
}

public enum SubtitleTrackMode: String, CaseIterable, Identifiable, Sendable {
    case bilingual = "bilingual"
    case translatedOnly = "translated"
    case originalOnly = "original"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .bilingual: return "雙語"
        case .translatedOnly: return "僅譯文"
        case .originalOnly: return "僅原文"
        }
    }
}

public struct TimedTranscriptSegment: Identifiable, Equatable, Sendable {
    public let index: Int
    public let startMs: Int64
    public let endMs: Int64
    public let originalText: String
    public let translatedText: String

    public var id: Int { index }

    public init(index: Int, startMs: Int64, endMs: Int64, originalText: String, translatedText: String = "") {
        self.index = index
        self.startMs = startMs
        self.endMs = endMs
        self.originalText = originalText
        self.translatedText = translatedText
    }
}

public struct TimedAudioSlice: Sendable {
    public let index: Int
    public let startMs: Int64
    public let endMs: Int64
    public let samples: [Float]

    public init(index: Int, startMs: Int64, endMs: Int64, samples: [Float]) {
        self.index = index
        self.startMs = startMs
        self.endMs = endMs
        self.samples = samples
    }
}

/// Strict Swift 5.0 timed subtitle exporter and VAD-guided audio slicer mirroring `SubtitleExporter.kt`.
public enum SubtitleExporter {
    public static func export(
        segments: [TimedTranscriptSegment],
        format: SubtitleExportFormat,
        trackMode: SubtitleTrackMode = .bilingual,
        title: String = "Cohere Transcribe 2.0"
    ) -> String {
        var cleaned: [TimedTranscriptSegment] = []
        for seg in segments {
            let orig = seg.originalText.trimmingCharacters(in: .whitespacesAndNewlines)
            let trans = seg.translatedText.trimmingCharacters(in: .whitespacesAndNewlines)
            if orig.isEmpty && trans.isEmpty { continue }
            let s = max(Int64(0), seg.startMs)
            let e = max(s + 200, seg.endMs)
            cleaned.append(TimedTranscriptSegment(
                index: cleaned.count + 1,
                startMs: s,
                endMs: e,
                originalText: orig,
                translatedText: trans
            ))
        }
        guard !cleaned.isEmpty else { return "" }

        switch format {
        case .srt: return exportSrt(cleaned, trackMode: trackMode)
        case .vtt: return exportVtt(cleaned, trackMode: trackMode)
        case .ass: return exportAss(cleaned, trackMode: trackMode, title: title)
        case .txt: return exportPlainTxt(cleaned, trackMode: trackMode)
        case .txtTimestamps: return exportTimestampedTxt(cleaned, trackMode: trackMode)
        case .lrc: return exportLrc(cleaned, trackMode: trackMode)
        case .json: return exportJson(cleaned, trackMode: trackMode, title: title)
        }
    }

    private static func pickPair(_ seg: TimedTranscriptSegment, trackMode: SubtitleTrackMode) -> (String, String) {
        let orig = seg.originalText.trimmingCharacters(in: .whitespacesAndNewlines)
        let trans = seg.translatedText.trimmingCharacters(in: .whitespacesAndNewlines)
        switch trackMode {
        case .originalOnly:
            return (orig.isEmpty ? trans : orig, "")
        case .translatedOnly:
            return (trans.isEmpty ? orig : trans, "")
        case .bilingual:
            if !trans.isEmpty && !orig.isEmpty && trans != orig {
                return (trans, orig)
            }
            return (trans.isEmpty ? orig : trans, "")
        }
    }

    private static func exportSrt(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode) -> String {
        var lines: [String] = []
        for (i, seg) in segments.enumerated() {
            let pair = pickPair(seg, trackMode: trackMode)
            var block = "\(i + 1)\n\(formatSrtTime(seg.startMs)) --> \(formatSrtTime(seg.endMs))\n\(pair.0)"
            if !pair.1.isEmpty {
                block += "\n\(pair.1)"
            }
            lines.append(block)
        }
        return lines.joined(separator: "\n\n") + "\n"
    }

    private static func exportVtt(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode) -> String {
        var lines: [String] = ["WEBVTT"]
        for seg in segments {
            let pair = pickPair(seg, trackMode: trackMode)
            var block = "\(formatVttTime(seg.startMs)) --> \(formatVttTime(seg.endMs))\n\(pair.0)"
            if !pair.1.isEmpty {
                block += "\n\(pair.1)"
            }
            lines.append(block)
        }
        return lines.joined(separator: "\n\n") + "\n"
    }

    private static func exportAss(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode, title: String) -> String {
        var out: [String] = [
            "[Script Info]",
            "Title: \(title.replacingOccurrences(of: "\n", with: " "))",
            "ScriptType: v4.00+",
            "WrapStyle: 0",
            "ScaledBorderAndShadow: yes",
            "PlayResX: 1920",
            "PlayResY: 1080",
            "",
            "[V4+ Styles]",
            "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding",
            "Style: Primary,PingFang TC,54,&H00FFFFFF,&H0000FFFF,&H00101828,&H80000000,0,0,0,0,100,100,0,0,1,2.6,1.2,2,60,60,52,1",
            "Style: Secondary,PingFang TC,38,&H00CBD5E1,&H0000FFFF,&H00101828,&H80000000,0,0,0,0,100,100,0,0,1,2.0,1.0,2,60,60,24,1",
            "",
            "[Events]",
            "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"
        ]
        for seg in segments {
            let pair = pickPair(seg, trackMode: trackMode)
            let start = formatAssTime(seg.startMs)
            let end = formatAssTime(seg.endMs)
            let p = escapeAss(pair.0)
            if !pair.1.isEmpty {
                out.append("Dialogue: 0,\(start),\(end),Primary,,0,0,0,,\(p)\\N{\\rSecondary}\(escapeAss(pair.1))")
            } else {
                out.append("Dialogue: 0,\(start),\(end),Primary,,0,0,0,,\(p)")
            }
        }
        return out.joined(separator: "\n") + "\n"
    }

    private static func exportPlainTxt(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode) -> String {
        var blocks: [String] = []
        for seg in segments {
            let pair = pickPair(seg, trackMode: trackMode)
            blocks.append(pair.1.isEmpty ? pair.0 : "\(pair.0)\n\(pair.1)")
        }
        return blocks.joined(separator: "\n") + "\n"
    }

    private static func exportTimestampedTxt(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode) -> String {
        var blocks: [String] = []
        for seg in segments {
            let pair = pickPair(seg, trackMode: trackMode)
            let stamp = "[\(formatCompactTime(seg.startMs)) - \(formatCompactTime(seg.endMs))]"
            blocks.append(pair.1.isEmpty ? "\(stamp) \(pair.0)" : "\(stamp) \(pair.0)\n\(pair.1)")
        }
        return blocks.joined(separator: "\n") + "\n"
    }

    private static func exportLrc(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode) -> String {
        var blocks: [String] = []
        for seg in segments {
            let pair = pickPair(seg, trackMode: trackMode)
            let merged = pair.1.isEmpty ? pair.0 : "\(pair.0) | \(pair.1)"
            blocks.append("[\(formatLrcTime(seg.startMs))]\(merged.replacingOccurrences(of: "\n", with: " "))")
        }
        return blocks.joined(separator: "\n") + "\n"
    }

    private static func exportJson(_ segments: [TimedTranscriptSegment], trackMode: SubtitleTrackMode, title: String) -> String {
        var rows: [[String: Any]] = []
        for (i, seg) in segments.enumerated() {
            let pair = pickPair(seg, trackMode: trackMode)
            let origField: String
            let transField: String
            switch trackMode {
            case .translatedOnly:
                origField = ""
                transField = seg.translatedText.isEmpty ? seg.originalText : seg.translatedText
            case .originalOnly:
                origField = seg.originalText.isEmpty ? seg.translatedText : seg.originalText
                transField = ""
            case .bilingual:
                origField = seg.originalText
                transField = seg.translatedText
            }
            rows.append([
                "index": i + 1,
                "startMs": seg.startMs,
                "endMs": seg.endMs,
                "text": pair.0,
                "secondaryText": pair.1,
                "original": origField,
                "translated": transField
            ])
        }
        let payload: [String: Any] = [
            "title": title,
            "trackMode": trackMode.rawValue,
            "segments": rows
        ]
        if let data = try? JSONSerialization.data(withJSONObject: payload, options: [.prettyPrinted, .sortedKeys]),
           let str = String(data: data, encoding: .utf8) {
            return str + "\n"
        }
        return "{}\n"
    }

    public static func sliceAudioByVad(
        samples: [Float],
        sampleRate: Int = 16_000,
        speechProbProvider: (([Float]) -> Float)? = nil,
        maxSegmentMs: Int64 = 10_000,
        minSegmentMs: Int64 = 900,
        pauseHangoverMs: Int64 = 420,
        chantMode: Bool = false
    ) -> [TimedAudioSlice] {
        guard !samples.isEmpty, sampleRate > 0 else { return [] }
        let frameSize = 512
        let totalMs = max(Int64(1), Int64(samples.count) * 1000 / Int64(sampleRate))
        let numFrames = samples.count / frameSize
        if numFrames <= 0 {
            return [TimedAudioSlice(index: 1, startMs: 0, endMs: totalMs, samples: samples)]
        }

        let fallback = EnergyVadDetector()
        var probs = [Float](repeating: 0, count: numFrames)
        var rmsVals = [Float](repeating: 0, count: numFrames)
        for i in 0..<numFrames {
            let off = i * frameSize
            let frame = Array(samples[off..<(off + frameSize)])
            let p: Float
            if let provider = speechProbProvider {
                p = provider(frame)
            } else {
                p = fallback.adaptiveSpeechProbability(frame: frame)
            }
            probs[i] = min(1.0, max(0.0, p))
            rmsVals[i] = EnergyVadDetector.computeRms(frame)
        }

        let frameMs = Double(frameSize * 1000) / Double(sampleRate)
        let startThresh: Float = chantMode ? 0.42 : 0.44
        let endThresh: Float = chantMode ? 0.25 : 0.28
        let effectiveHangoverMs = chantMode ? max(pauseHangoverMs, 850) : pauseHangoverMs
        let effectiveMaxMs = chantMode ? min(maxSegmentMs, 8_000) : maxSegmentMs
        let preRollFrames = max(1, Int(160.0 / frameMs))
        let hangoverFrames = max(2, Int(Double(effectiveHangoverMs) / frameMs))
        let minFrames = max(4, Int(Double(minSegmentMs) / frameMs))
        let maxFrames = max(minFrames + 4, Int(Double(effectiveMaxMs) / frameMs))
        let searchTailFrames = max(4, Int(1_500.0 / frameMs))

        var slices: [TimedAudioSlice] = []
        var inSpeech = false
        var speechStart = 0
        var silenceRun = 0
        var consecutiveStart = 0

        func emitSlice(fromFrame: Int, toFrameExclusive: Int) {
            let sFrame = min(max(0, fromFrame), numFrames - 1)
            let eFrame = min(max(sFrame + 1, toFrameExclusive), numFrames)
            let sSample = sFrame * frameSize
            let eSample = min(samples.count, eFrame * frameSize)
            guard eSample - sSample >= sampleRate / 5 else { return }
            let sMs = Int64(sSample) * 1000 / Int64(sampleRate)
            let eMs = max(sMs + 200, Int64(eSample) * 1000 / Int64(sampleRate))
            slices.append(TimedAudioSlice(
                index: slices.count + 1,
                startMs: sMs,
                endMs: eMs,
                samples: Array(samples[sSample..<eSample])
            ))
        }

        for i in 0..<numFrames {
            let p = probs[i]
            if !inSpeech {
                if p >= startThresh {
                    consecutiveStart += 1
                    if consecutiveStart >= 2 {
                        inSpeech = true
                        speechStart = max(0, i - consecutiveStart + 1 - preRollFrames)
                        silenceRun = 0
                        consecutiveStart = 0
                    }
                } else {
                    consecutiveStart = 0
                }
            } else {
                if p >= endThresh {
                    silenceRun = 0
                } else {
                    silenceRun += 1
                }
                let segFrames = i - speechStart + 1
                if silenceRun >= hangoverFrames {
                    let endExcl = max(speechStart + 1, i - max(0, silenceRun - 3) + 1)
                    if endExcl - speechStart >= minFrames {
                        emitSlice(fromFrame: speechStart, toFrameExclusive: endExcl)
                    }
                    inSpeech = false
                    silenceRun = 0
                } else if segFrames >= maxFrames {
                    let searchStart = max(speechStart + minFrames, i - searchTailFrames)
                    var maxRms: Float = 0.02
                    for k in searchStart...i {
                        if rmsVals[k] > maxRms { maxRms = rmsVals[k] }
                    }
                    var bestIdx = i
                    var bestScore = Float.infinity
                    for k in searchStart...i {
                        let norm = min(1.0, max(0.0, rmsVals[k] / maxRms))
                        let score = probs[k] + 0.30 * norm
                        if score < bestScore {
                            bestScore = score
                            bestIdx = k
                        }
                    }
                    emitSlice(fromFrame: speechStart, toFrameExclusive: bestIdx + 1)
                    speechStart = bestIdx + 1
                    silenceRun = 0
                }
            }
        }
        if inSpeech && (numFrames - speechStart) >= max(4, minFrames / 2) {
            emitSlice(fromFrame: speechStart, toFrameExclusive: numFrames)
        }

        if !slices.isEmpty {
            var merged: [TimedAudioSlice] = []
            for s in slices {
                if let prev = merged.last {
                    let prevDur = prev.endMs - prev.startMs
                    let curDur = s.endMs - s.startMs
                    let gap = s.startMs - prev.endMs
                    if (prevDur < 900 || curDur < 700) && gap <= 600 && (s.endMs - prev.startMs) <= maxSegmentMs {
                        let pStart = min(max(0, Int(prev.startMs * Int64(sampleRate) / 1000)), samples.count)
                        let cEnd = min(max(pStart, Int(s.endMs * Int64(sampleRate) / 1000)), samples.count)
                        merged[merged.count - 1] = TimedAudioSlice(
                            index: prev.index,
                            startMs: prev.startMs,
                            endMs: s.endMs,
                            samples: Array(samples[pStart..<cEnd])
                        )
                        continue
                    }
                }
                merged.append(TimedAudioSlice(
                    index: merged.count + 1,
                    startMs: s.startMs,
                    endMs: s.endMs,
                    samples: s.samples
                ))
            }
            return merged
        }

        var fallbackSlices: [TimedAudioSlice] = []
        let chunkSamples = max(sampleRate, Int(maxSegmentMs * Int64(sampleRate) / 1000))
        var off = 0
        while off < samples.count {
            let end = min(samples.count, off + chunkSamples)
            let sMs = Int64(off) * 1000 / Int64(sampleRate)
            let eMs = max(sMs + 200, Int64(end) * 1000 / Int64(sampleRate))
            fallbackSlices.append(TimedAudioSlice(
                index: fallbackSlices.count + 1,
                startMs: sMs,
                endMs: eMs,
                samples: Array(samples[off..<end])
            ))
            off = end
        }
        return fallbackSlices
    }

    public static func formatSrtTime(_ ms: Int64) -> String {
        let clamped = max(Int64(0), ms)
        let h = clamped / 3_600_000
        let m = (clamped % 3_600_000) / 60_000
        let s = (clamped % 60_000) / 1_000
        let milli = clamped % 1_000
        return String(format: "%02d:%02d:%02d,%03d", h, m, s, milli)
    }

    public static func formatVttTime(_ ms: Int64) -> String {
        let clamped = max(Int64(0), ms)
        let h = clamped / 3_600_000
        let m = (clamped % 3_600_000) / 60_000
        let s = (clamped % 60_000) / 1_000
        let milli = clamped % 1_000
        return String(format: "%02d:%02d:%02d.%03d", h, m, s, milli)
    }

    public static func formatAssTime(_ ms: Int64) -> String {
        let clamped = max(Int64(0), ms)
        let h = clamped / 3_600_000
        let m = (clamped % 3_600_000) / 60_000
        let s = (clamped % 60_000) / 1_000
        let cs = (clamped % 1_000) / 10
        return String(format: "%d:%02d:%02d.%02d", h, m, s, cs)
    }

    public static func formatCompactTime(_ ms: Int64) -> String {
        let clamped = max(Int64(0), ms)
        let totalSec = clamped / 1_000
        let h = totalSec / 3_600
        let m = (totalSec % 3_600) / 60
        let s = totalSec % 60
        let tenths = (clamped % 1_000) / 100
        if h > 0 {
            return String(format: "%d:%02d:%02d.%d", h, m, s, tenths)
        }
        return String(format: "%02d:%02d.%d", m, s, tenths)
    }

    public static func formatLrcTime(_ ms: Int64) -> String {
        let clamped = max(Int64(0), ms)
        let m = clamped / 60_000
        let s = (clamped % 60_000) / 1_000
        let cs = (clamped % 1_000) / 10
        return String(format: "%02d:%02d.%02d", m, s, cs)
    }

    /// Guarantees the chosen filename carries the extension matching `format`.
    public static func ensureExtension(fileName: String, format: SubtitleExportFormat) -> String {
        let trimmed = fileName.trimmingCharacters(in: .whitespacesAndNewlines)
        let base = trimmed.isEmpty ? "cohere-subtitles" : trimmed
        let ext = ".\(format.fileExtension)"
        if base.lowercased().hasSuffix(ext.lowercased()) {
            return base
        }
        return base + ext
    }

    /// Encodes subtitle text for file output, prepending UTF-8 BOM for `.txt` formats so
    /// Windows Notepad opens CJK text without mojibake.
    public static func encodeForFile(content: String, format: SubtitleExportFormat) -> Data {
        let needsBom = format == .txt || format == .txtTimestamps
        let payload = (needsBom && !content.hasPrefix("\u{FEFF}")) ? "\u{FEFF}\(content)" : content
        return Data(payload.utf8)
    }

    private static func escapeAss(_ raw: String) -> String {
        return raw
            .replacingOccurrences(of: "\r\n", with: "\\N")
            .replacingOccurrences(of: "\n", with: "\\N")
            .replacingOccurrences(of: "\r", with: "\\N")
            .replacingOccurrences(of: "{", with: "(")
            .replacingOccurrences(of: "}", with: ")")
    }
}
