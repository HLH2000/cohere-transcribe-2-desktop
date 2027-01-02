import Foundation
import SwiftUI
#if canImport(Translation)
import Translation
#endif

public struct TranslationOutput: Equatable, Sendable {
    public let translatedText: String
    public let detectedSourceLanguageCode: String
    public let usedBackendLabel: String
    public let detectedConfidence: Float

    public init(
        translatedText: String,
        detectedSourceLanguageCode: String,
        usedBackendLabel: String,
        detectedConfidence: Float = 1.0
    ) {
        self.translatedText = translatedText
        self.detectedSourceLanguageCode = detectedSourceLanguageCode
        self.usedBackendLabel = usedBackendLabel
        self.detectedConfidence = detectedConfidence
    }
}

/// Bridges background translation requests to SwiftUI's iOS 18+ `.translationTask` modifier.
@MainActor
public final class AppleTranslationCoordinator: ObservableObject {
    #if canImport(Translation)
    @Published public var configuration: TranslationSession.Configuration?
    #endif

    private struct PendingRequest {
        let text: String
        let continuation: CheckedContinuation<String, Error>
    }

    private var activeSourceId: String?
    private var activeTargetId: String?
    private var pendingQueue: [PendingRequest] = []
    private var isExecuting = false

    public init() {}

    public func translate(text: String, sourceCode: String, targetLanguage: TargetLanguage) async throws -> String {
        #if canImport(Translation)
        let normSrc = Self.normalizeAppleSource(sourceCode)
        let targetId = targetLanguage.appleLocaleIdentifier

        return try await withCheckedThrowingContinuation { cont in
            pendingQueue.append(PendingRequest(text: text, continuation: cont))
            let newSource = normSrc.map { Locale.Language(identifier: $0) }
            let newTarget = Locale.Language(identifier: targetId)

            if activeSourceId != normSrc || activeTargetId != targetId || configuration == nil {
                activeSourceId = normSrc
                activeTargetId = targetId
                configuration = TranslationSession.Configuration(source: newSource, target: newTarget)
            } else if !isExecuting {
                configuration?.invalidate()
            }
        }
        #else
        throw NSError(
            domain: "com.cohere.transcribe.translate",
            code: 100,
            userInfo: [NSLocalizedDescriptionKey: "此環境不支援 Apple Translation 框架"]
        )
        #endif
    }

    #if canImport(Translation)
    public func handle(session: TranslationSession) async {
        guard !pendingQueue.isEmpty else { return }
        isExecuting = true
        defer { isExecuting = false }

        while !pendingQueue.isEmpty {
            let req = pendingQueue.removeFirst()
            do {
                let response = try await session.translate(req.text)
                req.continuation.resume(returning: response.targetText)
            } catch {
                req.continuation.resume(throwing: error)
            }
        }
    }
    #endif

    public func cancelAllPending() {
        let err = CancellationError()
        while !pendingQueue.isEmpty {
            pendingQueue.removeFirst().continuation.resume(throwing: err)
        }
    }

    private static func normalizeAppleSource(_ code: String) -> String? {
        let c = code.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if c.isEmpty || c == "auto" || c == "und" {
            return nil
        }
        if c == "zh" || c == "cmn" || c == "zh-cn" || c == "zh-hans" {
            return "zh-Hans"
        }
        if c == "zh-tw" || c == "zh-hant" {
            return "zh-Hant-TW"
        }
        return c.split(separator: "-", maxSplits: 1).first.map(String.init)
    }
}

/// Low-latency Google `translate_a/single` online direct translator with LRU cache & cooldown.
public final class IOSGoogleDirectTranslator {
    private static let maxCacheEntries = 256
    private static let maxChunkChars = 280
    private static let rateLimitCooldownSec: TimeInterval = 30.0
    private static let ioCooldownSec: TimeInterval = 6.0

    private let baseSession: URLSession
    private let interimSession: URLSession
    private let lock = NSLock()
    private var cacheOrder: [String] = []
    private var cacheMap: [String: TranslationOutput] = [:]
    private var cooldownUntil: Date = .distantPast

