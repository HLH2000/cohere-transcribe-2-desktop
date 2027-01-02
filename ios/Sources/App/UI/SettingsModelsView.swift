import SwiftUI
import UniformTypeIdentifiers

private enum IOSSettingsStep: Int, CaseIterable, Identifiable {
    case step1Cohere = 0
    case step2Translation = 1
    case step3SubtitleVad = 2
    case step4Advanced = 3

    var id: Int { rawValue }
}

struct SettingsModelsView: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    @ObservedObject var downloadManager: IOSModelDownloadManager

    @State private var activeStep: IOSSettingsStep = .step1Cohere
    @State private var autoConfigBanner: String?
    @State private var showCustomModelPicker = false
    @State private var showAsrGuide = false
    @State private var showTxGuide = false
    @State private var showBenchmark = false
    @State private var showAsrBenchmark = false
    @State private var showManualVad = false
    @State private var showFilters = false
    @State private var showGlossary = false

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }
    private var strings: IOSAppStrings { prefs.strings }
    private let accent = Color(red: 56/255, green: 189/255, blue: 248/255)

    private var step1Done: Bool {
        hub.loadedEngine != nil
            || hub.senseVoiceEngine != nil
            || IOSSenseVoicePack.isDownloaded()
            || IOSModelVariant.allCases.contains { $0.isDownloaded(customPath: prefs.customModelPath) }
    }

    private var step2Done: Bool {
        if !prefs.autoTranslate { return true }
        switch prefs.translatorBackend {
        case .marianMt: return !hub.marianTranslator.installedPacks.isEmpty
        case .localQwen: return !hub.qwenTranslator.downloadedVariants.isEmpty
        default: return true
        }
    }

    var body: some View {
        Form {
            // 1-Click Smart Auto-Configure
            Section {
                HStack(spacing: 10) {
                    Image(systemName: "sparkles")
                        .foregroundColor(accent)
                        .font(.title3)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(iosPickText(lang, zhTW: "一鍵智慧最佳配置", en: "Smart Auto-Configure", ja: "ワンクリック最適設定", ko: "원클릭 자동 최적화", zhCN: "一键智能最佳配置"))
                            .font(.subheadline.weight(.bold))
                        Text(iosPickText(
                            lang,
                            zhTW: "依記憶體挑選模型 • MarianMT • 自動 VAD • 雙行字幕",
                            en: "Auto RAM model • MarianMT • Auto-VAD • 2-line captions",
                            ja: "RAM 自動判定 • MarianMT • 自動 VAD • 2行字幕",
                            ko: "RAM 자동 선택 • MarianMT • 자동 VAD • 2줄 자막",
                            zhCN: "按内存选择模型 • MarianMT • 自动 VAD • 双行字幕"
                        ))
                        .font(.caption2)
                        .foregroundColor(.secondary)
                    }
                    Spacer()
                    Button(iosPickText(lang, zhTW: "套用", en: "Apply", ja: "適用", ko: "적용", zhCN: "应用")) {
                        autoConfigBanner = hub.applySmartAutoConfig()
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
                }
                if let banner = autoConfigBanner {
                    Text(banner)
                        .font(.caption2)
                        .foregroundColor(.green)
                }

                // Guided 1-2-3-4 Step Selector
                Picker(iosPickText(lang, zhTW: "設定步驟", en: "Setup Step", ja: "設定ステップ", ko: "설정 단계", zhCN: "设置步骤"), selection: $activeStep) {
                    Text("\(step1Done ? "✓ " : "1 ")Cohere").tag(IOSSettingsStep.step1Cohere)
                    Text("\(step2Done ? "✓ " : "2 ")\(iosPickText(lang, zhTW: "翻譯", en: "Trans", ja: "翻訳", ko: "번역", zhCN: "翻译"))").tag(IOSSettingsStep.step2Translation)
                    Text("\(prefs.autoVadEnabled ? "✓ " : "3 ")\(iosPickText(lang, zhTW: "字幕/VAD", en: "Sub/VAD", ja: "字幕/VAD", ko: "자막/VAD", zhCN: "字幕/VAD"))").tag(IOSSettingsStep.step3SubtitleVad)
                    Text("4 \(iosPickText(lang, zhTW: "進階", en: "More", ja: "詳細", ko: "고급", zhCN: "进阶"))").tag(IOSSettingsStep.step4Advanced)
                }
                .pickerStyle(.segmented)
            }

            switch activeStep {
            case .step1Cohere:
                step1CohereSections
            case .step2Translation:
                step2TranslationSections
            case .step3SubtitleVad:
                step3SubtitleVadSections
            case .step4Advanced:
                step4AdvancedSections
            }
        }
        .fileImporter(
            isPresented: $showCustomModelPicker,
            allowedContentTypes: [.folder],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let folder = urls.first {
                _ = folder.startAccessingSecurityScopedResource()
                prefs.customModelPath = folder.path
                prefs.selectedModelVariant = .customLocal
                hub.loadSelectedModel()
            }
        }
    }

    @ViewBuilder
    private var step1CohereSections: some View {
        IOSSenseVoiceSection(hub: hub, prefs: prefs, accent: accent)

        Section(iosPickText(lang, zhTW: "步驟 1：Cohere Transcribe 2.0 語音模型", en: "Step 1: Cohere Transcribe 2.0 Speech Model", ja: "ステップ 1：Cohere 音声モデル", ko: "단계 1: Cohere 음성 모델", zhCN: "步骤 1：Cohere 语音模型")) {
            let ramGB = IOSModelVariant.physicalMemoryGB
            HStack {
                Image(systemName: IOSModelVariant.isFullModelMemoryRecommended ? "checkmark.shield.fill" : "memorychip")
                    .foregroundColor(IOSModelVariant.isFullModelMemoryRecommended ? .green : accent)
                VStack(alignment: .leading, spacing: 2) {
                    Text(strings.detectedRam(ramGB))
                        .font(.subheadline.weight(.semibold))
                    Text(IOSModelVariant.isFullModelMemoryRecommended ? strings.ramSufficient : strings.ramRecommendNano)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }

            Picker(iosPickText(lang, zhTW: "選擇模型版本", en: "ASR Model Variant", ja: "モデル選択", ko: "모델 선택", zhCN: "选择模型版本"), selection: $prefs.selectedModelVariant) {
                ForEach(IOSModelVariant.allCases) { variant in
                    Text(variant.displayName(in: lang)).tag(variant)
                }
            }
            .pickerStyle(.menu)

            modelControls(prefs.selectedModelVariant)

            if let active = downloadManager.activeDownload {
                VStack(alignment: .leading, spacing: 6) {
                    ProgressView(value: active.fraction).tint(accent)
                    HStack {
                        Text(active.statusText).font(.caption2).foregroundColor(.secondary)
                        Spacer()
                        Button(strings.cancelDownload, role: .destructive) { downloadManager.cancel() }
                            .font(.caption2.bold())
                    }
                }
            }
            if let err = downloadManager.lastError {
                Text(err).font(.caption).foregroundColor(.red)
            }

            DisclosureGroup(iosPickText(lang, zhTW: "模型說明與主流支援語言（14 語 + 自動偵測）", en: "Supported Languages & Guide", ja: "対応言語とガイド", ko: "지원 언어 및 가이드", zhCN: "模型说明与支持语言"), isExpanded: $showAsrGuide) {
                Text("主流支援語言：繁／簡中文、英、日、韓、法、德、西、義、葡、荷、波、希、越、阿（共 14 語 + 自動偵測）。Nano INT8 低延遲省記憶體，Full INT8 高準確率但建議較大 RAM。")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
        }

        IOSAsrBenchmarkSection(hub: hub, accent: accent, showAsrBenchmark: $showAsrBenchmark)
    }

    @ViewBuilder
    private var step2TranslationSections: some View {
        Section(iosPickText(lang, zhTW: "步驟 2：即時翻譯引擎（獨立設定）", en: "Step 2: Live Translation Engine", ja: "ステップ 2：翻訳エンジン", ko: "단계 2: 번역 엔진", zhCN: "步骤 2：实时翻译引擎")) {
            Toggle(strings.autoTranslate, isOn: $prefs.autoTranslate)
                .onChange(of: prefs.autoTranslate) { _, newVal in
                    hub.pipManager.applyAppearance(
                        showOriginal: prefs.pipShowOriginal,
                        fontSize: prefs.pipFontSize,
                        aspectPreset: prefs.pipAspectPreset,
                        historyLineCount: prefs.overlayHistoryLines,
                        autoTranslate: newVal
                    )
                }
            Toggle(strings.convertTraditional, isOn: $prefs.convertChineseToTraditional)

            Picker(strings.translationEngine, selection: $prefs.translatorBackend) {
                ForEach(IOSTranslatorBackend.allCases) { backend in
                    Text(backend.displayName(in: lang)).tag(backend)
                }
            }
            .pickerStyle(.menu)

            DisclosureGroup(iosPickText(lang, zhTW: "引擎差異說明與主流支援語言", en: "Engine Guide & Languages", ja: "エンジン比較と対応言語", ko: "엔진 설명 및 지원 언어", zhCN: "引擎差异说明与支持语言"), isExpanded: $showTxGuide) {
                Text("主流支援語言：MarianMT 覆蓋中／英／日／韓／法／德／西／義／葡／荷／波／希／越／阿，免網路且極速省電。Qwen3.5 與 Google 直譯支援全球主流多語；建議即時字幕優先使用 MarianMT。")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }

            if prefs.translatorBackend == .customApi {
                VStack(alignment: .leading, spacing: 6) {
                    Text(strings.customApiHint)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                    HStack(spacing: 8) {
                        Button("Qwen3.5 0.8B") { prefs.apiModel = "qwen3.5:0.8b" }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        Button("Qwen3.5 2B") { prefs.apiModel = "qwen3.5:2b" }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                    }
                }
                TextField("API Endpoint URL", text: $prefs.apiEndpoint)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                TextField("Model (e.g. gpt-4o-mini / qwen3.5:0.8b)", text: $prefs.apiModel)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                SecureField("API Key (optional for Ollama)", text: $prefs.apiKey)
            }
        }

        Section {
            let entryCount = GlossaryBiasing.parse(prefs.userGlossaryText).count
            DisclosureGroup(
                iosPickText(
                    lang,
                    zhTW: "熱詞／專名詞表（Glossary • \(entryCount) 條）",
                    en: "Glossary / Hotwords (\(entryCount) entries)",
                    ja: "用語集・ホットワード（\(entryCount) 件）",
                    ko: "용어집 / 핫워드 (\(entryCount)개)",
                    zhCN: "热词/专名词表（Glossary • \(entryCount) 条）"
                ),
                isExpanded: $showGlossary
            ) {
                Text(iosPickText(
                    lang,
                    zhTW: "每行一筆，支援：`誤聽1|誤聽2 => 正確詞 -> 譯文` 或 `原文 -> 譯文`。ASR 後處理自動對齊，Qwen / API 注入術語提示，NMT 與 OpenCC 後保留指定譯法。",
                    en: "One rule per line: `misheard => canonical -> translation` or `source -> target`. Aligns ASR output and injects terminology hints into LLM / post-processing.",
                    ja: "1行1件：`誤認識 => 正しい語 -> 訳語` または `原文 -> 訳語`。ASR 後処理と LLM 用語ヒントに反映します。",
                    ko: "한 줄에 하나: `오인식 => 정식 용어 -> 번역어` 또는 `원문 -> 번역어`. ASR 정렬 및 LLM 용어 힌트에 적용됩니다.",
                    zhCN: "每行一条，支持：`误听1|误听2 => 正确词 -> 译文` 或 `原文 -> 译文`。自动对齐 ASR 并注入术语提示。"
                ))
                .font(.caption2)
                .foregroundColor(.secondary)

                TextEditor(text: $prefs.userGlossaryText)
                    .frame(minHeight: 100)
                    .font(.caption.monospaced())
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        Button("VTuber/動畫") {
                            prefs.userGlossaryText = prefs.userGlossaryText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                ? GlossaryBiasing.presetVtuberAnime
                                : "\(prefs.userGlossaryText)\n\(GlossaryBiasing.presetVtuberAnime)"
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        Button("遊戲術語") {
                            prefs.userGlossaryText = prefs.userGlossaryText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                ? GlossaryBiasing.presetGaming
                                : "\(prefs.userGlossaryText)\n\(GlossaryBiasing.presetGaming)"
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        Button("技術名詞") {
                            prefs.userGlossaryText = prefs.userGlossaryText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                ? GlossaryBiasing.presetTechTerms
                                : "\(prefs.userGlossaryText)\n\(GlossaryBiasing.presetTechTerms)"
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        Button(iosPickText(lang, zhTW: "聖歌禮儀", en: "Liturgical Chant", ja: "聖歌・典礼", ko: "성가/전례", zhCN: "圣歌礼仪")) {
                            prefs.userGlossaryText = prefs.userGlossaryText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                ? GlossaryBiasing.presetLiturgicalChant
                                : "\(prefs.userGlossaryText)\n\(GlossaryBiasing.presetLiturgicalChant)"
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        Button("清空", role: .destructive) {
                            prefs.userGlossaryText = ""
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    }
                }
            }
        }

        if prefs.translatorBackend == .marianMt || prefs.translatorBackend == .hybridDirect {
            IOSMarianPacksSection(marian: hub.marianTranslator, prefs: prefs, accent: accent)
        }

        if prefs.translatorBackend == .localQwen {
            IOSQwenLocalSection(qwen: hub.qwenTranslator, prefs: prefs, accent: accent)
        }

        IOSBenchmarkSection(hub: hub, accent: accent, showBenchmark: $showBenchmark)
    }

    @ViewBuilder
    private var step3SubtitleVadSections: some View {
        Section(strings.sectionPiP) {
            Picker(iosPickText(lang, zhTW: "同時顯示歷史句數", en: "Visible History Lines", ja: "同時表示する履歴行数", ko: "동시 표시 줄 수", zhCN: "同时显示历史句数"), selection: $prefs.overlayHistoryLines) {
                Text(iosPickText(lang, zhTW: "1 句（僅當前）", en: "1 Line", ja: "1行", ko: "1줄", zhCN: "1 句")).tag(0)
                Text(iosPickText(lang, zhTW: "2 句（含上一句）", en: "2 Lines (+prev)", ja: "2行 (+前句)", ko: "2줄 (+이전)", zhCN: "2 句 (+上一句)")).tag(1)
                Text(iosPickText(lang, zhTW: "3 句（含上上句）", en: "3 Lines (+2 prev)", ja: "3行 (+2前句)", ko: "3줄 (+2이전)", zhCN: "3 句 (+上上句)")).tag(2)
            }
            .pickerStyle(.segmented)

            Picker(strings.pipAspectLabel, selection: $prefs.pipAspectPreset) {
                ForEach(PiPSubtitleAspectPreset.allCases) { preset in
                    Text(preset.displayName(in: lang)).tag(preset)
                }
            }
            Toggle(strings.pipShowOrig, isOn: $prefs.pipShowOriginal)
            VStack(alignment: .leading) {
                Text(strings.pipFontLabel(Int(prefs.pipFontSize))).font(.caption)
                Slider(value: $prefs.pipFontSize, in: 14...30, step: 1)
            }
            Text(strings.pipHint)
                .font(.caption2)
                .foregroundColor(.secondary)
        }
        .onChange(of: prefs.overlayHistoryLines) { _, newLines in
            hub.pipManager.applyAppearance(showOriginal: prefs.pipShowOriginal, fontSize: prefs.pipFontSize, aspectPreset: prefs.pipAspectPreset, historyLineCount: newLines, autoTranslate: prefs.autoTranslate)
        }
        .onChange(of: prefs.pipAspectPreset) { _, newPreset in
            hub.pipManager.applyAppearance(showOriginal: prefs.pipShowOriginal, fontSize: prefs.pipFontSize, aspectPreset: newPreset, historyLineCount: prefs.overlayHistoryLines, autoTranslate: prefs.autoTranslate)
        }
        .onChange(of: prefs.pipShowOriginal) { _, newVal in
            hub.pipManager.applyAppearance(showOriginal: newVal, fontSize: prefs.pipFontSize, aspectPreset: prefs.pipAspectPreset, historyLineCount: prefs.overlayHistoryLines, autoTranslate: prefs.autoTranslate)
        }
        .onChange(of: prefs.pipFontSize) { _, newSize in
            hub.pipManager.applyAppearance(showOriginal: prefs.pipShowOriginal, fontSize: newSize, aspectPreset: prefs.pipAspectPreset, historyLineCount: prefs.overlayHistoryLines, autoTranslate: prefs.autoTranslate)
        }

        Section(iosPickText(lang, zhTW: "自適應自動 VAD v4.0（免手動調整）", en: "Adaptive Auto-VAD v4.0", ja: "適応型自動 VAD v4.0", ko: "적응형 자동 VAD v4.0", zhCN: "自适应自动 VAD v4.0")) {
            Toggle(iosPickText(lang, zhTW: "啟用自動 VAD v4.0（多子演算法 + 音節率 + 語義尾音守護）", en: "Enable Auto-VAD v4.0 (multi-algo + syllabic rate + semantic guard)", ja: "自動 VAD v4.0 を有効化", ko: "자동 VAD v4.0 사용", zhCN: "启用自动 VAD v4.0"), isOn: $prefs.autoVadEnabled)
            Picker(iosPickText(lang, zhTW: "模式設定檔", en: "Mode Profile", ja: "プロファイル", ko: "모드 프로필", zhCN: "模式配置"), selection: $prefs.autoVadProfile) {
                ForEach(AutoVadProfile.allCases) { profile in
                    Text(profile.displayName(in: lang)).tag(profile)
                }
            }
            .onChange(of: prefs.autoVadProfile) { _, newProfile in
                if newProfile == .chant && !prefs.autoVadEnabled {
                    prefs.autoVadEnabled = true
                }
            }
            Text(
                !hub.liveState.autoVadStatus.isEmpty
                    ? hub.liveState.autoVadStatus
                    : (prefs.autoVadProfile == .chant
                        ? iosPickText(lang, zhTW: "聖歌／合唱模式：自動啟用 FireRedVAD ONNX（抗混響、長尾音守護）", en: "Chant / Choir mode: uses FireRedVAD ONNX (reverb-resistant, long hangover)", ja: "聖歌・合唱モード：FireRedVAD ONNX 使用", ko: "성가/합창 모드: FireRedVAD ONNX 사용", zhCN: "圣歌／合唱模式：自动启用 FireRedVAD ONNX")
                        : (prefs.autoVadEnabled
                            ? iosPickText(lang, zhTW: "Auto-VAD v4.0 待命中：抗爆破音誤切、語義完整提早定稿、288ms 重疊縫合", en: "Auto-VAD v4.0 armed: plosive immunity, semantic endpoint guard, 288ms overlap stitch", ja: "Auto-VAD v4.0 待機中", ko: "Auto-VAD v4.0 대기 중", zhCN: "Auto-VAD v4.0 待命中")
                            : iosPickText(lang, zhTW: "已切換為手動 VAD 模式", en: "Manual VAD mode active", ja: "手動 VAD モード", ko: "수동 VAD 모드", zhCN: "已切换为手动 VAD")))
            )
            .font(.caption2)
            .foregroundColor((prefs.autoVadEnabled || prefs.autoVadProfile == .chant) ? accent : .secondary)

            Toggle(strings.enableInterim, isOn: $prefs.liveInterimEnabled)

            DisclosureGroup(iosPickText(lang, zhTW: "手動微調 VAD 參數與預設檔", en: "Manual VAD Sliders & Presets", ja: "手動 VAD スライダー", ko: "수동 VAD 설정", zhCN: "手动微调 VAD 参数"), isExpanded: $showManualVad) {
                HStack(spacing: 8) {
                    Button(strings.presetFast) {
                        prefs.vadThreshold = 0.42
                        prefs.vadHangoverMs = 240
                        prefs.vadHardSplitMs = 3_200
                        prefs.liveInterimEnabled = true
                    }.buttonStyle(.bordered)
                    Button(strings.presetBalanced) {
                        prefs.vadThreshold = 0.45
                        prefs.vadHangoverMs = 300
                        prefs.vadHardSplitMs = 3_800
                        prefs.liveInterimEnabled = true
                    }.buttonStyle(.borderedProminent)
                    Button(strings.presetLong) {
                        prefs.vadThreshold = 0.50
                        prefs.vadHangoverMs = 550
                        prefs.vadHardSplitMs = 6_000
                        prefs.liveInterimEnabled = false
                    }.buttonStyle(.bordered)
                }
                VStack(alignment: .leading) {
                    Text(strings.vadThresholdLabel(prefs.vadThreshold)).font(.caption)
                    Slider(value: $prefs.vadThreshold, in: 0.25...0.75, step: 0.01)
                }
                Stepper(strings.vadHangoverLabel(prefs.vadHangoverMs), value: $prefs.vadHangoverMs, in: 180...1000, step: 20)
                Stepper(strings.vadHardSplitLabel(prefs.vadHardSplitMs), value: $prefs.vadHardSplitMs, in: 2500...9000, step: 200)
            }

            DisclosureGroup(strings.sectionFilters, isExpanded: $showFilters) {
                Toggle(strings.toggleSticky, isOn: $prefs.enableStickyAutoLanguage)
                Toggle(strings.toggleRepGuard, isOn: $prefs.enableRepetitionGuard)
                Toggle(strings.toggleSanitizer, isOn: $prefs.enableTranscriptSanitizer)
                Toggle(strings.toggleStrictVad, isOn: $prefs.enableStrictVadFilter)
            }
        }
    }

    @ViewBuilder
    private var step4AdvancedSections: some View {
        Section {
            Picker(iosPickText(lang, zhTW: "外觀主題", en: "Appearance", ja: "外観テーマ", ko: "화면 테마", zhCN: "外观主题"), selection: $prefs.themeMode) {
                ForEach(IOSThemeMode.allCases) { mode in
                    Text(mode.displayNameZh).tag(mode)
                }
            }
            .pickerStyle(.segmented)
        } header: {
            Text(iosPickText(lang, zhTW: "外觀主題（深色 / 淺色 / 跟隨系統）", en: "Appearance (Dark / Light / System)", ja: "外観テーマ", ko: "화면 테마", zhCN: "外观主题（深色 / 浅色 / 跟随系统）"))
        }

        Section {
            Picker(strings.uiLanguageLabel, selection: $prefs.uiLanguage) {
                ForEach(IOSUiLanguage.allCases) { option in
                    Text(option.nativeName).tag(option)
                }
            }
            .onChange(of: prefs.uiLanguage) { _, _ in
                hub.refreshLocalizedPlaceholders()
            }
        } header: {
            Text(strings.uiLanguageLabel)
        } footer: {
            Text(strings.uiLanguageFooter)
        }

        Section(strings.sectionInference) {
            Picker("Execution Provider", selection: $prefs.executionProvider) {
                ForEach(IOSExecutionProvider.allCases) { ep in
                    Text(ep.displayName(in: lang)).tag(ep)
                }
            }
            Text(prefs.executionProvider.description(in: lang))
                .font(.caption2)
                .foregroundColor(.secondary)

            Stepper(strings.cpuThreads(prefs.numThreads), value: $prefs.numThreads, in: 1...8)
            Toggle(strings.cpuSpinWait, isOn: $prefs.cpuAllowSpinning)

            if hub.loadedEngine != nil {
                Button(strings.applyAndReload) { hub.loadSelectedModel() }
                Button(strings.unloadReleaseMem, role: .destructive) { hub.unloadModel() }
            }
        }
    }

    @ViewBuilder
    private func modelControls(_ variant: IOSModelVariant) -> some View {
        let downloaded = variant.isDownloaded(customPath: prefs.customModelPath)
        let isLoaded = hub.loadedModelVariant == variant
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(variant.subtitle(in: lang))
                    .font(.caption2)
                    .foregroundColor(.secondary)
                Spacer()
                if isLoaded {
                    Text(strings.inUse)
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.green.opacity(0.25))
                        .foregroundColor(.green)
                        .cornerRadius(6)
                }
            }
            HStack(spacing: 10) {
                if variant == .customLocal {
                    Button(strings.chooseModelFolder) { showCustomModelPicker = true }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                } else if downloaded {
                    Button(isLoaded ? strings.reload : strings.loadModel) {
                        hub.loadSelectedModel()
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)

                    Button(strings.deleteFiles, role: .destructive) {
                        if isLoaded { hub.unloadModel() }
                        try? FileManager.default.removeItem(at: variant.directoryURL())
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                } else {
                    Button("\(strings.download) (\(LatencyFormatter.formatBytes(variant.totalApproxBytes)))") {
                        Task {
                            try? await downloadManager.download(variant: variant)
                            if variant.isDownloaded() {
                                hub.loadSelectedModel()
                            }
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
                    .disabled(downloadManager.isDownloading)
                }
            }
        }
    }
}

private struct IOSSenseVoiceSection: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    let accent: Color

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }

    var body: some View {
        Section(iosPickText(lang, zhTW: "辨識架構模式（v3.7 極速雙模型推薦預設）", en: "ASR Execution Mode (v3.7 Turbo Dual Default)", ja: "認識モード（v3.7 高速デュアル推奨）", ko: "인식 모드 (v3.7 고속 듀얼 기본)", zhCN: "识别架构模式（v3.7 极速双模型推荐默认）")) {
            Picker(iosPickText(lang, zhTW: "辨識模式", en: "ASR Mode", ja: "認識モード", ko: "인식 모드", zhCN: "识别模式"), selection: $prefs.asrExecutionMode) {
                ForEach(IOSAsrExecutionMode.allCases) { mode in
                    Text(mode.shortLabel(in: lang)).tag(mode)
                }
            }
            .pickerStyle(.menu)

            Text(iosPickText(
                lang,
                zhTW: "推薦預設「極速雙模型」：SenseVoice 先行出句（低延遲），背景 Cohere 2.0 精準定稿，僅在實質內容修正時更新不閃爍。另提供「穩準雙模型（零重寫）/ 極速 SV / 僅 Cohere」。",
                en: "Recommended Default: Turbo Dual — SenseVoice delivers ultra-fast first draft while Cohere 2.0 refines in background with low-churn updates. Also supports Steady Dual (zero-rewrite), Fast SV, and Cohere Only.",
                ja: "推奨デフォルト「高速デュアル」：SenseVoice が先行出力し、Cohere 2.0 が背景で低フリッカー精修します。",
                ko: "기본 권장 '고속 듀얼': SenseVoice가 빠르게 초안을 출력하고 Cohere 2.0이 백그라운드에서 저깜빡임으로 정교화합니다.",
                zhCN: "推荐默认“极速双模型”：SenseVoice 先行出句（低延迟），后台 Cohere 2.0 精准定稿，仅实质修正时更新不闪烁。"
            ))
            .font(.caption2)
            .foregroundColor(.secondary)

            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("SenseVoice-Small INT8 (~228 MB)")
                        .font(.caption.weight(.semibold))
                    Text("zh / en / ja / ko / yue • CPU 高速草稿")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Spacer()
                let badgeText: String = hub.senseVoiceEngine != nil ? "已載入" : (hub.isSenseVoiceDownloaded ? "已下載" : "未下載")
                let badgeColor: Color = hub.senseVoiceEngine != nil ? .green : (hub.isSenseVoiceDownloaded ? accent : .secondary)
                Text(badgeText)
                    .font(.caption2.bold())
                    .foregroundColor(badgeColor)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(badgeColor.opacity(0.16))
                    .cornerRadius(6)
            }

            if hub.isSenseVoiceDownloading {
                VStack(alignment: .leading, spacing: 4) {
                    ProgressView(value: hub.senseVoiceDownloadProgress).tint(accent)
                    HStack {
                        Text("\(Int(hub.senseVoiceDownloadProgress * 100))%").font(.caption2).foregroundColor(.secondary)
                        Spacer()
                        Button("取消下載", role: .destructive) { hub.cancelSenseVoiceDownload() }
                            .font(.caption2.bold())
                    }
                }
            } else if !hub.isSenseVoiceDownloaded {
                Button("下載 SenseVoice-Small (228 MB)") { hub.downloadSenseVoice() }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
            } else if hub.senseVoiceEngine != nil {
                HStack(spacing: 8) {
                    Button("卸載釋放 RAM") { hub.unloadSenseVoice() }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    Button("刪除", role: .destructive) { hub.deleteSenseVoice() }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                }
            } else {
                HStack(spacing: 8) {
                    Button(hub.isSenseVoiceLoading ? "載入中…" : "載入") { hub.loadSenseVoice() }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)
                        .disabled(hub.isSenseVoiceLoading)
                    Button("刪除", role: .destructive) { hub.deleteSenseVoice() }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                }
            }

            if let err = hub.senseVoiceError, !err.isEmpty {
                Text(err).font(.caption2).foregroundColor(.red)
            }
        }
    }
}

