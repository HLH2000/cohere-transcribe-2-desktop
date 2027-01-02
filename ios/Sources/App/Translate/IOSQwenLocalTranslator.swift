import Foundation

public enum IOSQwenModelVariant: String, CaseIterable, Identifiable, Codable, Sendable {
    case qwen35_08B = "qwen3_5_0_8b_q4km"
    case qwen35_2B = "qwen3_5_2b_q4km"
    case customGguf = "custom_qwen_gguf"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .qwen35_08B: return "Qwen3.5 0.8B (Q4_K_M 輕量精準)"
        case .qwen35_2B: return "Qwen3.5 2B (Q4_K_M 高精準旗艦)"
        case .customGguf: return "自訂本地 GGUF 模型檔案"
        }
    }

    public var shortBadgeZh: String {
        switch self {
        case .qwen35_08B: return "Qwen3.5 0.8B"
        case .qwen35_2B: return "Qwen3.5 2B"
        case .customGguf: return "自訂 GGUF"
        }
    }

    public var subtitleZh: String {
        switch self {
        case .qwen35_08B: return "語意準確、支援多語 • 約 508 MB • 較吃算力與電量（iPad 支援 Metal GPU 加速）"
        case .qwen35_2B: return "翻譯最自然準確，但非常吃運算資源與記憶體 • 約 1.19 GB（建議 8GB+ RAM iPad）"
        case .customGguf: return "從「檔案」App 匯入自行準備的 .gguf 模型（無需設定 API）"
        }
    }

    public var fileName: String {
        switch self {
        case .qwen35_08B: return "Qwen3.5-0.8B-Q4_K_M.gguf"
        case .qwen35_2B: return "Qwen3.5-2B-Q4_K_M.gguf"
        case .customGguf: return "custom.gguf"
        }
    }

    public var downloadURLString: String {
        switch self {
        case .qwen35_08B:
            return "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf"
        case .qwen35_2B:
            return "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf"
        case .customGguf:
            return ""
        }
    }

    public var expectedSizeBytes: Int64 {
        switch self {
        case .qwen35_08B: return 532_517_120
        case .qwen35_2B: return 1_280_835_840
        case .customGguf: return 0
        }
    }

    public var recommendedMinRamGB: Double {
        switch self {
        case .qwen35_08B: return 6.0
        case .qwen35_2B: return 8.0
        case .customGguf: return 6.0
        }
    }

    public var isBuiltInDownload: Bool {
        self != .customGguf
    }

    public static var modelsRootURL: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let root = docs.appendingPathComponent("QwenModels", isDirectory: true)
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        return root
    }

    public func directoryURL() -> URL {
        let dir = Self.modelsRootURL.appendingPathComponent(rawValue, isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    public func modelFileURL() -> URL {
        directoryURL().appendingPathComponent(fileName)
    }

    public static func hasGgufMagic(data: Data) -> Bool {
        guard data.count >= 4 else { return false }
        let b = [UInt8](data.prefix(4))
        return b[0] == 0x47 && b[1] == 0x47 && b[2] == 0x55 && b[3] == 0x46 // "GGUF"
    }

    public static func hasGgufMagic(at url: URL) -> Bool {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? handle.close() }
        let header = (try? handle.read(upToCount: 4)) ?? Data()
        return hasGgufMagic(data: header)
    }

    public func isDownloaded() -> Bool {
        let url = modelFileURL()
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? NSNumber else {
            return false
        }
        let minBytes: Int64 = isBuiltInDownload
            ? (expectedSizeBytes * 98) / 100
            : 10 * 1024 * 1024
        return size.int64Value >= minBytes && Self.hasGgufMagic(at: url)
    }

    public static func fromId(_ id: String) -> IOSQwenModelVariant {
        allCases.first(where: { $0.rawValue == id }) ?? .qwen35_08B
    }
}

/// Prompt builder and output cleaner matching Android `QwenPromptHelper` for Qwen3.5 non-thinking translation.
public enum IOSQwenPromptHelper {
    public static let stopStrings: [String] = [
        "<|im_end|>",
        "<|endoftext|>",
        "<|im_start|>",
        "<end_of_turn>",
        "<eos>"
    ]