    public init() {
        let baseCfg = URLSessionConfiguration.default
        baseCfg.timeoutIntervalForRequest = 3.0
        baseCfg.timeoutIntervalForResource = 4.0
        self.baseSession = URLSession(configuration: baseCfg)

        let interimCfg = URLSessionConfiguration.default
        interimCfg.timeoutIntervalForRequest = 1.8
        interimCfg.timeoutIntervalForResource = 2.2
        self.interimSession = URLSession(configuration: interimCfg)
    }

    public func isInCooldown() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return Date() < cooldownUntil
    }

    public func translate(
        text: String,
        sourceCodeHint: String,
        targetLanguage: TargetLanguage,
        isInterim: Bool = false,
        bypassCache: Bool = false,
        glossaryHash: String = ""
    ) async throws -> TranslationOutput {
        let cleanText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanText.isEmpty else {
            return TranslationOutput(translatedText: "", detectedSourceLanguageCode: sourceCodeHint, usedBackendLabel: "Google 線上直譯", detectedConfidence: 0)
        }

        let initialSl = Self.normalizeSlParam(sourceCodeHint)
        let cacheKey = "\(cleanText)\u{1F}\(initialSl)\u{1F}\(targetLanguage.code)\u{1F}\(glossaryHash)"
        if !bypassCache, let cached = getCache(cacheKey) {
            return cached
        }

        let session = isInterim ? interimSession : baseSession
        let normalized = ScriptLanguageResolver.normalizeForTranslation(cleanText)

        var usedSl = initialSl
        var result: (String, String?)
        do {
            result = try await executeChunked(session: session, text: normalized, slParam: usedSl, targetLanguage: targetLanguage)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if (error as NSError).domain == NSURLErrorDomain {
                tripCooldown(Self.ioCooldownSec)
            }
            throw error
        }

        if usedSl != "auto" && ScriptLanguageResolver.looksUntranslated(sourceText: cleanText, translatedText: result.0, srcCode: usedSl, tgtCode: targetLanguage.code) {
            usedSl = "auto"
            let retry = try await executeChunked(session: session, text: normalized, slParam: usedSl, targetLanguage: targetLanguage)
            if !retry.0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                result = retry
            }
        }

        let translatedText = result.0.trimmingCharacters(in: .whitespacesAndNewlines)
        let detectedSource = Self.normalizeDetectedSource(result.1, fallback: usedSl)
        if translatedText.isEmpty || ScriptLanguageResolver.countLeakedSourceScriptChars(sourceText: cleanText, translatedText: translatedText, tgtCode: targetLanguage.code) > 0 {
            throw NSError(
                domain: "com.cohere.transcribe.translate",
                code: 10,
                userInfo: [NSLocalizedDescriptionKey: "Google 線上直譯結果不完整或未翻譯（\(detectedSource) → \(targetLanguage.code)）"]
            )
        }

        clearCooldown()
        let out = TranslationOutput(
            translatedText: translatedText,
            detectedSourceLanguageCode: detectedSource,
            usedBackendLabel: "Google 線上直譯",
            detectedConfidence: detectedSource != "auto" ? 0.95 : 0.70
        )
        if !bypassCache {
            putCache(cacheKey, out)
            if usedSl != initialSl {
                putCache("\(cleanText)\u{1F}\(usedSl)\u{1F}\(targetLanguage.code)\u{1F}\(glossaryHash)", out)
            }
        }
        return out
    }

    private func executeChunked(
        session: URLSession,
        text: String,
        slParam: String,
        targetLanguage: TargetLanguage
    ) async throws -> (String, String?) {
        let chunks = ScriptLanguageResolver.splitForHttpChunks(text, maxChars: Self.maxChunkChars)
        var combined = ""
        var detected: String?

        for chunk in chunks where !chunk.isEmpty {
            var comps = URLComponents(string: "https://translate.googleapis.com/translate_a/single")!
            comps.queryItems = [
                URLQueryItem(name: "client", value: "gtx"),
                URLQueryItem(name: "sl", value: slParam),
                URLQueryItem(name: "tl", value: targetLanguage.code),
                URLQueryItem(name: "dt", value: "t"),
                URLQueryItem(name: "q", value: chunk)
            ]
            guard let url = comps.url else { continue }
            let (data, response) = try await session.data(from: url)
            if let http = response as? HTTPURLResponse {
                if http.statusCode == 429 || http.statusCode == 403 {
                    tripCooldown(Self.rateLimitCooldownSec)
                    throw NSError(
                        domain: "com.cohere.transcribe.translate",
                        code: http.statusCode,
                        userInfo: [NSLocalizedDescriptionKey: "Google 線上直譯受限 (HTTP \(http.statusCode))"]
                    )
                }
                if !(200...299).contains(http.statusCode) {
                    if http.statusCode >= 500 { tripCooldown(Self.ioCooldownSec) }
                    throw NSError(
                        domain: "com.cohere.transcribe.translate",
                        code: http.statusCode,
                        userInfo: [NSLocalizedDescriptionKey: "Google 線上直譯錯誤 (HTTP \(http.statusCode))"]
                    )
                }
            }
            let body = String(data: data, encoding: .utf8) ?? ""
            let parsed = try GoogleTranslateResponseParser.parse(body)
            combined.append(parsed.translatedText)
            if detected == nil, let d = parsed.detectedSourceLanguage, !d.isEmpty {
                detected = d
            }
        }
        return (combined, detected)
    }

    private func getCache(_ key: String) -> TranslationOutput? {
        lock.lock()
        defer { lock.unlock() }
        return cacheMap[key]
    }

    private func putCache(_ key: String, _ value: TranslationOutput) {
        lock.lock()
        defer { lock.unlock() }
        if cacheMap[key] == nil {
            cacheOrder.append(key)
            if cacheOrder.count > Self.maxCacheEntries, let evicted = cacheOrder.first {
                cacheOrder.removeFirst()
                cacheMap.removeValue(forKey: evicted)
            }
        }
        cacheMap[key] = value
    }

    private func tripCooldown(_ seconds: TimeInterval) {
        lock.lock()
        defer { lock.unlock() }
        let target = Date().addingTimeInterval(seconds)
        if target > cooldownUntil { cooldownUntil = target }
    }

    private func clearCooldown() {
        lock.lock()
        defer { lock.unlock() }
        cooldownUntil = .distantPast
    }

    public static func normalizeSlParam(_ code: String) -> String {
        let c = code.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if c.isEmpty || c == "auto" || c == "und" { return "auto" }
        let base = c.split(separator: "-", maxSplits: 1).first.map(String.init) ?? c
        if base == "zh" || base == "cmn" { return "zh-CN" }
        return base
    }

    public static func normalizeDetectedSource(_ raw: String?, fallback: String) -> String {
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let candidate = (trimmed?.isEmpty == false ? trimmed! : fallback.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
        if candidate.isEmpty || candidate == "und" { return "auto" }
        if ["zh-cn", "zh-tw", "zh-hans", "zh-hant", "cmn"].contains(candidate) { return "zh" }
        return candidate.split(separator: "-", maxSplits: 1).first.map(String.init) ?? candidate
    }
}

