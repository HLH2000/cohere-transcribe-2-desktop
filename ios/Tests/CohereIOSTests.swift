import CoreVideo
import XCTest
@testable import CohereTranscribeIOS

final class CohereIOSTests: XCTestCase {

    func testMelFeatureExtractorReferenceAndSilence() {
        let extractor = CohereMelFeatureExtractor()
        // Pure silence -> hasSignal == false
        let silence = Array(repeating: Float(0), count: 16_000)
        let silentMel = extractor.extract(silence)
        XCTAssertEqual(silentMel.numMels, 128)
        XCTAssertEqual(silentMel.numFrames, 100)
        XCTAssertFalse(silentMel.hasSignal)

        // 1 second 440 Hz sine wave -> hasSignal == true, finite values, normalized shape [128, 100]
        let tone: [Float] = (0..<16_000).map { i in
            0.25 * sin(2.0 * Float.pi * 440.0 * Float(i) / 16_000.0)
        }
        let toneMel = extractor.extract(tone)
        XCTAssertEqual(toneMel.numMels, 128)
        XCTAssertEqual(toneMel.numFrames, 100)
        XCTAssertEqual(toneMel.data.count, 128 * 100)
        XCTAssertTrue(toneMel.hasSignal)
        XCTAssertTrue(toneMel.data.allSatisfy { $0.isFinite })
    }

    func testCohereTokenizerV2PromptAndByteFallback() throws {
        let vocab = """
        \u{2581} 0
        <|startofcontext|> 1
        <|startoftranscript|> 2
        <|pnc|> 3
        <|clean|> 4
        <|verbatim|> 5
        <|unklang|> 6
        <|ja|> 7
        <|endoftext|> 8
        <0xE4> 9
        <0xB8> 10
        <0xAD> 11
        \u{2581}Hello 12
        \u{2581}world 13
        """
        let tokenizer = try CohereTokenizer.fromString(vocab)
        XCTAssertEqual(tokenizer.eosId, 8)
        let autoPrompt = try tokenizer.buildV2PromptIds(language: .auto, mode: .clean)
        XCTAssertEqual(autoPrompt, [0, 1, 2, 3, 4, 6])
        let jaPrompt = try tokenizer.buildV2PromptIds(language: .ja, mode: .verbatim)
        XCTAssertEqual(jaPrompt, [0, 1, 2, 3, 5, 7])

        // UTF-8 byte fallback: 中 = E4 B8 AD
        XCTAssertEqual(tokenizer.decodeIds([1, 9, 10, 11, 8]), "中")
        XCTAssertEqual(tokenizer.decodeIds([12, 13]), "Hello world")
    }

    func testSileroVadRealOnnxOnIOSSimulator() throws {
        let appBundle = Bundle(for: SileroVadEngine.self)
        guard let modelURL = SileroVadEngine.bundledModelURL(in: appBundle) else {
            XCTFail("Missing bundled silero_vad.onnx in app bundle")
            return
        }
        let vad = try SileroVadEngine(modelURL: modelURL)
        defer { vad.close() }

        let silence = Array(repeating: Float(0), count: SileroVadEngine.frameSamples)
        let pSilence = try vad.predictSpeechProbability(frame512: silence)
        XCTAssertLessThan(pSilence, 0.25, "Silence should have low speech probability, got \(pSilence)")

        // Deterministic pseudo-random low-level noise
        var seed: UInt64 = 123456789
        var noiseMaxProb: Float = 0
        for _ in 0..<10 {
            var frame = Array(repeating: Float(0), count: SileroVadEngine.frameSamples)
            for i in 0..<frame.count {
                seed = seed &* 6364136223846793005 &+ 1442695040888963407
                let v = Float(Int32(truncatingIfNeeded: seed >> 33)) / Float(Int32.max)
                frame[i] = v * 0.05
            }
            let p = try vad.predictSpeechProbability(frame512: frame)
            noiseMaxProb = max(noiseMaxProb, p)
        }
        XCTAssertLessThan(noiseMaxProb, 0.5, "White noise should not trigger high speech probability")
        vad.reset()
        XCTAssertGreaterThanOrEqual(try vad.predictSpeechProbability(frame512: silence), 0)
    }

    func testOpenCcTaiwanTraditionalAndJapaneseProtection() throws {
        let appBundle = Bundle(for: OpenCcBundleLoader.self)
        let converter = try OpenCcBundleLoader.shared.converter(in: appBundle)
        let converted = converter.convert("软件开发和视频字幕")
        XCTAssertTrue(converted.contains("軟體") || converted.contains("軟件"), "Expected Traditional Chinese conversion, got \(converted)")
        XCTAssertFalse(converted.contains("视频"), "Simplified '视频' should be converted, got \(converted)")

        // Japanese kanji protection guard
        XCTAssertFalse(ScriptLanguageResolver.isPureChineseCandidate("日本語のテスト", sourceHint: .auto))
        XCTAssertFalse(ScriptLanguageResolver.isPureChineseCandidate("今日は東京", sourceHint: .ja))
        XCTAssertTrue(ScriptLanguageResolver.isPureChineseCandidate("你好世界", sourceHint: .auto))
    }

    func testLiveSpeechSegmenterPauseAndHardSplit() {
        var step = 0
        let pattern: [Float] = Array(repeating: 0.9, count: 16) + Array(repeating: 0.05, count: 16)
        let seg = LiveSpeechSegmenter(
            config: VadConfig(
                startThreshold: 0.45,
                endThreshold: 0.28,
                minSpeechStartFrames: 2,
                hangoverSilenceMs: 300,
                minSpeechMs: 260,
                softSplitMs: 2_200,
                hardSplitMs: 3_800,
                preRollMs: 192,
                interimIntervalMs: 1_000,
                minInterimMs: 800,
                enableInterim: true,
                enableStrictVadFilter: false
            )
        ) { _ in
            let p = pattern[min(step, pattern.count - 1)]
            step += 1
            return p
        }

        let chunk = Array(repeating: Float(0.1), count: 512)
        var emittedEvents: [SegmenterEvent] = []
        for _ in 0..<32 {
            emittedEvents.append(contentsOf: seg.processSamples(chunk))
        }

        let finals = emittedEvents.compactMap { ev -> String? in
            if case .finalSegment(_, let reason) = ev { return reason }
            return nil
        }
        XCTAssertEqual(finals, ["pause"])
    }

    func testScriptLanguageResolverAndGoogleParser() throws {
        // Strong script override
        let ja = ScriptLanguageResolver.resolve(text: "こんにちは世界", hint: .en, candidates: [])
        XCTAssertEqual(ja.code, "ja")

        // Pure Latin under non-Latin hint should pass auto to Google
        let slHint = IOSTranslationRouter.computeGoogleSourceHint(text: "Hello everyone", configuredSource: .ja, targetBase: "zh")
        XCTAssertEqual(slHint, "auto")

        // Google parser
        let json = #"[[["你好","Hello",null,null,10],["世界"," world",null,null,10]],null,"en"]"#
        let parsed = try GoogleTranslateResponseParser.parse(json)
        XCTAssertEqual(parsed.translatedText, "你好世界")
        XCTAssertEqual(parsed.detectedSourceLanguage, "en")
    }

    func testRepetitionGuardSanitizerAndStickyTracker() {
        XCTAssertEqual(DecoderRepetitionGuard.detectLoopTrimLength(tokenIds: [1, 2, 7, 7, 7, 7, 7]), 4)
        XCTAssertEqual(DecoderRepetitionGuard.detectLoopTrimLength(tokenIds: [1, 2, 3, 2, 3, 2, 3]), 3)
        XCTAssertEqual(TranscriptSanitizer.clean("  ...  "), "")
        XCTAssertEqual(TranscriptSanitizer.clean("  Hello   world  "), "Hello world")

        let tracker = StickyLanguageTracker()
        tracker.observe(configured: .auto, detectedCode: "ja", confidence: 0.92, textLength: 14)
        XCTAssertEqual(tracker.effectiveLanguage(configured: .auto), .ja)
        tracker.onEmptyOrBlankResult()
        tracker.onEmptyOrBlankResult()
        tracker.onEmptyOrBlankResult()
        XCTAssertNil(tracker.lockedLanguage)
    }