private struct IOSBenchmarkSection: View {
    @ObservedObject var hub: IOSEngineHub
    let accent: Color
    @Binding var showBenchmark: Bool

    var body: some View {
        Section {
            DisclosureGroup("端到端效能實測（音檔 + VAD + ASR + 無快取翻譯）", isExpanded: $showBenchmark) {
                Picker("測試音檔", selection: $hub.benchAudioPreset) {
                    Text("自動").tag("auto")
                    Text("英文").tag("en")
                    Text("日文").tag("ja")
                    Text("中文").tag("zh")
                }
                .pickerStyle(.segmented)

                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("繞過快取實測解碼、VAD、辨識與翻譯總延遲")
                            .font(.caption)
                        Text("測試後自動卸載暫存載入的模型")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                    Spacer()
                    Button(hub.isBenchmarkRunning ? "實測中…" : "執行實測") {
                        showBenchmark = true
                        hub.runTranslationBenchmark()
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
                    .disabled(hub.isBenchmarkRunning)
                }

                if let report = hub.benchmarkReport {
                    IOSBenchmarkReportBody(report: report, hub: hub, accent: accent)
                }
            }
        }
    }
}

private struct IOSBenchmarkReportBody: View {
    let report: IOSBenchmarkReport
    @ObservedObject var hub: IOSEngineHub
    let accent: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("無快取實測 #\(report.runNumber) • \(report.audioLabel) • 解碼+VAD \(report.decodeAndVadMs)ms")
                .font(.caption2.weight(.semibold))
                .foregroundColor(.green)
            Text(report.recommendationReason)
                .font(.caption.weight(.semibold))
                .foregroundColor(.green)
            if report.recommendedBackend != nil {
                Button("套用推薦引擎") {
                    hub.applyBenchmarkRecommendation()
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
        }
        .padding(.vertical, 2)

        if !report.asrResults.isEmpty {
            let measuredAsr = report.asrResults.filter { $0.status == .measured }
            if !measuredAsr.isEmpty {
                let summary = measuredAsr.map { "\($0.engineName) \($0.asrMs)ms" }.joined(separator: " • ")
                Text("ASR 參考（完整比較請見步驟 1）：\(summary)")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
        }

        ForEach(report.entries) { entry in
            IOSBenchmarkEntryRow(entry: entry, accent: accent)
        }
    }
}

private struct IOSBenchmarkEntryRow: View {
    let entry: IOSBenchmarkEntry
    let accent: Color