/// OpenAI / Ollama / LM Studio compatible chat-completions translator.
public final class IOSCustomApiTranslator {
    private let session: URLSession

    public init() {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 20
        cfg.timeoutIntervalForResource = 45
        self.session = URLSession(configuration: cfg)
    }

    public func translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        endpointUrl: String,
        apiKey: String,
        modelName: String,
        matchedTerms: [(String, String)] = []
    ) async throws -> TranslationOutput {
        let trimmedUrl = endpointUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard (trimmedUrl.hasPrefix("http://") || trimmedUrl.hasPrefix("https://")),
              let url = URL(string: trimmedUrl) else {
            throw NSError(
                domain: "com.cohere.transcribe.translate",
                code: 20,
                userInfo: [NSLocalizedDescriptionKey: "請在設定中填入有效的 API Endpoint URL"]
            )
        }

        let model = modelName.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveModel = model.isEmpty ? "gpt-4o-mini" : model
        let hint = GlossaryBiasing.buildLlmTerminologyHint(matchedTerms)
        let hintSuffix = hint.isEmpty ? "" : " \(hint)"
        let bodyDict: [String: Any] = [
            "model": effectiveModel,
            "temperature": 0.1,
            "messages": [
                [
                    "role": "system",
                    "content": "You are a professional translator. Translate the user's text faithfully into \(targetLanguage.displayNameZh) (\(targetLanguage.code)). Output ONLY the translated text without explanations.\(hintSuffix)"
                ],
                [
                    "role": "user",
                    "content": text
                ]
            ]
        ]

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        let keyTrimmed = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if !keyTrimmed.isEmpty {
            request.setValue("Bearer \(keyTrimmed)", forHTTPHeaderField: "Authorization")
        }
        request.httpBody = try JSONSerialization.data(withJSONObject: bodyDict, options: [])

        let (data, response) = try await session.data(for: request)
        let bodyStr = String(data: data, encoding: .utf8) ?? ""
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw NSError(
                domain: "com.cohere.transcribe.translate",
                code: http.statusCode,
                userInfo: [NSLocalizedDescriptionKey: "翻譯 API 錯誤 (HTTP \(http.statusCode)): \(bodyStr.prefix(180))"]
            )
        }
        let translated = try Self.parseOpenAiCompatibleResponse(data)
        return TranslationOutput(
            translatedText: translated,
            detectedSourceLanguageCode: sourceLanguage.code,
            usedBackendLabel: "API (\(effectiveModel))"
        )
    }

    private static let thinkBlockRegex = try! NSRegularExpression(pattern: "<think>[\\s\\S]*?</think>", options: [.caseInsensitive])
    private static let unclosedThinkRegex = try! NSRegularExpression(pattern: "<think>[\\s\\S]*$", options: [.caseInsensitive])

    public static func cleanLlmTranslationOutput(_ raw: String) -> String {
        let nsRange = NSRange(raw.startIndex..., in: raw)
        var cleaned = thinkBlockRegex.stringByReplacingMatches(in: raw, options: [], range: nsRange, withTemplate: "")
        let nsRange2 = NSRange(cleaned.startIndex..., in: cleaned)
        cleaned = unclosedThinkRegex.stringByReplacingMatches(in: cleaned, options: [], range: nsRange2, withTemplate: "")
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix("```") && cleaned.hasSuffix("```") && cleaned.count >= 6 {
            cleaned = String(cleaned.dropFirst(3).dropLast(3)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return cleaned
    }

    public static func parseOpenAiCompatibleResponse(_ data: Data) throws -> String {
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw NSError(domain: "com.cohere.transcribe.translate", code: 21, userInfo: [NSLocalizedDescriptionKey: "無法解析翻譯 API JSON"])
        }
        if let choices = json["choices"] as? [[String: Any]],
           let msg = choices.first?["message"] as? [String: Any],
           let content = msg["content"] as? String {
            let trimmed = cleanLlmTranslationOutput(content)
            if !trimmed.isEmpty { return trimmed }
        }
        if let msg = json["message"] as? [String: Any] {
            if let content = msg["content"] as? String {
                let trimmed = cleanLlmTranslationOutput(content)
                if !trimmed.isEmpty { return trimmed }
            }
            if let arr = msg["content"] as? [[String: Any]],
               let text = arr.first?["text"] as? String {
                let trimmed = cleanLlmTranslationOutput(text)
                if !trimmed.isEmpty { return trimmed }
            }
        }
        throw NSError(domain: "com.cohere.transcribe.translate", code: 22, userInfo: [NSLocalizedDescriptionKey: "翻譯 API 未回傳有效文字"])
    }
}