    private static let thinkBlockRegex = try! NSRegularExpression(pattern: "<think>[\\s\\S]*?</think>", options: [.caseInsensitive])
    private static let unclosedThinkRegex = try! NSRegularExpression(pattern: "<think>[\\s\\S]*$", options: [.caseInsensitive])
    private static let specialTailRegex = try! NSRegularExpression(pattern: "(?:<\\|im_start\\|>|<start_of_turn>)[\\s\\S]*$", options: [])
    private static let specialTokensRegex = try! NSRegularExpression(pattern: "<\\|(?:im_end|endoftext|end|startoftext)\\|>|<end_of_turn>|<eos>|<bos>", options: [])
    private static let multiSpaceRegex = try! NSRegularExpression(pattern: " {2,}", options: [])

    public static func targetLanguageEnglishName(_ target: TargetLanguage) -> String {
        switch target {
        case .zhTW: return "Traditional Chinese (Taiwan, 繁體中文)"
        case .zhCN: return "Simplified Chinese (简体中文)"
        case .en: return "English"
        case .ja: return "Japanese"
        case .ko: return "Korean"
        case .fr: return "French"
        case .de: return "German"
        case .es: return "Spanish"
        case .it: return "Italian"
        case .la: return "Latin"
        case .pt: return "Portuguese"
        case .nl: return "Dutch"
        case .pl: return "Polish"
        case .el: return "Greek"
        case .vi: return "Vietnamese"
        case .ar: return "Arabic"
        }
    }

    public static func buildNonThinkingTranslationPrompt(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        strictRetry: Bool = false,
        matchedTerms: [(String, String)] = []
    ) -> String {
        let targetDesc = targetLanguageEnglishName(targetLanguage)
        let cleanText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let hint = GlossaryBiasing.buildLlmTerminologyHint(matchedTerms)
        let hintSuffix = hint.isEmpty ? "" : " \(hint)"

        let systemInstruction: String
        switch (strictRetry, targetLanguage) {
        case (true, .zhTW):
            systemInstruction = "你是專業字幕翻譯員。請將以下句子完整翻譯成現代白話的台灣繁體中文，嚴禁保留英文、日文或韓文原文，只輸出中文譯文。\(hintSuffix)"
        case (true, .zhCN):
            systemInstruction = "你是专业字幕翻译员。请将以下句子完整翻译成现代白话的简体中文，严禁保留外语原文，只输出中文译文。\(hintSuffix)"
        case (true, _):
            systemInstruction = "You are a subtitle translator. Translate the entire text into natural \(targetDesc). Do not copy the source language. Output only the translation.\(hintSuffix)"
        case (false, .zhTW):
            systemInstruction = "將以下外語字幕翻譯成自然口語的台灣繁體中文。只輸出繁體中文譯文，不要解釋。\(hintSuffix)"
        case (false, .zhCN):
            systemInstruction = "将以下外语字幕翻译成自然口语的简体中文。只输出简体中文译文，不要解释。\(hintSuffix)"
        case (false, _):
            systemInstruction = "Translate the following subtitle into natural \(targetDesc). Output only the \(targetDesc) translation, no explanations.\(hintSuffix)"
        }

        return "<|im_start|>system\n\(systemInstruction)<|im_end|>\n"
            + "<|im_start|>user\n\(cleanText)<|im_end|>\n"
            + "<|im_start|>assistant\n<think>\n\n</think>\n\n"
    }

    public static func computeMaxTokens(text: String, targetLanguage: TargetLanguage) -> Int {
        let isCjkTarget = (targetLanguage == .zhTW || targetLanguage == .zhCN || targetLanguage == .ja || targetLanguage == .ko)
        let asciiLetters = text.unicodeScalars.filter { (65...90).contains($0.value) || (97...122).contains($0.value) }.count
        let nonWs = max(1, text.unicodeScalars.filter { !CharacterSet.whitespacesAndNewlines.contains($0) }.count)
        if isCjkTarget && asciiLetters * 2 >= nonWs {
            return min(160, max(48, text.count + 28))
        }
        return min(192, max(48, text.count * 2 + 32))
    }