    var body: some View {
        let badge: (String, Color) = {
            switch entry.status {
            case .measured:
                if entry.avgLatencyMs < 150 { return ("極速", .green) }
                if entry.avgLatencyMs < 450 { return ("流暢", accent) }
                if entry.avgLatencyMs < 900 { return ("中等", .orange) }
                return ("偏慢", .red)
            case .notInstalled:
                return ("未安裝", .secondary)
            case .failed:
                return ("失敗", .red)
            }
        }()
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 8) {
                Text(entry.engineName)
                    .font(.caption.weight(.semibold))
                    .lineLimit(2)
                Spacer()
                Text(badge.0)
                    .font(.caption2.bold())
                    .foregroundColor(badge.1)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(badge.1.opacity(0.18))
                    .cornerRadius(6)
            }
            if entry.status == .measured {
                let e2eText = entry.e2eLatencyMs > 0 ? " • E2E \(entry.e2eLatencyMs) ms" : ""
                Text("MT \(entry.avgLatencyMs) ms\(e2eText) • \(String(format: "%.1f", entry.charsPerSec)) c/s")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
            if !entry.sampleTranslation.isEmpty {
                Text("↳ \(entry.sampleTranslation)")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            } else if !entry.note.isEmpty {
                Text(entry.note)
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
        }
        .padding(.vertical, 2)
    }
}

private struct IOSMarianPacksSection: View {
    @ObservedObject var marian: IOSMarianOnnxTranslator
    @ObservedObject var prefs: IOSPreferences
    let accent: Color
    @State private var showDetails = false

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }
    private var strings: IOSAppStrings { prefs.strings }