/// Shared iOS translation router enforcing exact v1.6.0 script guards, MarianMT INT8 ONNX primary engine, and OpenCC conversion.
public final class IOSTranslationRouter {
    public let marianTranslator: IOSMarianOnnxTranslator
    public let qwenTranslator: IOSQwenLocalTranslator
    public let googleDirect = IOSGoogleDirectTranslator()
    public let customApi = IOSCustomApiTranslator()
    public let appleCoordinator: AppleTranslationCoordinator

    public struct RouteRequest: Sendable {
        public let text: String
        public let sourceLanguage: CohereLanguage
        public let targetLanguage: TargetLanguage
        public let backend: IOSTranslatorBackend
        public let convertChineseToTraditional: Bool
        public let apiEndpoint: String
        public let apiKey: String
        public let apiModel: String
        public let isInterim: Bool
        public let numThreads: Int
        public let qwenVariant: IOSQwenModelVariant
        public let qwenUseMetal: Bool
        public let bypassCache: Bool
        public let glossaryEntries: [GlossaryEntry]
        public let glossaryHash: String
        public let chantMode: Bool
        public let onPartialTranslation: (@Sendable (String) -> Void)?

        public init(
            text: String,
            sourceLanguage: CohereLanguage,
            targetLanguage: TargetLanguage,
            backend: IOSTranslatorBackend,
            convertChineseToTraditional: Bool,
            apiEndpoint: String = "",
            apiKey: String = "",
            apiModel: String = "gpt-4o-mini",
            isInterim: Bool = false,
            numThreads: Int = 4,
            qwenVariant: IOSQwenModelVariant = .qwen35_08B,
            qwenUseMetal: Bool = true,
            bypassCache: Bool = false,
            glossaryEntries: [GlossaryEntry] = [],
            glossaryHash: String = "",
            chantMode: Bool = false,
            onPartialTranslation: (@Sendable (String) -> Void)? = nil
        ) {
            self.text = text
            self.sourceLanguage = sourceLanguage
            self.targetLanguage = targetLanguage
            self.backend = backend
            self.convertChineseToTraditional = convertChineseToTraditional
            self.apiEndpoint = apiEndpoint
            self.apiKey = apiKey
            self.apiModel = apiModel
            self.isInterim = isInterim
            self.numThreads = numThreads
            self.qwenVariant = qwenVariant
            self.qwenUseMetal = qwenUseMetal
            self.bypassCache = bypassCache
            self.glossaryEntries = glossaryEntries
            self.glossaryHash = glossaryHash
            self.chantMode = chantMode
            self.onPartialTranslation = onPartialTranslation
        }
    }