    public static func cleanTranslationOutput(_ raw: String) -> String {
        var cleaned = raw.replacingOccurrences(of: "\r\n", with: "\n")
        for regex in [thinkBlockRegex, unclosedThinkRegex, specialTailRegex, specialTokensRegex] {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = regex.stringByReplacingMatches(in: cleaned, options: [], range: range, withTemplate: "")
        }
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)

        if cleaned.hasPrefix("```") && cleaned.hasSuffix("```") && cleaned.count >= 6 {
            let inner = String(cleaned.dropFirst(3).dropLast(3)).trimmingCharacters(in: .whitespacesAndNewlines)
            if let nl = inner.firstIndex(of: "\n") {
                let firstLine = String(inner[..<nl])
                if !firstLine.isEmpty && firstLine.count <= 12 && firstLine.allSatisfy({ $0.isLetter }) {
                    cleaned = String(inner[inner.index(after: nl)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                } else {
                    cleaned = inner
                }
            } else {
                cleaned = inner
            }
        }

        if let dbl = cleaned.range(of: "\n\n") {
            let firstPara = String(cleaned[..<dbl.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
            if !firstPara.isEmpty {
                cleaned = firstPara
            }
        }

        cleaned = cleaned
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
        let wsRange = NSRange(cleaned.startIndex..., in: cleaned)
        cleaned = multiSpaceRegex.stringByReplacingMatches(in: cleaned, options: [], range: wsRange, withTemplate: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        if cleaned.hasPrefix("**") && cleaned.hasSuffix("**") && cleaned.count > 4 {
            let inner = String(cleaned.dropFirst(2).dropLast(2))
            if !inner.contains("**") {
                cleaned = inner.trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        if cleaned.count > 2 && cleaned.hasPrefix("\"") && cleaned.hasSuffix("\"") {
            let inner = String(cleaned.dropFirst().dropLast())
            if !inner.contains("\"") {
                cleaned = inner.trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        return cleaned
    }
}

/// On-device Qwen3.5 (0.8B / 2B / Custom GGUF) downloader + llama.cpp Metal/CPU translator for iOS & iPadOS.
@MainActor
public final class IOSQwenLocalTranslator: NSObject, ObservableObject {
    private final class EngineBox: @unchecked Sendable {
        let inferQueue = DispatchQueue(label: "com.cohere.transcribe.qwen.infer", qos: .userInitiated)
        let lock = NSLock()
        var activeSession: CohereLlamaSession?
        var activeSessionVariant: IOSQwenModelVariant?
        var cacheOrder: [String] = []
        var cacheMap: [String: TranslationOutput] = [:]
        var downloadDestinationURL: URL?
        static let maxCacheEntries = 256
    }

    @Published public private(set) var downloadedVariants: Set<IOSQwenModelVariant> = []
    @Published public private(set) var activeDownloadVariant: IOSQwenModelVariant?
    @Published public private(set) var downloadFraction: Double = 0
    @Published public private(set) var downloadStatusText: String = ""
    @Published public private(set) var loadedVariant: IOSQwenModelVariant?
    @Published public private(set) var loadedBackendLabel: String = ""
    @Published public private(set) var isLoadingModel: Bool = false
    @Published public private(set) var lastError: String?

    private let box = EngineBox()
    private var downloadSession: URLSession?
    private var currentDownloadTask: URLSessionDownloadTask?
    private var downloadCompletionHandler: ((Result<URL, Error>) -> Void)?

    public override init() {
        super.init()
        refreshDownloadedVariants()
    }

    public var isLoaded: Bool {
        box.lock.lock()
        defer { box.lock.unlock() }
        return box.activeSession != nil
    }

    public func refreshDownloadedVariants() {
        var found: Set<IOSQwenModelVariant> = []
        for variant in IOSQwenModelVariant.allCases where variant.isDownloaded() {
            found.insert(variant)
        }
        downloadedVariants = found
    }

    public func download(variant: IOSQwenModelVariant, autoLoadAfter: Bool = true, numThreads: Int = 4, useMetal: Bool = true) {
        guard variant.isBuiltInDownload, let url = URL(string: variant.downloadURLString) else {
            lastError = "此項目需使用「匯入 GGUF 檔案」"
            return
        }
        guard activeDownloadVariant == nil else { return }

        lastError = nil
        activeDownloadVariant = variant
        downloadFraction = 0
        downloadStatusText = "連線至 Hugging Face 準備下載 \(variant.shortBadgeZh)..."
        box.lock.lock()
        box.downloadDestinationURL = variant.modelFileURL()
        box.lock.unlock()

        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 60
        cfg.timeoutIntervalForResource = 3600
        let session = URLSession(configuration: cfg, delegate: self, delegateQueue: nil)
        downloadSession = session

        let task = session.downloadTask(with: url)
        currentDownloadTask = task
        downloadCompletionHandler = { [weak self] result in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.currentDownloadTask = nil
                self.downloadSession?.invalidateAndCancel()
                self.downloadSession = nil
                self.activeDownloadVariant = nil

                switch result {
                case .success(let finalURL):
                    self.downloadFraction = 1.0
                    self.downloadStatusText = "已完成下載：\(finalURL.lastPathComponent)"
                    self.refreshDownloadedVariants()
                    if autoLoadAfter {
                        self.loadModel(variant: variant, numThreads: numThreads, useMetal: useMetal)
                    }
                case .failure(let err):
                    if (err as NSError).code != NSURLErrorCancelled {
                        self.lastError = "下載失敗：\(err.localizedDescription)"
                    }
                    self.downloadStatusText = ""
                    self.downloadFraction = 0
                    self.refreshDownloadedVariants()
                }
            }
        }
        task.resume()
    }

    public func cancelDownload() {
        currentDownloadTask?.cancel()
        currentDownloadTask = nil
        downloadSession?.invalidateAndCancel()
        downloadSession = nil
        activeDownloadVariant = nil
        downloadFraction = 0
        downloadStatusText = "已取消下載"
    }

    public func importCustomGguf(from pickedURL: URL, autoLoadAfter: Bool = true, numThreads: Int = 4, useMetal: Bool = true) {
        lastError = nil
        let accessed = pickedURL.startAccessingSecurityScopedResource()
        defer { if accessed { pickedURL.stopAccessingSecurityScopedResource() } }

        guard IOSQwenModelVariant.hasGgufMagic(at: pickedURL) else {
            lastError = "所選檔案不是有效的 GGUF 格式（檔頭不符）"
            return
        }
        let dst = IOSQwenModelVariant.customGguf.modelFileURL()
        do {
            if FileManager.default.fileExists(atPath: dst.path) {
                try FileManager.default.removeItem(at: dst)
            }
            try FileManager.default.copyItem(at: pickedURL, to: dst)
            refreshDownloadedVariants()
            if autoLoadAfter {
                loadModel(variant: .customGguf, numThreads: numThreads, useMetal: useMetal)
            }
        } catch {
            lastError = "匯入 GGUF 失敗：\(error.localizedDescription)"
        }
    }

    public func deleteModel(_ variant: IOSQwenModelVariant) {
        if loadedVariant == variant {
            unloadModel()
        }
        try? FileManager.default.removeItem(at: variant.directoryURL())
        refreshDownloadedVariants()
    }

    public func loadModel(variant: IOSQwenModelVariant, numThreads: Int, useMetal: Bool) {
        guard variant.isDownloaded() else {
            lastError = "尚未下載 \(variant.displayNameZh)，請先點擊下載"
            return
        }
        isLoadingModel = true
        lastError = nil
        let modelPath = variant.modelFileURL().path
        let box = self.box

        box.inferQueue.async { [weak self] in
            box.lock.lock()
            let old = box.activeSession
            box.activeSession = nil
            box.activeSessionVariant = nil
            box.lock.unlock()
            old?.close()

            do {
                let session = try CohereLlamaSession(
                    modelPath: modelPath,
                    threads: numThreads,
                    useMetal: useMetal,
                    contextSize: 512
                )
                // Quick 1-token warm-up to compile Metal pipelines ahead of first live subtitle
                let warmPrompt = IOSQwenPromptHelper.buildNonThinkingTranslationPrompt(
                    text: "Hi",
                    sourceHint: .en,
                    targetLanguage: .zhTW,
                    strictRetry: false
                )
                _ = try? session.generate(
                    prompt: warmPrompt,
                    maxTokens: 1,
                    timeoutMs: 2500,
                    stopStrings: IOSQwenPromptHelper.stopStrings,
                    cancelCheck: nil,
                    onPartialText: nil
                )
                let label = "\(variant.shortBadgeZh) • \(session.backendLabel)"
                box.lock.lock()
                box.activeSession = session
                box.activeSessionVariant = variant
                box.cacheOrder.removeAll()
                box.cacheMap.removeAll()
                box.lock.unlock()

                Task { @MainActor [weak self] in
                    self?.loadedVariant = variant
                    self?.loadedBackendLabel = label
                    self?.isLoadingModel = false
                    self?.lastError = nil
                }
            } catch {
                let msg = error.localizedDescription
                Task { @MainActor [weak self] in
                    self?.loadedVariant = nil
                    self?.loadedBackendLabel = ""
                    self?.isLoadingModel = false
                    self?.lastError = msg
                }
            }
        }
    }

    public func unloadModel() {
        loadedVariant = nil
        loadedBackendLabel = ""
        isLoadingModel = false
        let box = self.box
        box.inferQueue.async {
            box.lock.lock()
            let old = box.activeSession
            box.activeSession = nil
            box.activeSessionVariant = nil
            box.cacheOrder.removeAll()
            box.cacheMap.removeAll()
            box.lock.unlock()
            old?.close()
        }
    }

    public nonisolated func translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        preferredVariant: IOSQwenModelVariant,
        isInterim: Bool,
        numThreads: Int,
        useMetal: Bool,
        bypassCache: Bool = false,
        onPartial: (@Sendable (String) -> Void)? = nil,
        glossaryEntries: [GlossaryEntry] = [],
        glossaryHash: String = ""
    ) async throws -> TranslationOutput {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else {
            return TranslationOutput(translatedText: "", detectedSourceLanguageCode: sourceLanguage.code, usedBackendLabel: "Qwen3.5", detectedConfidence: 0)
        }

        let detected = IOSOfflineLanguageDetector.detectBaseCode(clean, configuredSource: sourceLanguage)
        let cacheKey = "\(preferredVariant.rawValue)|\(detected.code)|\(targetLanguage.code)|\(glossaryHash)|\(clean)"
        if !bypassCache, let cached = getCache(cacheKey) {
            onPartial?(cached.translatedText)
            return cached
        }

        let box = self.box
        return try await withCheckedThrowingContinuation { continuation in
            box.inferQueue.async { [weak self] in
                guard let self else {
                    continuation.resume(throwing: CancellationError())
                    return
                }
                do {
                    let (session, variant) = try self.ensureSessionLocked(
                        preferredVariant: preferredVariant,
                        numThreads: numThreads,
                        useMetal: useMetal
                    )
                    let normalized = ScriptLanguageResolver.normalizeForTranslation(clean)
                    let chunks = ScriptLanguageResolver.splitForHttpChunks(normalized, maxChars: 220)
                    let addSpace = !(targetLanguage == .zhTW || targetLanguage == .zhCN || targetLanguage == .ja)
                    var parts: [String] = []

                    for chunk in chunks {
                        let piece = chunk.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !piece.isEmpty else { continue }
                        let prefix = parts.joined(separator: addSpace ? " " : "")
                        let matchedTerms = GlossaryBiasing.matchTranslationTerms(sourceText: piece, entries: glossaryEntries)

                        let runChunk: (Bool) throws -> String = { strict in
                            let prompt = IOSQwenPromptHelper.buildNonThinkingTranslationPrompt(
                                text: piece,
                                sourceHint: sourceLanguage,
                                targetLanguage: targetLanguage,
                                strictRetry: strict,
                                matchedTerms: matchedTerms
                            )
                            let maxTok = IOSQwenPromptHelper.computeMaxTokens(text: piece, targetLanguage: targetLanguage)
                            let timeoutMs = isInterim ? 2200 : 12000
                            let llamaPartialHandler: CohereLlamaPartialHandler?
                            if let onPartial {
                                llamaPartialHandler = { (partialRaw: String) in
                                    let cleanedPartial = IOSQwenPromptHelper.cleanTranslationOutput(partialRaw)
                                    guard !cleanedPartial.isEmpty else { return }
                                    let merged: String
                                    if prefix.isEmpty {
                                        merged = cleanedPartial
                                    } else {
                                        merged = addSpace ? "\(prefix) \(cleanedPartial)" : "\(prefix)\(cleanedPartial)"
                                    }
                                    onPartial(merged)
                                }
                            } else {
                                llamaPartialHandler = nil
                            }
                            let raw = try session.generate(
                                prompt: prompt,
                                maxTokens: maxTok,
                                timeoutMs: timeoutMs,
                                stopStrings: IOSQwenPromptHelper.stopStrings,
                                cancelCheck: nil,
                                onPartialText: llamaPartialHandler
                            )
                            return IOSQwenPromptHelper.cleanTranslationOutput(raw)
                        }

                        var out = try runChunk(false)
                        if out.isEmpty || ScriptLanguageResolver.looksUntranslated(
                            sourceText: piece,
                            translatedText: out,
                            srcCode: detected.code,
                            tgtCode: targetLanguage.code
                        ) {
                            if let retry = try? runChunk(true), !retry.isEmpty {
                                if out.isEmpty || !ScriptLanguageResolver.looksUntranslated(
                                    sourceText: piece,
                                    translatedText: retry,
                                    srcCode: detected.code,
                                    tgtCode: targetLanguage.code
                                ) {
                                    out = retry
                                }
                            }
                        }

                        if !out.isEmpty {
                            parts.append(out)
                        }
                    }

                    let finalText = parts.joined(separator: addSpace ? " " : "").trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !finalText.isEmpty else {
                        throw NSError(
                            domain: "com.cohere.transcribe.qwen",
                            code: 30,
                            userInfo: [NSLocalizedDescriptionKey: "\(variant.shortBadgeZh) 未回傳有效譯文"]
                        )
                    }

                    let result = TranslationOutput(
                        translatedText: finalText,
                        detectedSourceLanguageCode: detected.code,
                        usedBackendLabel: "\(variant.shortBadgeZh) (\(session.backendLabel))",
                        detectedConfidence: detected.confidence
                    )
                    if !bypassCache && !isInterim {
                        self.putCache(cacheKey, result)
                    }
                    continuation.resume(returning: result)
                } catch {
                    continuation.resume(throwing: error)
                }
            }
        }
    }

    private nonisolated func ensureSessionLocked(
        preferredVariant: IOSQwenModelVariant,
        numThreads: Int,
        useMetal: Bool
    ) throws -> (CohereLlamaSession, IOSQwenModelVariant) {
        box.lock.lock()
        if let existing = box.activeSession, let existingVariant = box.activeSessionVariant, existingVariant == preferredVariant {
            box.lock.unlock()
            return (existing, existingVariant)
        }
        box.lock.unlock()

        let targetVariant: IOSQwenModelVariant
        if preferredVariant.isDownloaded() {
            targetVariant = preferredVariant
        } else if let fallback = IOSQwenModelVariant.allCases.first(where: { $0.isDownloaded() }) {
            targetVariant = fallback
        } else {
            throw NSError(
                domain: "com.cohere.transcribe.qwen",
                code: 31,
                userInfo: [NSLocalizedDescriptionKey: "尚未下載本機 Qwen3.5 模型，請至「模型與設定」一鍵下載 Qwen3.5 0.8B 或 2B"]
            )
        }

        let session = try CohereLlamaSession(
            modelPath: targetVariant.modelFileURL().path,
            threads: numThreads,
            useMetal: useMetal,
            contextSize: 512
        )

        let label = "\(targetVariant.shortBadgeZh) • \(session.backendLabel)"
        box.lock.lock()
        let old = box.activeSession
        box.activeSession = session
        box.activeSessionVariant = targetVariant
        box.cacheOrder.removeAll()
        box.cacheMap.removeAll()
        box.lock.unlock()
        old?.close()

        Task { @MainActor [weak self] in
            self?.loadedVariant = targetVariant
            self?.loadedBackendLabel = label
            self?.isLoadingModel = false
            self?.lastError = nil
        }
        return (session, targetVariant)
    }

    private nonisolated func getCache(_ key: String) -> TranslationOutput? {
        box.lock.lock()
        defer { box.lock.unlock() }
        return box.cacheMap[key]
    }

    private nonisolated func putCache(_ key: String, _ value: TranslationOutput) {
        box.lock.lock()
        defer { box.lock.unlock() }
        if box.cacheMap[key] == nil {
            box.cacheOrder.append(key)
            if box.cacheOrder.count > EngineBox.maxCacheEntries, let evicted = box.cacheOrder.first {
                box.cacheOrder.removeFirst()
                box.cacheMap.removeValue(forKey: evicted)
            }
        }
        box.cacheMap[key] = value
    }
}

extension IOSQwenLocalTranslator: URLSessionDownloadDelegate {
    public nonisolated func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didWriteData bytesWritten: Int64,
        totalBytesWritten: Int64,
        totalBytesExpectedToWrite: Int64
    ) {
        Task { @MainActor [weak self] in
            guard let self, let variant = self.activeDownloadVariant else { return }
            let expected = totalBytesExpectedToWrite > 0 ? totalBytesExpectedToWrite : variant.expectedSizeBytes
            let frac = expected > 0 ? min(1.0, max(0.0, Double(totalBytesWritten) / Double(expected))) : 0
            self.downloadFraction = frac
            self.downloadStatusText = "下載 \(variant.shortBadgeZh)：\(LatencyFormatter.formatBytes(totalBytesWritten)) / \(LatencyFormatter.formatBytes(expected))（\(Int(frac * 100))%）"
        }
    }

    public nonisolated func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didFinishDownloadingTo location: URL
    ) {
        var movedResult: Result<URL, Error>
        do {
            if let http = downloadTask.response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                throw NSError(
                    domain: "com.cohere.transcribe.qwen",
                    code: http.statusCode,
                    userInfo: [NSLocalizedDescriptionKey: "伺服器回傳 HTTP \(http.statusCode)"]
                )
            }
            guard IOSQwenModelVariant.hasGgufMagic(at: location) else {
                throw NSError(
                    domain: "com.cohere.transcribe.qwen",
                    code: 33,
                    userInfo: [NSLocalizedDescriptionKey: "下載的檔案不是有效的 GGUF 模型（請檢查網路連線）"]
                )
            }
            box.lock.lock()
            let targetURL = box.downloadDestinationURL
            box.lock.unlock()
            guard let dst = targetURL else {
                throw CancellationError()
            }
            if FileManager.default.fileExists(atPath: dst.path) {
                try FileManager.default.removeItem(at: dst)
            }
            try FileManager.default.moveItem(at: location, to: dst)
            movedResult = .success(dst)
        } catch {
            movedResult = .failure(error)
        }

        Task { @MainActor [weak self] in
            let handler = self?.downloadCompletionHandler
            self?.downloadCompletionHandler = nil
            handler?(movedResult)
        }
    }

    public nonisolated func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let error else { return }
        Task { @MainActor [weak self] in
            let handler = self?.downloadCompletionHandler
            self?.downloadCompletionHandler = nil
            handler?(.failure(error))
        }
    }
}
