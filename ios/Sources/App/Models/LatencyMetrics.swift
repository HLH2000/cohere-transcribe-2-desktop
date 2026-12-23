import Foundation

public enum InputMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case systemAudio = "system_audio"
    case microphone = "microphone"
    case mediaFile = "media_file"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .systemAudio: return "跨 App 螢幕廣播"
        case .microphone: return "麥克風即時收音"
        case .mediaFile: return "影片／音檔模式"
        }
    }

    public var shortLabelZh: String {
        switch self {
        case .systemAudio: return "跨 App"
        case .microphone: return "麥克風"
        case .mediaFile: return "影片／音檔"
        }
    }

    public static func fromId(_ id: String) -> InputMode {
        allCases.first(where: { $0.rawValue == id }) ?? .systemAudio
    }
}

public struct LatencyMeasurement: Equatable, Sendable {
    public let inputMode: InputMode
    public let timestampMs: Int64
    public let sourceLabel: String
    public let audioDurationSec: Double
    public let captureOrDecodeLatencyMs: Int64
    public let featureLatencyMs: Int64
    public let encoderLatencyMs: Int64
    public let firstTokenLatencyMs: Int64
    public let asrLatencyMs: Int64
    public let translateLatencyMs: Int64
    public let totalLatencyMs: Int64
    public let rtf: Double
    public let chunkCount: Int
    public let tokenCount: Int

    public init(
        inputMode: InputMode,
        timestampMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        sourceLabel: String = "",
        audioDurationSec: Double,
        captureOrDecodeLatencyMs: Int64,
        featureLatencyMs: Int64 = 0,
        encoderLatencyMs: Int64 = 0,
        firstTokenLatencyMs: Int64,
        asrLatencyMs: Int64,
        translateLatencyMs: Int64,
        totalLatencyMs: Int64,
        rtf: Double,
        chunkCount: Int = 1,
        tokenCount: Int = 0
    ) {
        self.inputMode = inputMode
        self.timestampMs = timestampMs
        self.sourceLabel = sourceLabel
        self.audioDurationSec = audioDurationSec
        self.captureOrDecodeLatencyMs = captureOrDecodeLatencyMs
        self.featureLatencyMs = featureLatencyMs
        self.encoderLatencyMs = encoderLatencyMs
        self.firstTokenLatencyMs = firstTokenLatencyMs
        self.asrLatencyMs = asrLatencyMs
        self.translateLatencyMs = translateLatencyMs
        self.totalLatencyMs = totalLatencyMs
        self.rtf = rtf
        self.chunkCount = chunkCount
        self.tokenCount = tokenCount
    }

    public var processingSpeedX: Double {
        guard audioDurationSec > 0 && totalLatencyMs > 0 else { return 0 }
        return audioDurationSec / (Double(totalLatencyMs) / 1000.0)
    }
}

public struct ModeLatencyStats: Equatable, Sendable {
    public let mode: InputMode
    public let sampleCount: Int
    public let latest: LatencyMeasurement?
    private let totalLatencySumMs: Int64
    private let firstTokenLatencySumMs: Int64
    private let firstTokenCount: Int
    private let asrLatencySumMs: Int64
    private let translateLatencySumMs: Int64
    private let translateCount: Int
    private let decodeLatencySumMs: Int64
    private let rtfSum: Double

    public init(
        mode: InputMode,
        sampleCount: Int = 0,
        latest: LatencyMeasurement? = nil,
        totalLatencySumMs: Int64 = 0,
        firstTokenLatencySumMs: Int64 = 0,
        firstTokenCount: Int = 0,
        asrLatencySumMs: Int64 = 0,
        translateLatencySumMs: Int64 = 0,
        translateCount: Int = 0,
        decodeLatencySumMs: Int64 = 0,
        rtfSum: Double = 0
    ) {
        self.mode = mode
        self.sampleCount = sampleCount
        self.latest = latest
        self.totalLatencySumMs = totalLatencySumMs
        self.firstTokenLatencySumMs = firstTokenLatencySumMs
        self.firstTokenCount = firstTokenCount
        self.asrLatencySumMs = asrLatencySumMs
        self.translateLatencySumMs = translateLatencySumMs
        self.translateCount = translateCount
        self.decodeLatencySumMs = decodeLatencySumMs
        self.rtfSum = rtfSum
    }

    public var avgTotalLatencyMs: Int64 { sampleCount > 0 ? totalLatencySumMs / Int64(sampleCount) : 0 }
    public var avgFirstTokenLatencyMs: Int64 { firstTokenCount > 0 ? firstTokenLatencySumMs / Int64(firstTokenCount) : 0 }
    public var avgAsrLatencyMs: Int64 { sampleCount > 0 ? asrLatencySumMs / Int64(sampleCount) : 0 }
    public var avgTranslateLatencyMs: Int64 { translateCount > 0 ? translateLatencySumMs / Int64(translateCount) : 0 }
    public var avgDecodeLatencyMs: Int64 { sampleCount > 0 ? decodeLatencySumMs / Int64(sampleCount) : 0 }
    public var avgRtf: Double { sampleCount > 0 ? rtfSum / Double(sampleCount) : 0 }

    public func record(_ m: LatencyMeasurement) -> ModeLatencyStats {
        precondition(m.inputMode == mode, "Expected mode \(mode), got \(m.inputMode)")
        return ModeLatencyStats(
            mode: mode,
            sampleCount: sampleCount + 1,
            latest: m,
            totalLatencySumMs: totalLatencySumMs + m.totalLatencyMs,
            firstTokenLatencySumMs: firstTokenLatencySumMs + (m.firstTokenLatencyMs > 0 ? m.firstTokenLatencyMs : 0),
            firstTokenCount: firstTokenCount + (m.firstTokenLatencyMs > 0 ? 1 : 0),
            asrLatencySumMs: asrLatencySumMs + m.asrLatencyMs,
            translateLatencySumMs: translateLatencySumMs + (m.translateLatencyMs > 0 ? m.translateLatencyMs : 0),
            translateCount: translateCount + (m.translateLatencyMs > 0 ? 1 : 0),
            decodeLatencySumMs: decodeLatencySumMs + m.captureOrDecodeLatencyMs,
            rtfSum: rtfSum + m.rtf
        )
    }

    public func reset() -> ModeLatencyStats {
        ModeLatencyStats(mode: mode)
    }
}

public enum LatencyFormatter {
    public static func formatMs(_ ms: Int64) -> String {
        let safe = max(0, ms)
        if safe < 1_000 {
            return "\(safe) ms"
        }
        return String(format: "%.2f s", Double(safe) / 1000.0)
    }

    public static func formatRtf(_ rtf: Double) -> String {
        String(format: "%.2f", max(0.0, rtf))
    }

    public static func formatSpeedX(_ speedX: Double) -> String {
        String(format: "%.1fx", max(0.0, speedX))
    }

    public static func formatBytes(_ bytes: Int64) -> String {
        let b = Double(max(0, bytes))
        if b >= 1_073_741_824.0 {
            return String(format: "%.2f GB", b / 1_073_741_824.0)
        } else if b >= 1_048_576.0 {
            return String(format: "%.1f MB", b / 1_048_576.0)
        } else if b >= 1_024.0 {
            return String(format: "%.0f KB", b / 1_024.0)
        } else {
            return "\(bytes) B"
        }
    }
}