    func testBroadcastPcmProtocolAndHistoryExport() {
        let samples: [Float] = (0..<512).map { Float($0) / 512.0 - 0.5 }
        let packet = BroadcastPcmProtocol.encodeFrame(samples: samples, sampleRate: 16_000, channels: 1)
        let parser = BroadcastPcmStreamParser()

        // Feed split across two chunks to test incremental framing
        let mid = packet.count / 2
        let part1 = parser.append(packet.prefix(mid))
        XCTAssertTrue(part1.isEmpty)
        let part2 = parser.append(packet.suffix(from: mid))
        XCTAssertEqual(part2.count, 1)
        XCTAssertEqual(part2[0].samples.count, 512)
        XCTAssertEqual(part2[0].samples[100], samples[100], accuracy: 0.002)

        let item = IOSHistoryItem(
            timestampMs: 1_700_000_000_000,
            sourceLangCode: "en",
            targetLangCode: "zh-TW",
            transcriptText: "Good morning",
            translatedText: "早安",
            audioDurationSec: 2.0,
            inferenceTimeMs: 320,
            rtf: 0.16,
            inputModeId: InputMode.systemAudio.rawValue
        )
        let srt = IOSHistoryRepository.exportToSrt([item])
        XCTAssertTrue(srt.contains("00:00:00,000 --> 00:00:02,000"))
        XCTAssertTrue(srt.contains("Good morning\n早安"))
        let txt = IOSHistoryRepository.exportToTxt([item])
        XCTAssertTrue(txt.contains("(en → zh-TW)"))
    }

    func testPiPRendererAndThreeModeLatencyStats() {
        for preset in PiPSubtitleAspectPreset.allCases {
            let pb = PiPSubtitleRenderer.renderPixelBuffer(
                original: "Testing PiP captions",
                translated: "子母畫面字幕測試",
                status: "跨 App • 420 ms",
                showOriginal: true,
                fontSize: 20,
                aspectPreset: preset
            )
            XCTAssertNotNil(pb)
            if let pb {
                XCTAssertEqual(CVPixelBufferGetWidth(pb), preset.pixelWidth)
                XCTAssertEqual(CVPixelBufferGetHeight(pb), preset.pixelHeight)
            }
        }
        XCTAssertEqual(PiPSubtitleAspectPreset.slimWide.pixelWidth, 1280)
        XCTAssertEqual(PiPSubtitleAspectPreset.slimWide.pixelHeight, 136)

        var stats = ModeLatencyStats(mode: .systemAudio)
        stats = stats.record(
            LatencyMeasurement(
                inputMode: .systemAudio,
                audioDurationSec: 2.0,
                captureOrDecodeLatencyMs: 20,
                firstTokenLatencyMs: 180,
                asrLatencyMs: 320,
                translateLatencyMs: 120,
                totalLatencyMs: 460,
                rtf: 0.16
            )
        )
        XCTAssertEqual(stats.sampleCount, 1)
        XCTAssertEqual(stats.avgTotalLatencyMs, 460)
        XCTAssertEqual(LatencyFormatter.formatMs(1_250), "1.25 s")
    }

    func testLocalQwenCatalogAndPromptHelper() {
        XCTAssertTrue(IOSQwenModelVariant.hasGgufMagic(data: Data([0x47, 0x47, 0x55, 0x46, 0x03])))
        XCTAssertFalse(IOSQwenModelVariant.hasGgufMagic(data: Data([0x50, 0x4B, 0x03, 0x04])))
        XCTAssertEqual(IOSQwenModelVariant.qwen35_08B.fileName, "Qwen3.5-0.8B-Q4_K_M.gguf")
        XCTAssertEqual(IOSQwenModelVariant.qwen35_2B.fileName, "Qwen3.5-2B-Q4_K_M.gguf")
        XCTAssertEqual(IOSTranslatorBackend.fromId("local_qwen"), .localQwen)

        let prompt = IOSQwenPromptHelper.buildNonThinkingTranslationPrompt(
            text: "Good morning everyone",
            sourceHint: .en,
            targetLanguage: .zhTW,
            strictRetry: false
        )
        XCTAssertTrue(prompt.contains("<|im_start|>assistant\n<think>\n\n</think>\n\n"))
        XCTAssertTrue(prompt.contains("Good morning everyone"))
        XCTAssertGreaterThanOrEqual(IOSQwenPromptHelper.computeMaxTokens(text: "Hello", targetLanguage: .zhTW), 48)

        XCTAssertEqual(
            IOSQwenPromptHelper.cleanTranslationOutput("<think>draft</think>\n\"大家早安\"\n\nExtra note"),
            "大家早安"
        )
    }

    func testMarianUnigramTokenizerRoutingBoolTensorAndThinkCleaning() throws {
        let sampleJson = """
        {
          "version": "1.0",
          "added_tokens": [
            {"id": 0, "content": "</s>", "special": true},
            {"id": 1, "content": "<unk>", "special": true},
            {"id": 9, "content": "<pad>", "special": true}
          ],
          "model": {
            "type": "Unigram",
            "unk_id": 1,
            "vocab": [
              ["</s>", 0.0],
              ["<unk>", 0.0],
              [">>cmn_Hant<<", -1.0],
              ["\\u2581", -2.0],
              ["\\u2581hello", -1.5],
              ["\\u2581world", -1.6],
              ["h", -5.0],
              ["e", -5.0],
              ["!", -1.2],
              ["<pad>", 0.0]
            ]
          }
        }
        """
        let tok = try SentencePieceUnigramTokenizer.fromJSONData(Data(sampleJson.utf8))
        XCTAssertEqual(tok.eosId, 0)
        XCTAssertEqual(tok.unkId, 1)
        XCTAssertEqual(tok.padId, 9)
        let encoded = tok.encode("hello world!", targetPrefixTag: ">>cmn_Hant<<")
        XCTAssertEqual(encoded, [2, 4, 5, 8])
        XCTAssertEqual(tok.decode([9, 2, 4, 5, 8, 0]), "hello world!")

        // Verify OrtBridge Bool tensor & 0-length float tensor creation for MarianMT decoder
        var flag: UInt8 = 1
        let boolTensor = try CohereOrtTensor(boolData: Data(bytes: &flag, count: 1), shape: [1])
        XCTAssertEqual(boolTensor.elementType, .bool)
        XCTAssertEqual(boolTensor.elementCount, 1)

        let emptyKv = try CohereOrtTensor(floatData: Data(), shape: [1, 8, 0, 64])
        XCTAssertEqual(emptyKv.elementType, .float32)
        XCTAssertEqual(emptyKv.elementCount, 0)

        // Verify MarianMT direct & English-pivot routing
        let installed: Set<IOSMarianModelPack> = [.enZh, .mulEn, .jaEn]
        XCTAssertEqual(
            IOSMarianOnnxTranslator.planRoute(sourceBase: "en", targetBase: "zh", targetLanguage: .zhTW, installedPacks: installed),
            .direct(pack: .enZh, prefixTag: nil)
        )
        XCTAssertEqual(
            IOSMarianOnnxTranslator.planRoute(sourceBase: "ja", targetBase: "zh", targetLanguage: .zhTW, installedPacks: installed),
            .pivotViaEnglish(firstPack: .jaEn, secondPack: .enZh, secondPrefixTag: nil)
        )
        XCTAssertEqual(
            IOSMarianOnnxTranslator.planRoute(sourceBase: "fr", targetBase: "zh", targetLanguage: .zhTW, installedPacks: installed),
            .pivotViaEnglish(firstPack: .mulEn, secondPack: .enZh, secondPrefixTag: nil)
        )

        // Verify Qwen3.5 <think> block stripping & offline detector
        XCTAssertEqual(
            IOSCustomApiTranslator.cleanLlmTranslationOutput("<think>reasoning</think>\n你好，世界。"),
            "你好，世界。"
        )
        XCTAssertEqual(IOSOfflineLanguageDetector.detectBaseCode("今日の会議は午後三時です。", configuredSource: .auto).code, "ja")
        XCTAssertEqual(IOSOfflineLanguageDetector.detectBaseCode("Hello, how are you today?", configuredSource: .auto).code, "en")
    }