    public init(
        appleCoordinator: AppleTranslationCoordinator,
        marianTranslator: IOSMarianOnnxTranslator = IOSMarianOnnxTranslator(),
        qwenTranslator: IOSQwenLocalTranslator
    ) {
        self.appleCoordinator = appleCoordinator
        self.marianTranslator = marianTranslator
        self.qwenTranslator = qwenTranslator
    }

    public func translate(_ req: RouteRequest) async throws -> TranslationOutput {
        let cleanText = req.text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanText.isEmpty else {
            return TranslationOutput(translatedText: "", detectedSourceLanguageCode: req.sourceLanguage.code, usedBackendLabel: "", detectedConfidence: 0)
        }

        let rawBase = req.targetLanguage.code.lowercased().split(separator: "-", maxSplits: 1).first.map(String.init) ?? ""
        let targetBase = rawBase == "cmn" ? "zh" : rawBase

        // Tier-1 Catholic liturgical chant & prayer aligner (instant, offline, canonical Taiwan Catholic translations)
        if let aligned = LiturgicalChantAligner.align(
            cleanText,
            chantMode: req.chantMode || req.sourceLanguage == .la
        ) {
            if let direct = LiturgicalChantAligner.translateForTarget(aligned, targetCode: req.targetLanguage.code) {
                return postProcessZhTw(
                    TranslationOutput(
                        translatedText: direct,
                        detectedSourceLanguageCode: aligned.detectedLang,
                        usedBackendLabel: aligned.detectedLang == "it" ? "天主教禮儀經文對齊（離線）" : "天主教禮儀聖歌對齊（離線）",
                        detectedConfidence: aligned.confidence
                    ),
                    req: req
                )
            }
        }

        // Pure-Chinese OpenCC shortcut (protects Japanese kanji sentences!)
        if targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceHint: req.sourceLanguage) {
            return postProcessZhTw(
                TranslationOutput(
                    translatedText: cleanText,
                    detectedSourceLanguageCode: "zh",
                    usedBackendLabel: (req.targetLanguage == .zhTW) ? "OpenCC 繁中轉換" : "原語言直出",
                    detectedConfidence: req.sourceLanguage == .zh ? 1.0 : 0.85
                ),
                req: req
            )
        }