    var body: some View {
        Section(strings.sectionMarian) {
            let total = IOSMarianModelPack.allCases.count
            let installedCount = marian.installedPacks.count
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("一鍵全裝全部 \(total) 組 MarianMT 語言包（\(installedCount)/\(total)）")
                            .font(.subheadline.weight(.semibold))
                        Text("涵蓋中／英／日／韓／歐／越／阿主流語系，免逐一點選")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                    Spacer()
                    if marian.isBatchDownloading {
                        Button(strings.cancelDownload, role: .destructive) {
                            marian.cancelAllBatchDownloads()
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    } else if !marian.isAllPacksInstalled {
                        Button("一鍵全裝") {
                            marian.downloadAllPacks()
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)
                    } else {
                        Text("✓ 已全裝")
                            .font(.caption.bold())
                            .foregroundColor(.green)
                    }
                }
                if marian.isBatchDownloading {
                    let frac = marian.batchTotalCount > 0
                        ? min(1.0, (Double(marian.batchCompletedCount) + marian.downloadFraction) / Double(marian.batchTotalCount))
                        : 0
                    ProgressView(value: frac).tint(accent)
                    Text("\(marian.batchCompletedCount)/\(marian.batchTotalCount) • \(marian.batchCurrentPackName)")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                } else if let err = marian.batchError {
                    Text(err).font(.caption2).foregroundColor(.red)
                }
                if installedCount > 0 && !marian.isBatchDownloading {
                    Button("移除全部語言包", role: .destructive) {
                        marian.deleteAllPacks()
                    }
                    .font(.caption2)
                }
            }
            .padding(.vertical, 2)

            if let activePack = marian.activeDownloadPack, !marian.isBatchDownloading {
                VStack(alignment: .leading, spacing: 6) {
                    ProgressView(value: marian.downloadFraction).tint(accent)
                    HStack {
                        Text(marian.downloadStatusText).font(.caption2).foregroundColor(.secondary)
                        Spacer()
                        Button(strings.cancelDownload, role: .destructive) { marian.cancelDownload() }
                            .font(.caption2.bold())
                    }
                    Text("\(strings.downloadingPrefix)\(activePack.displayName(in: lang))")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }
            if let err = marian.lastError, !marian.isBatchDownloading {
                Text(err).font(.caption).foregroundColor(.red)
            }

            DisclosureGroup("檢視 \(total) 組語言包明細", isExpanded: $showDetails) {
                ForEach(IOSMarianModelPack.allCases) { pack in
                    let installed = marian.installedPacks.contains(pack)
                    HStack(alignment: .center, spacing: 10) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(pack.displayName(in: lang))
                                .font(.subheadline.weight(.semibold))
                            Text(installed ? "\(strings.readyPrefix)\(pack.subtitle(in: lang))" : pack.subtitle(in: lang))
                                .font(.caption2)
                                .foregroundColor(installed ? .green : .secondary)
                        }
                        Spacer()
                        if installed {
                            Button(strings.remove, role: .destructive) {
                                marian.deletePack(pack)
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        } else {
                            Button(strings.download) {
                                marian.downloadPack(pack)
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                            .disabled(marian.activeDownloadPack != nil || marian.isBatchDownloading)
                        }
                    }
                    .padding(.vertical, 2)
                }
            }
        }
    }
}

