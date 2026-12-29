import Foundation

public struct IOSModelFileSpec: Equatable, Sendable {
    public let fileName: String
    public let urlString: String
    public let expectedSizeBytes: Int64
}

public enum IOSExecutionProvider: String, CaseIterable, Identifiable, Codable, Sendable {
    case cpu = "cpu"
    case coreml = "coreml"
    case xnnpack = "xnnpack"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .cpu: return "CPU 多核心（推薦／最穩定）"
        case .coreml: return "CoreML（ANE / GPU 加速）"
        case .xnnpack: return "XNNPACK（ARM NEON 加速）"
        }
    }

    public var descriptionZh: String {
        switch self {
        case .cpu: return "全機型穩定相容，Nano 與 Full 模型皆可流暢運作"
        case .coreml: return "透過 Neural Engine 加速相容子圖；不支援算子自動回退 CPU"
        case .xnnpack: return "使用 ARM SIMD 最佳化算子；若未啟用自動回退 CPU"
        }
    }

    public var ortProvider: CohereOrtProvider {
        switch self {
        case .cpu: return .CPU
        case .coreml: return .coreML
        case .xnnpack: return .XNNPACK
        }
    }
}

public enum IOSModelVariant: String, CaseIterable, Identifiable, Codable, Sendable {
    case nanoInt8 = "cohere_2_nano_int8"
    case fullInt8 = "cohere_2_full_int8"
    case customLocal = "custom_local"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .nanoInt8: return "Cohere Transcribe 2.0 Nano (450M INT8)"
        case .fullInt8: return "Cohere Transcribe 2.0 Full (2.1B INT8)"
        case .customLocal: return "自訂本地模型資料夾"
        }
    }

    public var subtitleZh: String {
        switch self {
        case .nanoInt8: return "推薦預設 • 約 955 MB • 低延遲且適合所有 iPhone / iPad"
        case .fullInt8: return "最高精準度 • 約 2.91 GB • 僅建議 12–16 GB RAM 的 iPad Pro"
        case .customLocal: return "透過「檔案」App 匯入已下載的 ONNX 模型資料夾"
        }
    }

    public var totalApproxBytes: Int64 {
        switch self {
        case .nanoInt8: return 954_702_000
        case .fullInt8: return 2_911_793_697
        case .customLocal: return 0
        }
    }

    public var isBuiltInDownload: Bool {
        self != .customLocal
    }

    public var files: [IOSModelFileSpec] {
        switch self {
        case .nanoInt8:
            return [
                IOSModelFileSpec(
                    fileName: "cohere-encoder.int8.onnx",
                    urlString: "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/cohere-encoder.int8.onnx",
                    expectedSizeBytes: 754_558_826
                ),
                IOSModelFileSpec(
                    fileName: "cohere-decoder.int8.onnx",
                    urlString: "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/cohere-decoder.int8.onnx",
                    expectedSizeBytes: 199_935_724
                ),
                IOSModelFileSpec(
                    fileName: "tokens.txt",
                    urlString: "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/tokens.txt",
                    expectedSizeBytes: 207_432
                )
            ]
        case .fullInt8:
            return [
                IOSModelFileSpec(
                    fileName: "encoder.int8.onnx",
                    urlString: "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/encoder.int8.onnx",
                    expectedSizeBytes: 3_785_103
                ),
                IOSModelFileSpec(
                    fileName: "encoder.int8.weights",
                    urlString: "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/encoder.int8.weights",
                    expectedSizeBytes: 2_705_631_232
                ),
                IOSModelFileSpec(
                    fileName: "decoder.int8.onnx",
                    urlString: "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/decoder.int8.onnx",
                    expectedSizeBytes: 202_169_930
                ),
                IOSModelFileSpec(
                    fileName: "tokens.txt",
                    urlString: "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/tokens.txt",
                    expectedSizeBytes: 207_432
                )
            ]
        case .customLocal:
            return []
        }
    }

    public static var modelsRootURL: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let root = docs.appendingPathComponent("Models", isDirectory: true)
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        return root
    }

    public func directoryURL(customPath: String = "") -> URL {
        if !isBuiltInDownload && !customPath.isEmpty {
            return URL(fileURLWithPath: customPath, isDirectory: true)
        }
        let url = Self.modelsRootURL.appendingPathComponent(rawValue, isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    public func isDownloaded(customPath: String = "") -> Bool {
        let dir = directoryURL(customPath: customPath)
        guard let _ = ModelPaths.resolveFromDirectory(dir) else { return false }
        if !isBuiltInDownload { return true }
        let fm = FileManager.default
        return files.allSatisfy { spec in
            let fileURL = dir.appendingPathComponent(spec.fileName)
            guard let attrs = try? fm.attributesOfItem(atPath: fileURL.path),
                  let size = attrs[.size] as? NSNumber else {
                return false
            }
            return size.int64Value >= (spec.expectedSizeBytes * 99) / 100
        }
    }

    public func downloadedBytes(customPath: String = "") -> Int64 {
        let dir = directoryURL(customPath: customPath)
        let fm = FileManager.default
        guard let items = try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.fileSizeKey], options: []) else {
            return 0
        }
        return items.reduce(Int64(0)) { sum, url in
            let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            return sum + Int64(size)
        }
    }

    public func resolvePaths(customPath: String = "") -> ModelPaths? {
        ModelPaths.resolveFromDirectory(directoryURL(customPath: customPath))
    }

    public static var physicalMemoryGB: Double {
        Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824.0
    }

    public static var isFullModelMemoryRecommended: Bool {
        physicalMemoryGB >= 10.0
    }
}

public enum IOSSenseVoicePack {
    public static let id = "sensevoice_small_int8"
    public static let displayNameZh = "SenseVoice-Small INT8（高速草稿）"
    public static let totalApproxBytes: Int64 = 229_236_000

    public static let files: [IOSModelFileSpec] = [
        IOSModelFileSpec(
            fileName: "model.int8.onnx",
            urlString: "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/model.int8.onnx",
            expectedSizeBytes: 228_897_000
        ),
        IOSModelFileSpec(
            fileName: "tokens.txt",
            urlString: "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/tokens.txt",
            expectedSizeBytes: 339_000
        )
    ]

    public static func directoryURL() -> URL {
        let url = IOSModelVariant.modelsRootURL.appendingPathComponent(id, isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    public static func isDownloaded() -> Bool {
        let dir = directoryURL()
        let fm = FileManager.default
        let okFiles = files.allSatisfy { spec in
            let url = dir.appendingPathComponent(spec.fileName)
            guard let attrs = try? fm.attributesOfItem(atPath: url.path),
                  let size = attrs[.size] as? NSNumber else {
                return false
            }
            return size.int64Value >= (spec.expectedSizeBytes * 90) / 100
        }
        return okFiles && resolvePaths() != nil
    }

    public static func resolvePaths() -> SenseVoiceModelPaths? {
        SenseVoiceModelPaths.resolveFromDirectory(directoryURL())
    }
}