        if let strong = ScriptLanguageResolver.detectByScript(cleanText), strong.code == targetBase {
            return postProcessZhTw(
                TranslationOutput(
                    translatedText: cleanText,
                    detectedSourceLanguageCode: strong.code,
                    usedBackendLabel: "原語言直出",
                    detectedConfidence: strong.confidence
                ),
                req: req
            )
        }

        let isLatinText = req.sourceLanguage == .la || (req.sourceLanguage == .auto && ScriptLanguageResolver.looksLikeLatin(cleanText))
        let slHint = isLatinText
            ? "la"
            : Self.computeGoogleSourceHint(text: cleanText, configuredSource: req.sourceLanguage, targetBase: targetBase)

        switch req.backend {
        case .marianMt:
            do {
                let out = try await marianTranslator.translate(
                    text: cleanText,
                    sourceLanguage: isLatinText ? .la : req.sourceLanguage,
                    targetLanguage: req.targetLanguage,
                    convertChineseToTraditional: req.convertChineseToTraditional,
                    isInterim: req.isInterim,
                    numThreads: req.numThreads,
                    bypassCache: req.bypassCache,
                    glossaryHash: req.glossaryHash
                )
                return postProcessZhTw(out, req: req)
            } catch is CancellationError {
                throw CancellationError()
            } catch let marianErr {
                if req.isInterim { throw marianErr }
                if isLatinText || req.targetLanguage == .la {
                    if let gOut = try? await googleDirect.translate(text: cleanText, sourceCodeHint: isLatinText ? "la" : slHint, targetLanguage: req.targetLanguage, isInterim: false, bypassCache: req.bypassCache, glossaryHash: req.glossaryHash) {
                        return postProcessZhTw(
                            TranslationOutput(translatedText: gOut.translatedText, detectedSourceLanguageCode: gOut.detectedSourceLanguageCode, usedBackendLabel: "\(gOut.usedBackendLabel)（拉丁備援）", detectedConfidence: gOut.detectedConfidence),
                            req: req
                        )
                    }
                    throw marianErr
                }
                // Seamless fallback to Apple Offline Translation (e.g., ->ko or before Marian pack is downloaded)
                if let appleText = try? await appleCoordinator.translate(text: cleanText, sourceCode: slHint, targetLanguage: req.targetLanguage) {
                    return postProcessZhTw(
                        TranslationOutput(translatedText: appleText, detectedSourceLanguageCode: slHint, usedBackendLabel: "Apple 離線（MarianMT 備援）"),
                        req: req
                    )
                }
                throw marianErr
            }

        case .localQwen:
            let convertTw = (req.targetLanguage == .zhTW)
            let partialHandler: (@Sendable (String) -> Void)?
            if let onPartial = req.onPartialTranslation {
                partialHandler = { @Sendable (partial: String) in
                    let displayPartial = convertTw ? OpenCcBundleLoader.shared.toTraditional(partial) : partial
                    onPartial(displayPartial)
                }
            } else {
                partialHandler = nil
            }
            let out: TranslationOutput = try await qwenTranslator.translate(
                text: cleanText,
                sourceLanguage: isLatinText ? .la : req.sourceLanguage,
                targetLanguage: req.targetLanguage,
                preferredVariant: req.qwenVariant,
                isInterim: req.isInterim,
                numThreads: req.numThreads,
                useMetal: req.qwenUseMetal,
                bypassCache: req.bypassCache,
                onPartial: partialHandler,
                glossaryEntries: req.glossaryEntries,
                glossaryHash: req.glossaryHash
            )
            return postProcessZhTw(out, req: req)

        case .customApi:
            let matchedTerms = GlossaryBiasing.matchTranslationTerms(sourceText: cleanText, entries: req.glossaryEntries)
            let out = try await customApi.translate(
                text: cleanText,
                sourceLanguage: isLatinText ? .la : req.sourceLanguage,
                targetLanguage: req.targetLanguage,
                endpointUrl: req.apiEndpoint,
                apiKey: req.apiKey,
                modelName: req.apiModel,
                matchedTerms: matchedTerms
            )
            return postProcessZhTw(out, req: req)

        case .appleOffline:
            // Apple Translation framework has no Latin pack: route open-vocab Latin via MarianMT mulEn -> Google Direct (sl=la)
            if isLatinText || req.targetLanguage == .la {
                if req.targetLanguage != .la && marianTranslator.hasAnyInstalledPack,
                   let mOut = try? await marianTranslator.translate(
                       text: cleanText,
                       sourceLanguage: .la,
                       targetLanguage: req.targetLanguage,
                       convertChineseToTraditional: req.convertChineseToTraditional,
                       isInterim: req.isInterim,
                       numThreads: req.numThreads,
                       bypassCache: req.bypassCache,
                       glossaryHash: req.glossaryHash
                   ) {
                    return postProcessZhTw(mOut, req: req)
                }
                let fb = try await googleDirect.translate(text: cleanText, sourceCodeHint: isLatinText ? "la" : slHint, targetLanguage: req.targetLanguage, isInterim: req.isInterim, bypassCache: req.bypassCache, glossaryHash: req.glossaryHash)
                return postProcessZhTw(
                    TranslationOutput(
                        translatedText: fb.translatedText,
                        detectedSourceLanguageCode: fb.detectedSourceLanguageCode,
                        usedBackendLabel: "\(fb.usedBackendLabel)（拉丁備援）",
                        detectedConfidence: fb.detectedConfidence
                    ),
                    req: req
                )
            }
            do {
                let text = try await appleCoordinator.translate(text: cleanText, sourceCode: slHint, targetLanguage: req.targetLanguage)
                return postProcessZhTw(
                    TranslationOutput(translatedText: text, detectedSourceLanguageCode: slHint, usedBackendLabel: "Apple 原生離線"),
                    req: req
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if marianTranslator.hasAnyInstalledPack,
                   let mOut = try? await marianTranslator.translate(
                       text: cleanText,
                       sourceLanguage: req.sourceLanguage,
                       targetLanguage: req.targetLanguage,
                       convertChineseToTraditional: req.convertChineseToTraditional,
                       isInterim: req.isInterim,
                       numThreads: req.numThreads,
                       bypassCache: req.bypassCache,
                       glossaryHash: req.glossaryHash
                   ) {
                    return postProcessZhTw(
                        TranslationOutput(
                            translatedText: mOut.translatedText,
                            detectedSourceLanguageCode: mOut.detectedSourceLanguageCode,
                            usedBackendLabel: "\(mOut.usedBackendLabel)（Apple 離線備援）",
                            detectedConfidence: mOut.detectedConfidence
                        ),
                        req: req
                    )
                }
                let fb = try await googleDirect.translate(text: cleanText, sourceCodeHint: slHint, targetLanguage: req.targetLanguage, isInterim: req.isInterim, bypassCache: req.bypassCache, glossaryHash: req.glossaryHash)
                return postProcessZhTw(
                    TranslationOutput(
                        translatedText: fb.translatedText,
                        detectedSourceLanguageCode: fb.detectedSourceLanguageCode,
                        usedBackendLabel: "\(fb.usedBackendLabel)（離線備援回退）",
                        detectedConfidence: fb.detectedConfidence
                    ),
                    req: req
                )
            }

        case .hybridDirect:
            if !googleDirect.isInCooldown() {
                do {
                    let out = try await googleDirect.translate(text: cleanText, sourceCodeHint: slHint, targetLanguage: req.targetLanguage, isInterim: req.isInterim, bypassCache: req.bypassCache, glossaryHash: req.glossaryHash)
                    return postProcessZhTw(out, req: req)
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if marianTranslator.hasAnyInstalledPack,
                       let mOut = try? await marianTranslator.translate(
                           text: cleanText,
                           sourceLanguage: req.sourceLanguage,
                           targetLanguage: req.targetLanguage,
                           convertChineseToTraditional: req.convertChineseToTraditional,
                           isInterim: req.isInterim,
                           numThreads: req.numThreads,
                           bypassCache: req.bypassCache,
                           glossaryHash: req.glossaryHash
                       ) {
                        return postProcessZhTw(
                            TranslationOutput(
                                translatedText: mOut.translatedText,
                                detectedSourceLanguageCode: mOut.detectedSourceLanguageCode,
                                usedBackendLabel: "\(mOut.usedBackendLabel)（自動備援）",
                                detectedConfidence: mOut.detectedConfidence
                            ),
                            req: req
                        )
                    }
                    if req.isInterim { throw error }
                    let text = try await appleCoordinator.translate(text: cleanText, sourceCode: slHint, targetLanguage: req.targetLanguage)
                    return postProcessZhTw(
                        TranslationOutput(translatedText: text, detectedSourceLanguageCode: slHint, usedBackendLabel: "Apple 離線（自動備援）"),
                        req: req
                    )
                }
            } else {
                if marianTranslator.hasAnyInstalledPack,
                   let mOut = try? await marianTranslator.translate(
                       text: cleanText,
                       sourceLanguage: req.sourceLanguage,
                       targetLanguage: req.targetLanguage,
                       convertChineseToTraditional: req.convertChineseToTraditional,
                       isInterim: req.isInterim,
                       numThreads: req.numThreads,
                       bypassCache: req.bypassCache,
                       glossaryHash: req.glossaryHash
                   ) {
                    return postProcessZhTw(
                        TranslationOutput(
                            translatedText: mOut.translatedText,
                            detectedSourceLanguageCode: mOut.detectedSourceLanguageCode,
                            usedBackendLabel: "\(mOut.usedBackendLabel)（冷卻備援）",
                            detectedConfidence: mOut.detectedConfidence
                        ),
                        req: req
                    )
                }
                let text = try await appleCoordinator.translate(text: cleanText, sourceCode: slHint, targetLanguage: req.targetLanguage)
                return postProcessZhTw(
                    TranslationOutput(translatedText: text, detectedSourceLanguageCode: slHint, usedBackendLabel: "Apple 離線（冷卻備援）"),
                    req: req
                )
            }
        }
    }