    func testUiLocalizationCompleteness() {
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["zh-Hant-TW"]), .zhTW)
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["zh-HK"]), .zhTW)
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["zh-Hans-CN"]), .zhCN)
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["ja-JP"]), .ja)
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["ko-KR"]), .ko)
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["en-US"]), .en)
        XCTAssertEqual(IOSUiLanguage.system.resolve(preferredLanguages: ["fr-FR"]), .en)

        for code in ["system", "zh-TW", "en", "ja", "ko", "zh-CN"] {
            XCTAssertEqual(IOSUiLanguage.fromCode(code).rawValue, code)
        }
        XCTAssertEqual(IOSUiLanguage.fromCode("unknown-lang"), .system)

        for lang in IOSResolvedLanguage.allCases {
            let s = IOSAppStrings.forLanguage(lang)
            XCTAssertFalse(s.tabLive.isEmpty)
            XCTAssertFalse(s.tabHistory.isEmpty)
            XCTAssertFalse(s.tabSettings.isEmpty)
            XCTAssertFalse(s.uiLanguageLabel.isEmpty)
            XCTAssertFalse(s.quickStartTitle.isEmpty)
            XCTAssertFalse(s.pipEmptyPlaceholder.isEmpty)
            XCTAssertFalse(s.copyBilingual.isEmpty)
            XCTAssertFalse(s.copiedShort.isEmpty)

            for item in CohereLanguage.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
            }
            for item in TranscriptMode.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
            }
            for item in TargetLanguage.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
                _ = item.toCohereLanguage()
            }
            for item in InputMode.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
                XCTAssertFalse(item.shortLabel(in: lang).isEmpty)
            }
            for item in IOSModelVariant.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
                XCTAssertFalse(item.subtitle(in: lang).isEmpty)
            }
            for item in IOSExecutionProvider.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
                XCTAssertFalse(item.description(in: lang).isEmpty)
            }
            for item in IOSTranslatorBackend.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
            }
            for item in PiPSubtitleAspectPreset.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
            }
            for item in IOSMarianModelPack.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
                XCTAssertFalse(item.subtitle(in: lang).isEmpty)
                XCTAssertFalse(item.shortBadge(in: lang).isEmpty)
            }
            for item in IOSQwenModelVariant.allCases {
                XCTAssertFalse(item.displayName(in: lang).isEmpty)
                XCTAssertFalse(item.shortBadge(in: lang).isEmpty)
                XCTAssertFalse(item.subtitle(in: lang).isEmpty)
            }
        }
    }

    @MainActor
    func testV3FeaturesAndClearSemantics() {
        XCTAssertEqual(IOSMarianModelPack.allCases.count, 8)

        let suiteName = "com.cohere.transcribe.tests.v3.\(UUID().uuidString)"
        guard let defaults = UserDefaults(suiteName: suiteName) else {
            XCTFail("Failed to allocate isolated UserDefaults suite")
            return
        }
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let prefs = IOSPreferences(defaults: defaults)
        XCTAssertFalse(prefs.noHistoryMode)
        XCTAssertFalse(prefs.onboardingDismissed)
        let vad = prefs.currentVadConfig()
        XCTAssertEqual(vad.interimIntervalMs, 950)
        XCTAssertEqual(vad.minInterimMs, 650)
        XCTAssertEqual(vad.preRollMs, 160)

        let hub = IOSEngineHub()
        let priorNoHistory = hub.prefs.noHistoryMode
        let priorHistory = hub.historyItems
        defer {
            hub.prefs.noHistoryMode = priorNoHistory
            hub.historyItems = priorHistory
            hub.historyRepo.saveAll(priorHistory)
        }

        hub.clearAllHistoryIncludingLive()
        XCTAssertTrue(hub.historyItems.isEmpty)

        // Verify noHistoryMode skips saving history while updating latency stats
        hub.prefs.noHistoryMode = true
        let sampleMeasurement = LatencyMeasurement(
            inputMode: .microphone,
            sourceLabel: "UnitTest",
            audioDurationSec: 1.0,
            captureOrDecodeLatencyMs: 0,
            featureLatencyMs: 1,
            encoderLatencyMs: 2,
            firstTokenLatencyMs: 3,
            asrLatencyMs: 4,
            translateLatencyMs: 5,
            totalLatencyMs: 10,
            rtf: 0.1,
            chunkCount: 1,
            tokenCount: 4
        )
        let micItem = IOSHistoryItem(
            sourceLangCode: "en",
            targetLangCode: "zh-TW",
            transcriptText: "hello",
            translatedText: "你好",
            audioDurationSec: 1.0,
            inferenceTimeMs: 4,
            rtf: 0.1,
            backendLabel: "MarianMT",
            inputModeId: InputMode.microphone.rawValue,
            sourceLabel: "mic",
            decodeLatencyMs: 0,
            firstTokenLatencyMs: 3,
            translateLatencyMs: 5,
            totalLatencyMs: 10
        )
        hub.appendHistoryAndRecordStats(micItem, measurement: sampleMeasurement)
        XCTAssertTrue(hub.historyItems.isEmpty)
        XCTAssertNotNil(hub.statsByMode[.microphone]?.latest)

        // Verify clearLiveDisplayOnly keeps saved history intact
        hub.prefs.noHistoryMode = false
        let sysItem = IOSHistoryItem(
            sourceLangCode: "en",
            targetLangCode: "zh-TW",
            transcriptText: "video",
            translatedText: "影片",
            audioDurationSec: 1.0,
            inferenceTimeMs: 4,
            rtf: 0.1,
            backendLabel: "MarianMT",
            inputModeId: InputMode.systemAudio.rawValue,
            sourceLabel: "sys",
            decodeLatencyMs: 0,
            firstTokenLatencyMs: 3,
            translateLatencyMs: 5,
            totalLatencyMs: 10
        )
        hub.appendHistoryAndRecordStats(micItem, measurement: sampleMeasurement)
        hub.appendHistoryAndRecordStats(sysItem, measurement: sampleMeasurement)
        XCTAssertEqual(hub.historyItems.count, 2)

        hub.liveState.latestOriginal = "live text"
        hub.mediaResultOriginal = "media text"
        hub.clearLiveDisplayOnly()
        XCTAssertTrue(hub.liveState.latestOriginal.isEmpty)
        XCTAssertTrue(hub.mediaResultOriginal.isEmpty)
        XCTAssertEqual(hub.historyItems.count, 2)

        // Verify clearHistory(forMode:) deletes only matching category
        hub.clearHistory(forMode: .microphone)
        XCTAssertEqual(hub.historyItems.count, 1)
        XCTAssertEqual(hub.historyItems.first?.inputModeId, InputMode.systemAudio.rawValue)

        // Verify clearAllHistoryIncludingLive clears both history and live/media display
        hub.liveState.latestOriginal = "live again"
        hub.mediaResultTranslated = "media again"
        hub.clearAllHistoryIncludingLive()
        XCTAssertTrue(hub.historyItems.isEmpty)
        XCTAssertTrue(hub.liveState.latestOriginal.isEmpty)
        XCTAssertTrue(hub.mediaResultTranslated.isEmpty)
    }

    @MainActor
    func testV31AutoVadOverlayLinesAndSmartAutoConfig() {
        let suiteName = "com.cohere.transcribe.tests.v31.\(UUID().uuidString)"
        guard let defaults = UserDefaults(suiteName: suiteName) else {
            XCTFail("Failed to allocate isolated UserDefaults suite")
            return
        }
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let prefs = IOSPreferences(defaults: defaults)
        XCTAssertTrue(prefs.autoVadEnabled)
        XCTAssertEqual(prefs.overlayHistoryLines, 1)
        prefs.overlayHistoryLines = 9
        XCTAssertEqual(prefs.overlayHistoryLines, 2)
        prefs.overlayHistoryLines = -3
        XCTAssertEqual(prefs.overlayHistoryLines, 0)
        XCTAssertTrue(prefs.currentVadConfig().autoVadEnabled)

        var fakeProb: Float = 0.25
        let seg = LiveSpeechSegmenter(
            config: VadConfig(autoVadEnabled: true),
            speechProbProvider: { _ in fakeProb }
        )
        let noisyFrame = Array(repeating: Float(0.04), count: 512)
        for _ in 0..<80 { _ = seg.processSamples(noisyFrame) }
        let noisyTel = seg.autoVadTelemetry()
        XCTAssertTrue(noisyTel.enabled)
        XCTAssertGreaterThan(noisyTel.effectiveStartThreshold, 0.45)
        XCTAssertEqual(noisyTel.noiseLevel, .bgmNoisy)

        fakeProb = 0.9
        let speechFrame = Array(repeating: Float(0.12), count: 512)
        for _ in 0..<280 { _ = seg.processSamples(speechFrame) }
        let normalTel = seg.autoVadTelemetry()
        XCTAssertEqual(normalTel.speechPace, .normal)
        XCTAssertEqual(normalTel.effectiveHangoverMs, 320)

        let fastSeg = LiveSpeechSegmenter(
            config: VadConfig(autoVadEnabled: true, autoVadProfile: .fast),
            speechProbProvider: { _ in fakeProb }
        )
        let fastTel = fastSeg.autoVadTelemetry()
        XCTAssertEqual(fastTel.speechPace, .fast)
        XCTAssertEqual(fastTel.effectiveHangoverMs, 230)

        // Verify Silero digital-silence bypass constants and dynamic interim suppression
        XCTAssertEqual(SileroVadEngine.digitalSilenceThreshold, 0.0005, accuracy: 1e-6)
        XCTAssertEqual(SileroVadEngine.digitalSilenceDrainFrames, 8)
        var p: Float = 0.92
        let suppressSeg = LiveSpeechSegmenter(
            config: VadConfig(interimIntervalMs: 300, minInterimMs: 300, enableInterim: true, autoVadEnabled: true),
            speechProbProvider: { _ in p }
        )
        suppressSeg.dynamicInterimCooldownMs = -1
        var suppressedEvents: [SegmenterEvent] = []
        for _ in 0..<60 { suppressedEvents.append(contentsOf: suppressSeg.processSamples(speechFrame)) }
        p = 0.02
        for _ in 0..<20 { suppressedEvents.append(contentsOf: suppressSeg.processSamples(speechFrame)) }
        let hasInterim = suppressedEvents.contains {
            if case .interimSnapshot = $0 { return true }
            return false
        }
        let hasFinal = suppressedEvents.contains {
            if case .finalSegment = $0 { return true }
            return false
        }
        XCTAssertFalse(hasInterim, "dynamicInterimCooldownMs = -1 must suppress interims")
        XCTAssertTrue(hasFinal, "Final segments must still emit when interims are suppressed")

        for preset in PiPSubtitleAspectPreset.allCases {
            let pb = PiPSubtitleRenderer.renderPixelBuffer(
                original: "Current line",
                translated: "目前這一句",
                status: "OK",
                showOriginal: true,
                fontSize: 20,
                aspectPreset: preset,
                previousLines: ["上一句", "上上句"],
                historyLineCount: 2,
                slideOffset: 8
            )
            XCTAssertNotNil(pb, "Expected non-nil multi-line PiP buffer for \(preset.rawValue)")
        }

        let hub = IOSEngineHub()
        let msg = hub.applySmartAutoConfig()
        XCTAssertFalse(msg.isEmpty)
        XCTAssertTrue(hub.prefs.autoVadEnabled)
        XCTAssertEqual(hub.prefs.translatorBackend, .marianMt)
        XCTAssertEqual(hub.prefs.overlayHistoryLines, 1)
        XCTAssertEqual(hub.prefs.pipAspectPreset, .slimWide)
    }

    func testV33AcousticAnalyzerHallucinationAndCjkSpaceCollapse() throws {
        let sr = 16_000
        let n = 512

        func speechFrame(_ idx: Int, rmsScale: Float) -> [Float] {
            let env: Float = 0.55 + 0.45 * sin(2.0 * Float.pi * 5.0 * Float(idx * n) / Float(sr))
            return (0..<n).map { i in
                let t = Double(idx * n + i) / Double(sr)
                let wave = 0.50 * sin(2.0 * Double.pi * 520.0 * t)
                    + 0.35 * sin(2.0 * Double.pi * 1180.0 * t)
                    + 0.15 * sin(2.0 * Double.pi * 2150.0 * t)
                return Float(wave) * rmsScale * env
            }
        }

        // Deterministic pseudo-noise generator for applause rejection test
        var seed: UInt64 = 20261229
        func nextNoise() -> Float {
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            let val = Double((seed >> 33) & 0xFFFF) / 32768.0 - 1.0
            return Float(val)
        }

        // 1. Applause broadband burst rejected by Auto-VAD v3
        var p: Float = 0.05
        let vatSeg = LiveSpeechSegmenter(config: VadConfig(enableInterim: false, autoVadEnabled: true), speechProbProvider: { _ in p })
        for _ in 0..<25 { _ = vatSeg.processSamples((0..<n).map { _ in nextNoise() * 0.015 }) }
        var applauseEvents: [SegmenterEvent] = []
        p = 0.60
        for _ in 0..<45 { applauseEvents.append(contentsOf: vatSeg.processSamples((0..<n).map { _ in nextNoise() * 0.09 })) }
        p = 0.04
        for _ in 0..<25 { applauseEvents.append(contentsOf: vatSeg.processSamples((0..<n).map { _ in nextNoise() * 0.01 })) }
        let applauseFinals = applauseEvents.filter { if case .finalSegment = $0 { return true }; return false }
        XCTAssertTrue(applauseFinals.isEmpty, "Broadband applause must be rejected")

        // 2. Clean speech accepted
        vatSeg.reset()
        p = 0.02
        for _ in 0..<30 { _ = vatSeg.processSamples((0..<n).map { _ in nextNoise() * 0.0008 }) }
        var speechEvents: [SegmenterEvent] = []
        p = 0.90
        for idx in 0..<26 { speechEvents.append(contentsOf: vatSeg.processSamples(speechFrame(idx, rmsScale: 0.08))) }
        p = 0.02
        for _ in 0..<18 { speechEvents.append(contentsOf: vatSeg.processSamples(Array(repeating: 0, count: n))) }
        let speechFinals = speechEvents.filter { if case .finalSegment = $0 { return true }; return false }
        XCTAssertFalse(speechFinals.isEmpty, "Clean speech must emit final segment")

        // 3. Hallucination / ghost filter + confidence guard
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("Subtitles by Amara.org"), "")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("[Music]"), "")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("ああああああ"), "")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("ご視聴ありがとうございました。", avgLogProb: -0.65, snrDb: 4.0), "")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("الله", avgLogProb: -0.70, snrDb: 5.0, expectedSource: .it), "")
        XCTAssertEqual(
            TranscriptSanitizer.filterLiveTranscript("Thank you for watching!", avgLogProb: -0.10, noSpeechProb: 0.02, speechConfidence: 0.95, snrDb: 20.0),
            "Thank you for watching!"
        )
        XCTAssertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount: 4, avgLogProb: -0.2, noSpeechProb: 0.65))
        XCTAssertFalse(CohereTranscribeEngine.shouldRejectChunk(tokenCount: 8, avgLogProb: -0.35, noSpeechProb: 0.05))

        // 4. Inter-CJK space collapse before OpenCC
        XCTAssertEqual(TraditionalChineseConverter.collapseCjkInternalSpaces("这 个 软 件 的 视 频"), "这个软件的视频")
        XCTAssertEqual(TraditionalChineseConverter.collapseCjkInternalSpaces("Hello 世界"), "Hello 世界")
        let conv = try OpenCcBundleLoader.shared.converter(in: Bundle(for: OpenCcBundleLoader.self))
        XCTAssertEqual(conv.convert("这 个 软 件 的 视 频"), "這個軟體的影片")
    }

    func testV33HeldOutFourYouTubeValidation() {
        let sr = 16_000
        let n = 512
        var seed: UInt64 = 20261229
        func nextGauss() -> Double {
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            let u1 = max(1e-7, Double((seed >> 33) & 0xFFFF) / 65536.0)
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            let u2 = Double((seed >> 33) & 0xFFFF) / 65536.0
            return sqrt(-2.0 * log(u1)) * cos(2.0 * Double.pi * u2)
        }

        // 1. Bumper recovery (SKQK9MyCNrA)
        var p: Float = 0.22
        let seg = LiveSpeechSegmenter(config: VadConfig(enableInterim: false, autoVadEnabled: true), speechProbProvider: { _ in p })
        for idx in 0..<140 {
            let f: [Float] = (0..<n).map { i in
                let t: Double = Double(idx * n + i) / Double(sr)
                let h1: Double = 0.55 * sin(2.0 * Double.pi * 120.0 * t)
                let h2: Double = 0.30 * sin(2.0 * Double.pi * 240.0 * t)
                let h3: Double = 0.15 * sin(2.0 * Double.pi * 1046.0 * t)
                return Float(0.09 * (h1 + h2 + h3))
            }
            _ = seg.processSamples(f)
        }
        XCTAssertGreaterThanOrEqual(seg.autoVadTelemetry().ambientProbEma, 0.18)
        p = 0.02
        for _ in 0..<25 {
            _ = seg.processSamples((0..<n).map { _ in Float(nextGauss() * 0.001) })
        }
        XCTAssertLessThan(seg.autoVadTelemetry().ambientProbEma, 0.10)

        // 2. Sudden loud +34dB rock/bass trailer rejection (gycgGXSG5Dg)
        let trailerSeg = LiveSpeechSegmenter(config: VadConfig(enableInterim: false, autoVadEnabled: true), speechProbProvider: { _ in p })
        p = 0.02
        for _ in 0..<35 { _ = trailerSeg.processSamples((0..<n).map { _ in Float(nextGauss() * 0.002) }) }
        p = 0.62
        var trailerEvents: [SegmenterEvent] = []
        for idx in 0..<45 {
            let f: [Float] = (0..<n).map { i in
                let t: Double = Double(idx * n + i) / Double(sr)
                let h1: Double = 0.55 * sin(2.0 * Double.pi * 95.0 * t)
                let h2: Double = 0.20 * sin(2.0 * Double.pi * 190.0 * t)
                let h3: Double = 0.15 * sin(2.0 * Double.pi * 4800.0 * t)
                let ns: Double = 0.10 * nextGauss()
                return Float(0.22 * (h1 + h2 + h3 + ns))
            }
            trailerEvents.append(contentsOf: trailerSeg.processSamples(f))
        }
        p = 0.02
        for _ in 0..<20 { trailerEvents.append(contentsOf: trailerSeg.processSamples((0..<n).map { _ in Float(nextGauss() * 0.002) })) }
        let trailerFinals = trailerEvents.filter { if case .finalSegment = $0 { return true }; return false }
        XCTAssertTrue(trailerFinals.isEmpty, "Sudden rock/bass trailer must be rejected")

        // 3. Soft gravelly speech rescue (gycgGXSG5Dg)
        let analyzer = AcousticSpeechAnalyzer(sampleRate: sr, frameSamples: n)
        for _ in 0..<30 {
            let q = (0..<n).map { _ in Float(nextGauss() * 0.002) }
            let m = analyzer.analyzeFrame(q, length: n, rms: EnergyVadDetector.computeRms(q, length: n))
            analyzer.updateAmbientStats(metrics: m, rawSileroProb: 0.02, isSpeechActive: false)
        }
        var rescued = 0
        for idx in 0..<20 {
            let env: Double = 0.55 + 0.45 * sin(2.0 * Double.pi * 3.0 * Double(idx * n) / Double(sr))
            let f: [Float] = (0..<n).map { i in
                let t: Double = Double(idx * n + i) / Double(sr)
                let h1: Double = 0.35 * sin(2.0 * Double.pi * 115.0 * t)
                let h2: Double = 0.30 * sin(2.0 * Double.pi * 480.0 * t)
                let h3: Double = 0.20 * sin(2.0 * Double.pi * 1150.0 * t)
                let br: Double = 0.15 * nextGauss() * 0.7
                let bg: Double = nextGauss() * 0.0012
                return Float(0.022 * env * (h1 + h2 + h3 + br) + bg)
            }
            let m = analyzer.analyzeFrame(f, length: n, rms: EnergyVadDetector.computeRms(f, length: n))
            if analyzer.fuseSpeechProbability(sileroProb: 0.36, metrics: m, autoVadEnabled: true) > 0.36 {
                rescued += 1
            }
        }
        XCTAssertGreaterThanOrEqual(rescued, 5)

        // 4. Kitano short raspy reply survival & noisy blip rejection (pPG5K1JXPrI)
        XCTAssertFalse(CohereTranscribeEngine.shouldRejectChunk(tokenCount: 2, avgLogProb: -1.12, noSpeechProb: 0.02))
        XCTAssertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount: 2, avgLogProb: -1.08, noSpeechProb: 0.22))

        // 5. Seiyuu radio aizuchi preservation & uncertain laughter filter (egdp_sPdYww)
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("そうそうそうそう", avgLogProb: -0.15, snrDb: 16.0), "そうそうそうそう")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("あはは", avgLogProb: -0.60, snrDb: 5.0), "")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("[笑]"), "")
        XCTAssertEqual(TranscriptSanitizer.filterLiveTranscript("ふふふふふ"), "")
    }

    func testV34DualModelStabilizerClauseCacheDirectRouteAndWavReader() throws {
        // 1. LocalAgreement-2 word-boundary stability
        let stab = LocalAgreementStabilizer()
        let first = stab.observe("Hello everyone welcome to the")
        XCTAssertEqual(first.stablePrefix, "")
        let second = stab.observe("Hello everyone welcome to our stream")
        XCTAssertEqual(second.stablePrefix, "Hello everyone welcome to")
        stab.reset()
        XCTAssertEqual(stab.observe("你好世界").stablePrefix, "")

        // 2. DualModelReconciler favors Cohere refinement and suppresses dual silence
        let refined = DualModelReconciler.reconcile(
            draftText: "50 pieces of code",
            draftIsSpeech: true,
            cohereText: "fifty pieces of gold",
            cohereAvgLogProb: -0.3,
            cohereNoSpeechProb: 0.05
        )
        XCTAssertTrue(refined.shouldUpdateDisplay)
        XCTAssertTrue(refined.shouldRetranslate)
        XCTAssertEqual(refined.finalText, "fifty pieces of gold")

        let ghost = DualModelReconciler.reconcile(
            draftText: "hmm",
            draftIsSpeech: false,
            cohereText: "",
            cohereAvgLogProb: -3.0,
            cohereNoSpeechProb: 0.85
        )
        XCTAssertEqual(ghost.finalText, "")
        XCTAssertTrue(ghost.shouldUpdateDisplay)

        // 3. IncrementalClauseTranslator splits only strong sentence delimiters and preserves single comma-separated sentences
        let commaOnly = IncrementalClauseTranslator.splitIntoClauses("Hello everyone today, welcome to the live stream,")
        XCTAssertEqual(commaOnly.count, 1)
        let clauses = IncrementalClauseTranslator.splitIntoClauses("Hello everyone today! Welcome to the live stream?")
        XCTAssertEqual(clauses.count, 2)
        let ct = IncrementalClauseTranslator()
        let k1 = ct.makeClauseKey(src: "en", tgt: "zh-TW", backend: "marian_mt", text: clauses[0])
        ct.putClause(k1, value: "各位今天好！")
        XCTAssertEqual(ct.getClause(k1), "各位今天好！")
        XCTAssertEqual(ct.joinClauses(["各位今天好！", "歡迎來到直播？"], tgtCode: "zh-TW"), "各位今天好！歡迎來到直播？")

        // 4. Direct zh -> ja MarianMT route
        let packs: Set<IOSMarianModelPack> = [.zhJa, .zhEn, .enMul]
        let plan = IOSMarianOnnxTranslator.planRoute(
            sourceBase: "zh",
            targetBase: "ja",
            targetLanguage: .ja,
            installedPacks: packs
        )
        XCTAssertEqual(plan, .direct(pack: .zhJa, prefixTag: nil))

        // 5. Persistent asrExecutionMode default & round-trip
        let suiteName = "com.cohere.transcribe.tests.v34.\(UUID().uuidString)"
        if let defaults = UserDefaults(suiteName: suiteName) {
            let prefs = IOSPreferences(defaults: defaults)
            XCTAssertEqual(prefs.asrExecutionMode, .dualModel)
            prefs.asrExecutionMode = .fastStreaming
            let reloaded = IOSPreferences(defaults: defaults)
            XCTAssertEqual(reloaded.asrExecutionMode, .fastStreaming)
            defaults.removePersistentDomain(forName: suiteName)
        }

        // 6. Bundled benchmark WAV reader
        let enWav = try WavBenchmarkReader.loadBundled(preset: "en")
        XCTAssertGreaterThan(enWav.samples.count, 16_000)
        XCTAssertTrue(enWav.label.contains("英文"))
    }

    func testV35MonotonicStabilizerLanguageAwareDualGlossaryAndCompactPiP() throws {
        // 1. Monotonic LocalAgreement-2 never backtracks on transient truncation
        let stab = LocalAgreementStabilizer()
        _ = stab.observe("Hello everyone welcome to the")
        let s2 = stab.observe("Hello everyone welcome to our stream")
        XCTAssertEqual(s2.stablePrefix, "Hello everyone welcome to")
        let s3 = stab.observe("Hello everyone")
        XCTAssertEqual(s3.stablePrefix, "Hello everyone welcome to")
        XCTAssertEqual(s3.displayText, "Hello everyone welcome to")

        // 2. Language-aware SenseVoice preference & ZH protection against Cohere loop
        let zhSv = SenseVoiceResult(
            text: "今天天氣非常好適合測試即時字幕",
            detectedLanguageCode: "zh",
            emotionTag: "",
            eventTag: "<|Speech|>",
            isSpeechEvent: true,
            audioDurationSec: 2.0,
            featureTimeMs: 5,
            inferenceTimeMs: 120,
            rtf: 0.06,
            avgLogProb: -0.22,
            avgMargin: 2.3
        )
        XCTAssertTrue(DualModelReconciler.shouldPreferSenseVoiceFinal(svResult: zhSv, configuredSource: .auto, effectiveSource: .auto))
        let jaSv = SenseVoiceResult(
            text: "今日はとても良い天気です",
            detectedLanguageCode: "ja",
            emotionTag: "",
            eventTag: "<|Speech|>",
            isSpeechEvent: true,
            audioDurationSec: 2.0,
            featureTimeMs: 5,
            inferenceTimeMs: 120,
            rtf: 0.06,
            avgLogProb: -0.22,
            avgMargin: 2.3
        )
        XCTAssertFalse(DualModelReconciler.shouldPreferSenseVoiceFinal(svResult: jaSv, configuredSource: .auto, effectiveSource: .auto))

        let protectedZh = DualModelReconciler.reconcile(
            draftText: zhSv.text,
            draftIsSpeech: true,
            cohereText: "the te the te text",
            cohereAvgLogProb: -0.90,
            cohereNoSpeechProb: 0.15,
            draftAvgLogProb: -0.22,
            draftDetectedLang: "zh",
            configuredSource: .auto
        )
        XCTAssertEqual(protectedZh.finalText, zhSv.text)
        XCTAssertFalse(protectedZh.shouldUpdateDisplay)
        XCTAssertEqual(protectedZh.sourceBadge, "SenseVoice 中文優先")

        // 3. Glossary parsing, hash, ASR alignment, official Hy-MT3 prompt, post-translation & OpenCC preservation
        let rawGlossary = """
        # test rules
        クライエント => クライアント -> 客戶端
        wifi|wi-fi => Wi-Fi
        软件 => 軟體 -> 软件特例
        """
        let entries = GlossaryBiasing.parse(rawGlossary)
        XCTAssertEqual(entries.count, 3)
        let gHash = GlossaryBiasing.glossaryHash(entries)
        XCTAssertFalse(gHash.isEmpty)
        XCTAssertNotEqual(gHash, GlossaryBiasing.glossaryHash([]))

        let aligned = GlossaryBiasing.applyAsrAlignment(text: "wifi で クライエント に接続", entries: entries)
        XCTAssertEqual(aligned, "Wi-Fi で クライアント に接続")

        let matched = GlossaryBiasing.matchTranslationTerms(sourceText: aligned, entries: entries)
        let zhPrompt = GlossaryBiasing.buildHyMt3TerminologyPrompt(
            text: aligned,
            targetLangCode: "zh-TW",
            englishTargetName: "Traditional Chinese",
            matchedTerms: matched
        )
        XCTAssertTrue(zhPrompt.hasPrefix("参考下面的翻译：\nクライアント 翻译成 客戶端\n将以下文本翻译为繁体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n"))

        let enPrompt = GlossaryBiasing.buildHyMt3TerminologyPrompt(
            text: aligned,
            targetLangCode: "en",
            englishTargetName: "English",
            matchedTerms: [("クライアント", "client")]
        )
        XCTAssertTrue(enPrompt.hasPrefix("Reference the following translations:\nクライアント translates to client\n\nTranslate the following text into English. Note that you must ONLY output the translated result without any additional explanation:\n\n"))

        let qwenPrompt = IOSQwenPromptHelper.buildNonThinkingTranslationPrompt(
            text: aligned,
            sourceHint: .ja,
            targetLanguage: .zhTW,
            matchedTerms: matched
        )
        XCTAssertTrue(qwenPrompt.contains("クライアント -> 客戶端"))

        let enforced = GlossaryBiasing.applyPostTranslationGlossary(
            sourceText: aligned,
            translatedText: "已連線到 クライアント",
            entries: entries
        )
        XCTAssertEqual(enforced, "已連線到 客戶端")

        let preserved = GlossaryBiasing.preserveTargetTermsAfterOpenCc(
            sourceText: "軟體測試",
            convertedText: "軟體特例",
            entries: [GlossaryEntry(canonical: "軟體", targetTerm: "软件特例")],
            toTraditionalFn: { $0.replacingOccurrences(of: "软件", with: "軟體") }
        )
        XCTAssertEqual(preserved, "软件特例")

        let ct = IncrementalClauseTranslator()
        let kA = ct.makeClauseKey(src: "ja", tgt: "zh-TW", backend: "marian", text: "クライアント", glossaryHash: gHash)
        let kB = ct.makeClauseKey(src: "ja", tgt: "zh-TW", backend: "marian", text: "クライアント", glossaryHash: "")
        XCTAssertNotEqual(kA, kB)

        // 4. Compact PiP rendering when showOriginal/autoTranslate/history are OFF
        for preset in PiPSubtitleAspectPreset.allCases {
            let pb = PiPSubtitleRenderer.renderPixelBuffer(
                original: "Single compact line",
                translated: "Translated should be hidden",
                status: "OK",
                showOriginal: false,
                fontSize: 20,
                aspectPreset: preset,
                previousLines: ["old1", "old2"],
                historyLineCount: 0,
                autoTranslate: false
            )
            XCTAssertNotNil(pb, "Expected non-nil compact PiP buffer for \(preset.rawValue)")
        }
    }

    func testV36SubtitleExporterAndAutoVadV36() {
        // 1. All 7 formats x 3 track modes
        let segs: [TimedTranscriptSegment] = [
            TimedTranscriptSegment(index: 1, startMs: 0, endMs: 2_300, originalText: "Hello world", translatedText: "你好世界"),
            TimedTranscriptSegment(index: 2, startMs: 2_600, endMs: 5_100, originalText: "Testing {ass}\nline", translatedText: "測試字幕")
        ]
        for format in SubtitleExportFormat.allCases {
            for track in SubtitleTrackMode.allCases {
                let out = SubtitleExporter.export(segments: segs, format: format, trackMode: track, title: "Demo")
                XCTAssertFalse(out.isEmpty, "Empty output for \(format.rawValue)/\(track.rawValue)")
                if track == .translatedOnly {
                    XCTAssertTrue(out.contains("你好世界"), "Missing translation for \(format.rawValue)")
                    XCTAssertFalse(out.contains("Hello world"), "Unexpected original text in translatedOnly for \(format.rawValue)")
                } else if track == .originalOnly {
                    XCTAssertTrue(out.contains("Hello world"), "Missing original for \(format.rawValue)")
                    XCTAssertFalse(out.contains("你好世界"), "Unexpected translation in originalOnly for \(format.rawValue)")
                } else {
                    XCTAssertTrue(out.contains("Hello world"), "Missing original in bilingual for \(format.rawValue)")
                    XCTAssertTrue(out.contains("你好世界"), "Missing translation in bilingual for \(format.rawValue)")
                }
            }
        }
        let vtt = SubtitleExporter.export(segments: segs, format: .vtt, trackMode: .bilingual)
        XCTAssertTrue(vtt.hasPrefix("WEBVTT"))
        let ass = SubtitleExporter.export(segments: segs, format: .ass, trackMode: .bilingual, title: "Demo")
        XCTAssertTrue(ass.contains("[Script Info]"))
        XCTAssertTrue(ass.contains("Dialogue:"))
        XCTAssertTrue(ass.contains("(ass)\\Nline"))
        let lrc = SubtitleExporter.export(segments: segs, format: .lrc, trackMode: .bilingual)
        XCTAssertTrue(lrc.contains("[00:00.00]"))
        let jsonOut = SubtitleExporter.export(segments: segs, format: .json, trackMode: .bilingual)
        XCTAssertTrue(jsonOut.contains("\"segments\""))
        let txtTs = SubtitleExporter.export(segments: segs, format: .txtTimestamps, trackMode: .bilingual)
        XCTAssertTrue(txtTs.contains("[00:00.0 - 00:02.3]"))

        // 2. VAD-guided slicing produces non-overlapping monotonic slices
        var multiBurst = [Float](repeating: 0, count: 16_000 * 6)
        for i in (16_000 / 2)..<(16_000 * 2) {
            multiBurst[i] = 0.25 * sin(2.0 * Float.pi * 220.0 * Float(i) / 16_000.0)
        }
        for i in (16_000 * 3)..<(16_000 * 5) {
            multiBurst[i] = 0.25 * sin(2.0 * Float.pi * 260.0 * Float(i) / 16_000.0)
        }
        var frameIdx = 0
        let slices = SubtitleExporter.sliceAudioByVad(
            samples: multiBurst,
            sampleRate: 16_000,
            speechProbProvider: { _ in
                let t = Float(frameIdx) * 0.032
                frameIdx += 1
                if (t >= 0.5 && t < 2.0) || (t >= 3.0 && t < 5.0) {
                    return 0.90
                }
                return 0.05
            },
            maxSegmentMs: 4_000,
            minSegmentMs: 500,
            pauseHangoverMs: 320
        )
        XCTAssertGreaterThanOrEqual(slices.count, 2)
        for idx in 0..<slices.count {
            XCTAssertLessThan(slices[idx].startMs, slices[idx].endMs)
            if idx > 0 {
                XCTAssertGreaterThanOrEqual(slices[idx].startMs, slices[idx - 1].endMs)
            }
        }

        // 3. Theme mode cycle & fallback
        XCTAssertEqual(IOSThemeMode.fromId("light"), .light)
        XCTAssertEqual(IOSThemeMode.fromId("unknown_mode"), .dark)
        XCTAssertEqual(IOSThemeMode.dark.next(), .light)
        XCTAssertEqual(IOSThemeMode.light.next(), .system)
        XCTAssertEqual(IOSThemeMode.system.next(), .dark)

        // 4. Auto-VAD v3.6: fast-lane interim cooldown + silence stability + broadcast normalized RMS valley split
        let silenceChunk = [Float](repeating: 0, count: 512)
        let silentSeg = LiveSpeechSegmenter(
            config: VadConfig(enableInterim: true, enableStrictVadFilter: false, autoVadEnabled: true)
        ) { _ in 0.02 }
        silentSeg.dynamicInterimCooldownMs = 400
        var silentEvents: [SegmenterEvent] = []
        for _ in 0..<40 {
            silentEvents.append(contentsOf: silentSeg.processSamples(silenceChunk))
        }
        XCTAssertTrue(silentEvents.isEmpty, "Pure silence should not emit events")

        var step = 0
        let loudSeg = LiveSpeechSegmenter(
            config: VadConfig(
                startThreshold: 0.44,
                endThreshold: 0.28,
                minSpeechStartFrames: 2,
                hangoverSilenceMs: 280,
                minSpeechMs: 260,
                softSplitMs: 2_000,
                hardSplitMs: 3_600,
                preRollMs: 160,
                interimIntervalMs: 800,
                minInterimMs: 400,
                enableInterim: true,
                enableStrictVadFilter: false,
                autoVadEnabled: true
            )
        ) { _ in
            step += 1
            if step >= 70 && step <= 73 {
                return 0.22
            }
            return 0.85
        }
        loudSeg.dynamicInterimCooldownMs = 400
        var loudEvents: [SegmenterEvent] = []
        for f in 1...150 {
            let amp: Float = (f >= 70 && f <= 73) ? 0.08 : 0.22
            let env = 0.6 + 0.4 * sin(2.0 * Double.pi * 4.5 * Double(f) * 0.032)
            let frame: [Float] = (0..<512).map { i in
                let t = Double(f * 512 + i) / 16_000.0
                let wave = 0.35 * sin(2.0 * Double.pi * 180.0 * t)
                    + 0.30 * sin(2.0 * Double.pi * 420.0 * t)
                    + 0.22 * sin(2.0 * Double.pi * 760.0 * t)
                    + 0.18 * sin(2.0 * Double.pi * 1250.0 * t)
                    + 0.14 * sin(2.0 * Double.pi * 1850.0 * t)
                    + 0.10 * sin(2.0 * Double.pi * 2400.0 * t)
                return Float(Double(amp) * env * wave)
            }
            loudEvents.append(contentsOf: loudSeg.processSamples(frame))
        }
        let hasInterim = loudEvents.contains { ev in
            if case .interimSnapshot = ev { return true }
            return false
        }
        let hasFinal = loudEvents.contains { ev in
            if case .finalSegment = ev { return true }
            return false
        }
        XCTAssertTrue(hasInterim, "Expected fast-lane interim snapshot with 400ms cooldown")
        XCTAssertTrue(hasFinal, "Expected Auto-VAD v3.6 final split on broadcast-loudness micro-dip/hard-split")
    }

    func testV37AutoVadV4DualDefaultAndTxtBomExport() throws {
        // 1. Plosive 64ms dip immunity (no premature soft_split after softSplitMs)
        var dipStep = 0
        let dipSeg = LiveSpeechSegmenter(
            config: VadConfig(autoVadEnabled: true, autoVadProfile: .normal),
            speechProbProvider: { _ in
                dipStep += 1
                return (dipStep >= 82 && dipStep <= 83) ? 0.12 : 0.90
            }
        )
        let toneFrame: [Float] = (0..<512).map { i in
            Float(0.08 * sin(2.0 * Double.pi * 420.0 * Double(i) / 16_000.0))
        }
        var dipEvents: [SegmenterEvent] = []
        for _ in 0..<95 {
            dipEvents.append(contentsOf: dipSeg.processSamples(toneFrame))
        }
        let hadSoftSplit = dipEvents.contains { ev in
            if case .finalSegment(_, let reason) = ev { return reason == "soft_split" }
            return false
        }
        XCTAssertFalse(hadSoftSplit, "64ms plosive dip must not cause premature soft_split")

        // 2. Profile timings & no FAST death spiral on continuous speech
        let flatFrame = Array(repeating: Float(0.08), count: 512)
        let autoSeg = LiveSpeechSegmenter(config: VadConfig(autoVadEnabled: true, autoVadProfile: .auto), speechProbProvider: { _ in 0.92 })
        for _ in 0..<320 { _ = autoSeg.processSamples(flatFrame) }
        XCTAssertEqual(autoSeg.autoVadTelemetry().speechPace, .normal)
        XCTAssertEqual(autoSeg.autoVadTelemetry().effectiveHardSplitMs, 4_600)

        let delibSeg = LiveSpeechSegmenter(config: VadConfig(autoVadEnabled: true, autoVadProfile: .deliberate), speechProbProvider: { _ in 0.9 })
        XCTAssertEqual(delibSeg.autoVadTelemetry().effectiveHangoverMs, 460)
        XCTAssertEqual(delibSeg.autoVadTelemetry().effectiveSoftSplitMs, 3_200)
        XCTAssertEqual(delibSeg.autoVadTelemetry().effectiveHardSplitMs, 5_800)

        let fastSeg = LiveSpeechSegmenter(config: VadConfig(autoVadEnabled: true, autoVadProfile: .fast), speechProbProvider: { _ in 0.9 })
        XCTAssertEqual(fastSeg.autoVadTelemetry().effectiveHangoverMs, 230)
        XCTAssertEqual(fastSeg.autoVadTelemetry().effectiveSoftSplitMs, 2_000)
        XCTAssertEqual(fastSeg.autoVadTelemetry().effectiveHardSplitMs, 3_600)

        // 3. Semantic endpoint evaluator & early commit / dangling deferral
        XCTAssertEqual(SemanticEndpointEvaluator.classify("we are going to the"), .danglingContinuation)
        XCTAssertEqual(SemanticEndpointEvaluator.classify("這是一個非常重要的"), .danglingContinuation)
        XCTAssertEqual(SemanticEndpointEvaluator.classify("今日は東京の"), .danglingContinuation)
        XCTAssertEqual(SemanticEndpointEvaluator.classify("오늘 회의에서"), .danglingContinuation)
        XCTAssertEqual(SemanticEndpointEvaluator.classify("Thank you for watching."), .completeClause)
        XCTAssertEqual(SemanticEndpointEvaluator.classify("今天非常感謝大家。"), .completeClause)
        XCTAssertEqual(SemanticEndpointEvaluator.classify("I met Dr."), .neutral)

        var pComplete: Float = 0.92
        let completeSeg = LiveSpeechSegmenter(config: VadConfig(autoVadEnabled: true, autoVadProfile: .normal), speechProbProvider: { _ in pComplete })
        for _ in 0..<24 { _ = completeSeg.processSamples(flatFrame) }
        completeSeg.updateSemanticHint("Thank you for watching.")
        pComplete = 0.05
        var earlyEvents: [SegmenterEvent] = []
        for _ in 0..<8 { earlyEvents.append(contentsOf: completeSeg.processSamples(flatFrame)) }
        XCTAssertTrue(earlyEvents.contains { if case .finalSegment(_, let r) = $0 { return r == "pause" }; return false })

        var pDangling: Float = 0.92
        let danglingSeg = LiveSpeechSegmenter(config: VadConfig(autoVadEnabled: true, autoVadProfile: .normal), speechProbProvider: { _ in pDangling })
        for _ in 0..<24 { _ = danglingSeg.processSamples(flatFrame) }
        danglingSeg.updateSemanticHint("we decided to go to")
        pDangling = 0.05
        var deferredEvents: [SegmenterEvent] = []
        for _ in 0..<12 { deferredEvents.append(contentsOf: danglingSeg.processSamples(flatFrame)) }
        XCTAssertFalse(deferredEvents.contains { if case .finalSegment = $0 { return true }; return false })

        // 4. Hard-split ~288ms overlap carryover & BoundaryOverlapStitcher
        let overlapSeg = LiveSpeechSegmenter(config: VadConfig(autoVadEnabled: true, autoVadProfile: .normal), speechProbProvider: { _ in 0.92 })
        var sawHardSplit = false
        for _ in 0..<170 {
            let evs = overlapSeg.processSamples(flatFrame)
            if evs.contains(where: { if case .finalSegment(_, let r) = $0 { return r == "hard_split" }; return false }) {
                sawHardSplit = true
                XCTAssertTrue(overlapSeg.lastSegmentHadOverlapCarryover)
            }
        }
        XCTAssertTrue(sawHardSplit)
        XCTAssertEqual(
            BoundaryOverlapStitcher.deduplicateLeadingOverlap(previousText: "Hello everyone we are", nextText: "we are going to the market"),
            "going to the market"
        )
        XCTAssertEqual(
            BoundaryOverlapStitcher.deduplicateLeadingOverlap(previousText: "我們今天要來", nextText: "今天要來持續優化字幕速度"),
            "持續優化字幕速度"
        )

        // 5. DualModel default + low-churn refine gate
        XCTAssertEqual(IOSAsrExecutionMode.allCases.first, .dualModel)
        XCTAssertEqual(IOSAsrExecutionMode.fromId("unknown"), .dualModel)
        let punctOnly = DualModelReconciler.reconcile(
            draftText: "Hello world",
            draftIsSpeech: true,
            cohereText: "Hello, world.",
            cohereAvgLogProb: -0.2,
            cohereNoSpeechProb: 0.05
        )
        XCTAssertFalse(punctOnly.shouldUpdateDisplay)
        XCTAssertFalse(punctOnly.shouldRetranslate)

        // 6. SubtitleExporter ensureExtension + UTF-8 BOM for .txt / .txtTimestamps
        XCTAssertEqual(SubtitleExporter.ensureExtension(fileName: "transcript", format: .txt), "transcript.txt")
        let txtBytes = [UInt8](SubtitleExporter.encodeForFile(content: "你好世界\n", format: .txt))
        XCTAssertEqual(Array(txtBytes.prefix(3)), [0xEF, 0xBB, 0xBF])
        let txtTsBytes = [UInt8](SubtitleExporter.encodeForFile(content: "[00:00.0] 你好\n", format: .txtTimestamps))
        XCTAssertEqual(Array(txtTsBytes.prefix(3)), [0xEF, 0xBB, 0xBF])
        let srtBytes = [UInt8](SubtitleExporter.encodeForFile(content: "1\n00:00:00,000 --> 00:00:01,000\nHi\n", format: .srt))
        XCTAssertNotEqual(Array(srtBytes.prefix(3)), [0xEF, 0xBB, 0xBF])
    }

    func testV38ChantLatinAndItalianRouting() {
        XCTAssertEqual(CohereLanguage.la.code, "la")
        XCTAssertEqual(TargetLanguage.la.code, "la")
        XCTAssertEqual(TargetLanguage.la.toCohereLanguage(), .la)

        // AutoVadProfile.chant telemetry
        let chantSeg = LiveSpeechSegmenter(
            config: VadConfig(autoVadEnabled: false, autoVadProfile: .chant),
            speechProbProvider: { _ in 0.05 }
        )
        let tel = chantSeg.autoVadTelemetry()
        XCTAssertTrue(tel.enabled)
        XCTAssertEqual(tel.activeProfile, .chant)
        XCTAssertEqual(tel.effectiveStartThreshold, 0.42, accuracy: 0.001)
        XCTAssertEqual(tel.effectiveEndThreshold, 0.25, accuracy: 0.001)
        XCTAssertEqual(tel.effectiveHangoverMs, 850)
        XCTAssertEqual(tel.effectiveSoftSplitMs, 4_500)
        XCTAssertEqual(tel.effectiveHardSplitMs, 8_000)

        // LiturgicalChantAligner positives and negatives
        let kyrie = LiturgicalChantAligner.align("Kyrie eleison, Christe eleison", chantMode: true)
        XCTAssertNotNil(kyrie)
        XCTAssertEqual(kyrie?.canonicalLatin, "Kyrie eleison, Christe eleison")
        XCTAssertEqual(LiturgicalChantAligner.translateForTarget(kyrie!, targetCode: "zh-TW"), "上主，求祢垂憐，基督，求祢垂憐")
        XCTAssertNotNil(LiturgicalChantAligner.align("Diesi e di esila, solvete come in favilla, testi da vit", chantMode: true))
        XCTAssertNil(LiturgicalChantAligner.align("Buongiorno a tutti, benvenuti alla conferenza di Roma in Vaticano.", chantMode: true))
        XCTAssertNil(LiturgicalChantAligner.align("Hello everyone, welcome back to our weekly standup meeting.", chantMode: true))

        // ChantAudioPreprocessor HPF + WSOLA 1.35x
        let n = 16_000
        let tone = (0..<n).map { i in Float(0.25 * sin(2.0 * Double.pi * 500.0 * Double(i) / Double(n))) }
        let compressed = ChantAudioPreprocessor.timeCompressWsola(tone, rate: 1.35, sampleRate: 16_000)
        XCTAssertGreaterThan(compressed.count, Int(Float(n) / 1.35 * 0.85))
        XCTAssertLessThan(compressed.count, Int(Float(n) / 1.35 * 1.15))

        // ScriptLanguageResolver & IOSOfflineLanguageDetector
        XCTAssertTrue(ScriptLanguageResolver.looksLikeLatin("Kyrie eleison, miserere nobis, in saecula saeculorum"))
        XCTAssertFalse(ScriptLanguageResolver.looksLikeLatin("La chiesa in Città del Vaticano è molto bella"))
        XCTAssertEqual(IOSOfflineLanguageDetector.detectBaseCode("Gloria in excelsis Deo", configuredSource: .auto).code, "la")
        XCTAssertEqual(IOSOfflineLanguageDetector.detectBaseCode("Buongiorno, siamo arrivati in Italia per il concerto delle voci", configuredSource: .auto).code, "it")

        // IOSMarianOnnxTranslator IT_EN & LA routing
        let installed: Set<IOSMarianModelPack> = [.itEn, .mulEn, .enZh]
        XCTAssertEqual(
            IOSMarianOnnxTranslator.planRoute(sourceBase: "it", targetBase: "zh", targetLanguage: .zhTW, installedPacks: installed),
            .pivotViaEnglish(firstPack: .itEn, secondPack: .enZh, secondPrefixTag: nil)
        )
        XCTAssertEqual(
            IOSMarianOnnxTranslator.planRoute(sourceBase: "la", targetBase: "zh", targetLanguage: .zhTW, installedPacks: installed),
            .pivotViaEnglish(firstPack: .mulEn, secondPack: .enZh, secondPrefixTag: nil)
        )
        if case .missingPacks(_, let reason) = IOSMarianOnnxTranslator.planRoute(sourceBase: "en", targetBase: "la", targetLanguage: .la, installedPacks: installed) {
            XCTAssertNotNil(reason)
        } else {
            XCTFail("Expected unsupported target reason for ->la")
        }

        // Liturgical glossary preset
        let entries = GlossaryBiasing.parse(GlossaryBiasing.presetLiturgicalChant)
        XCTAssertFalse(entries.isEmpty)
    }
}