private struct IOSQwenLocalSection: View {
    @ObservedObject var qwen: IOSQwenLocalTranslator
    @ObservedObject var prefs: IOSPreferences
    let accent: Color
    @State private var showGgufImporter = false

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }
    private var strings: IOSAppStrings { prefs.strings }

    var body: some View {
        Section(strings.sectionQwen) {
            VStack(alignment: .leading, spacing: 4) {
                Text(strings.qwenWarning)
                    .font(.caption2)
                    .foregroundColor(.orange)
                if !qwen.loadedBackendLabel.isEmpty {
                    Text("\(strings.currentLoadedPrefix)\(qwen.loadedBackendLabel)")
                        .font(.caption2.bold())
                        .foregroundColor(.green)
                }
            }
            .padding(.vertical, 2)

            Toggle(strings.enableMetal, isOn: $prefs.qwenUseMetal)
                .font(.caption)

            Picker(iosPickText(lang, zhTW: "選擇 Qwen3.5 模型", en: "Qwen3.5 Model", ja: "Qwen3.5 モデル", ko: "Qwen3.5 모델", zhCN: "选择 Qwen3.5 模型"), selection: $prefs.selectedQwenVariant) {
                ForEach(IOSQwenModelVariant.allCases) { variant in
                    Text(variant.displayName(in: lang)).tag(variant)
                }
            }
            .pickerStyle(.menu)

            if let activeVar = qwen.activeDownloadVariant {
                VStack(alignment: .leading, spacing: 6) {
                    ProgressView(value: qwen.downloadFraction).tint(accent)
                    HStack {
                        Text(qwen.downloadStatusText)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                        Spacer()
                        Button(strings.cancelDownload, role: .destructive) {
                            qwen.cancelDownload()
                        }
                        .font(.caption2.bold())
                    }
                    Text("\(strings.downloadingPrefix)\(activeVar.displayName(in: lang))")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }

            if qwen.isLoadingModel {
                HStack(spacing: 8) {
                    ProgressView()
                    Text(strings.loadingQwenMetal)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }

            if let err = qwen.lastError, !err.isEmpty {
                Text(err).font(.caption).foregroundColor(.red)
            }

            let variant = prefs.selectedQwenVariant
            let installed = qwen.downloadedVariants.contains(variant)
            let isLoaded = qwen.loadedVariant == variant
            VStack(alignment: .leading, spacing: 6) {
                Text(installed ? "\(strings.readyPrefix)\(variant.subtitle(in: lang))" : variant.subtitle(in: lang))
                    .font(.caption2)
                    .foregroundColor(installed ? .green : .secondary)

                HStack(spacing: 10) {
                    if !variant.isBuiltInDownload {
                        Button(strings.importGguf) { showGgufImporter = true }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                    }

                    if installed {
                        Button(isLoaded ? strings.reload : strings.loadAndEnable) {
                            prefs.translatorBackend = .localQwen
                            qwen.loadModel(variant: variant, numThreads: prefs.numThreads, useMetal: prefs.qwenUseMetal)
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)
                        .disabled(qwen.isLoadingModel)

                        if isLoaded {
                            Button(strings.unload) { qwen.unloadModel() }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                        }

                        Button(strings.delete, role: .destructive) { qwen.deleteModel(variant) }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                    } else if variant.isBuiltInDownload {
                        Button("\(strings.oneClickDownload) (\(LatencyFormatter.formatBytes(variant.expectedSizeBytes)))") {
                            prefs.translatorBackend = .localQwen
                            qwen.download(variant: variant, autoLoadAfter: true, numThreads: prefs.numThreads, useMetal: prefs.qwenUseMetal)
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)
                        .disabled(qwen.activeDownloadVariant != nil || qwen.isLoadingModel)
                    }
                }
            }
            .padding(.vertical, 3)
        }
        .fileImporter(
            isPresented: $showGgufImporter,
            allowedContentTypes: [.data, .item],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let picked = urls.first {
                prefs.selectedQwenVariant = .customGguf
                prefs.translatorBackend = .localQwen
                qwen.importCustomGguf(from: picked, autoLoadAfter: true, numThreads: prefs.numThreads, useMetal: prefs.qwenUseMetal)
            }
        }
    }
}

private struct IOSAsrBenchmarkSection: View {
    @ObservedObject var hub: IOSEngineHub
    let accent: Color
    @Binding var showAsrBenchmark: Bool

    var body: some View {
        Section {
            DisclosureGroup("語音模型速度實測（ASR Benchmark）", isExpanded: $showAsrBenchmark) {
                Picker("測試音檔", selection: $hub.asrBenchAudioPreset) {
                    Text("自動").tag("auto")
                    Text("英文").tag("en")
                    Text("日文").tag("ja")
                    Text("中文").tag("zh")
                }
                .pickerStyle(.segmented)

                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("實測 SenseVoice / Cohere 2.0 / 雙模型速度與 RTF")
                            .font(.caption)
                        Text("不需翻譯模型，直接比較首句與完整辨識耗時")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                    Spacer()
                    Button(hub.isAsrBenchmarkRunning ? "實測中…" : "執行實測") {
                        showAsrBenchmark = true
                        hub.runAsrBenchmark()
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
                    .disabled(hub.isAsrBenchmarkRunning)
                }

                if let report = hub.asrBenchmarkReport {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("ASR 實測 #\(report.runNumber) • \(report.audioLabel) • 解碼+VAD \(report.decodeAndVadMs)ms")
                            .font(.caption2.weight(.semibold))
                            .foregroundColor(.green)
                        Text(report.recommendationReason)
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.green)
                        Button("套用推薦模式") {
                            hub.applyAsrBenchmarkRecommendation()
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    }
                    .padding(.vertical, 2)

                    ForEach(report.entries) { entry in
                        let badgeText: String = {
                            switch entry.status {
                            case .measured:
                                if entry.rtf < 0.35 { return "極速" }
                                if entry.rtf < 0.70 { return "流暢" }
                                return "偏慢"
                            case .notInstalled: return "未安裝"
                            case .failed: return "失敗"
                            }
                        }()
                        let badgeColor: Color = {
                            switch entry.status {
                            case .measured:
                                if entry.rtf < 0.35 { return .green }
                                if entry.rtf < 0.70 { return accent }
                                return .orange
                            case .notInstalled: return .secondary
                            case .failed: return .red
                            }
                        }()
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 8) {
                                Text(entry.engineName)
                                    .font(.caption.weight(.semibold))
                                    .lineLimit(2)
                                Spacer()
                                Text(badgeText)
                                    .font(.caption2.bold())
                                    .foregroundColor(badgeColor)
                                    .padding(.horizontal, 7)
                                    .padding(.vertical, 2)
                                    .background(badgeColor.opacity(0.18))
                                    .cornerRadius(6)
                            }
                            if entry.status == .measured {
                                Text("ASR \(entry.asrMs) ms • TTFT \(entry.ttftMs) ms • RTF \(String(format: "%.3f", entry.rtf))")
                                    .font(.caption2)
                                    .foregroundColor(accent)
                            }
                            if !entry.note.isEmpty {
                                Text(entry.note).font(.caption2).foregroundColor(.secondary)
                            }
                            if !entry.transcript.isEmpty {
                                Text("↳ \(entry.transcript)")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                    .lineLimit(2)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                }
            }
        }
    }
}