    private func postProcessZhTw(_ out: TranslationOutput, req: RouteRequest) -> TranslationOutput {
        var processed = GlossaryBiasing.applyPostTranslationGlossary(
            sourceText: req.text,
            translatedText: out.translatedText,
            entries: req.glossaryEntries
        )
        if req.targetLanguage == .zhTW {
            processed = OpenCcBundleLoader.shared.toTraditional(processed)
            processed = GlossaryBiasing.preserveTargetTermsAfterOpenCc(
                sourceText: req.text,
                convertedText: processed,
                entries: req.glossaryEntries,
                toTraditionalFn: { OpenCcBundleLoader.shared.toTraditional($0) }
            )
        }
        return TranslationOutput(
            translatedText: processed,
            detectedSourceLanguageCode: out.detectedSourceLanguageCode,
            usedBackendLabel: out.usedBackendLabel,
            detectedConfidence: out.detectedConfidence
        )
    }

    public static func computeGoogleSourceHint(text: String, configuredSource: CohereLanguage, targetBase: String) -> String {
        if let strong = ScriptLanguageResolver.detectByScript(text) {
            return strong.code
        }
        if configuredSource == .auto { return "auto" }
        if ScriptLanguageResolver.isPureLatinForNonLatinHint(text, hint: configuredSource) { return "auto" }
        if configuredSource.code == targetBase && targetBase != "zh" { return "auto" }
        return configuredSource.code
    }
}
