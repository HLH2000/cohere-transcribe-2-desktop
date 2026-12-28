import SwiftUI
import UniformTypeIdentifiers

struct SettingsModelsView: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    @ObservedObject var downloadManager: IOSModelDownloadManager
    @State private var showCustomModelPicker = false

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }
    private var strings: IOSAppStrings { prefs.strings }
    private let accent = Color(red: 56/255, green: 189/255, blue: 248/255)

    var body: some View {
        Form {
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

            Section(strings.sectionMemory) {
                let ramGB = IOSModelVariant.physicalMemoryGB
                HStack {
                    Image(systemName: IOSModelVariant.isFullModelMemoryRecommended ? "checkmark.shield.fill" : "memorychip")
                        .foregroundColor(IOSModelVariant.isFullModelMemoryRecommended ? .green : accent)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(strings.detectedRam(ramGB))
                            .font(.subheadline.weight(.semibold))
                        Text(IOSModelVariant.isFullModelMemoryRecommended
                             ? strings.ramSufficient
                             : strings.ramRecommendNano)
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
            }

            Section(strings.sectionCohereModels) {
                ForEach(IOSModelVariant.allCases) { variant in
                    modelRow(variant)
                }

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
                Text("說明 • 主流支援語言：繁／簡中文、英、日、韓、法、德、西、義、葡、荷、波、希、越、阿（共 14 語 + 自動偵測）。Nano INT8 低延遲省記憶體，Full INT8 高準確率但建議較大 RAM。")
                    .font(.caption2)
                    .foregroundColor(.secondary)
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

            Section(strings.sectionTranslation) {
                Picker(strings.translationEngine, selection: $prefs.translatorBackend) {
                    ForEach(IOSTranslatorBackend.allCases) { backend in
                        Text(backend.displayName(in: lang)).tag(backend)
                    }
                }
                Toggle(strings.convertTraditional, isOn: $prefs.convertChineseToTraditional)

                Text("主流支援語言：MarianMT 覆蓋中／英／日／韓／法／德／西／義／葡／荷／波／希／越／阿；Qwen3.5 與 Google 直譯支援全球主流多語。建議即時字幕優先使用 MarianMT。")
                    .font(.caption2)
                    .foregroundColor(.secondary)

                if prefs.translatorBackend == .localQwen {
                    Text(strings.localQwenHint)
                        .font(.caption2)
                        .foregroundColor(accent)
                }

                if prefs.translatorBackend == .customApi {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(strings.customApiHint)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                        HStack(spacing: 8) {
                            Button("Qwen3.5 0.8B") {
                                prefs.apiModel = "qwen3.5:0.8b"
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            Button("Qwen3.5 2B") {
                                prefs.apiModel = "qwen3.5:2b"
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                    }
                    .padding(.vertical, 2)

                    TextField("API Endpoint URL", text: $prefs.apiEndpoint)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("Model (e.g. gpt-4o-mini / qwen3.5:0.8b)", text: $prefs.apiModel)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("API Key (optional for Ollama)", text: $prefs.apiKey)
                }
            }

            IOSBenchmarkSection(hub: hub, accent: accent)

            IOSMarianPacksSection(marian: hub.marianTranslator, prefs: prefs, accent: accent)

            IOSQwenLocalSection(qwen: hub.qwenTranslator, prefs: prefs, accent: accent)

            Section(strings.sectionPiP) {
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
            .onChange(of: prefs.pipAspectPreset) { _, newPreset in
                hub.pipManager.applyAppearance(showOriginal: prefs.pipShowOriginal, fontSize: prefs.pipFontSize, aspectPreset: newPreset)
            }
            .onChange(of: prefs.pipShowOriginal) { _, newVal in
                hub.pipManager.applyAppearance(showOriginal: newVal, fontSize: prefs.pipFontSize, aspectPreset: prefs.pipAspectPreset)
            }
            .onChange(of: prefs.pipFontSize) { _, newSize in
                hub.pipManager.applyAppearance(showOriginal: prefs.pipShowOriginal, fontSize: newSize, aspectPreset: prefs.pipAspectPreset)
            }

            Section(strings.sectionVad) {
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
                Toggle(strings.enableInterim, isOn: $prefs.liveInterimEnabled)
            }

            Section(header: Text(strings.sectionFilters)) {
                Toggle(strings.toggleSticky, isOn: $prefs.enableStickyAutoLanguage)
                Toggle(strings.toggleRepGuard, isOn: $prefs.enableRepetitionGuard)
                Toggle(strings.toggleSanitizer, isOn: $prefs.enableTranscriptSanitizer)
                Toggle(strings.toggleStrictVad, isOn: $prefs.enableStrictVadFilter)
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
    private func modelRow(_ variant: IOSModelVariant) -> some View {
        let downloaded = variant.isDownloaded(customPath: prefs.customModelPath)
        let isSelected = prefs.selectedModelVariant == variant
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(variant.displayName(in: lang))
                        .font(.subheadline.weight(.semibold))
                    Text(variant.subtitle(in: lang))
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Spacer()
                if isSelected && hub.loadedModelVariant == variant {
                    Text(strings.inUse)
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.green.opacity(0.25))
                        .cornerRadius(6)
                }
            }

            HStack(spacing: 10) {
                if variant == .customLocal {
                    Button(strings.chooseModelFolder) { showCustomModelPicker = true }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                } else if downloaded {
                    Button(hub.loadedModelVariant == variant ? strings.reload : strings.loadModel) {
                        prefs.selectedModelVariant = variant
                        hub.loadSelectedModel()
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)

                    Button(strings.deleteFiles, role: .destructive) {
                        if hub.loadedModelVariant == variant {
                            hub.unloadModel()
                        }
                        try? FileManager.default.removeItem(at: variant.directoryURL())
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                } else {
                    Button("\(strings.download) (\(LatencyFormatter.formatBytes(variant.totalApproxBytes)))") {
                        prefs.selectedModelVariant = variant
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
        .padding(.vertical, 4)
    }
}

private struct IOSBenchmarkSection: View {
    @ObservedObject var hub: IOSEngineHub
    let accent: Color

    var body: some View {
        Section("本機翻譯效能實測（Benchmark）與推薦指引") {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("實測比較 MarianMT、Qwen3.5 與 Google 直譯")
                        .font(.caption)
                    Text("測試後會自動卸載暫存載入的 Qwen3.5 模型")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Spacer()
                Button(hub.isBenchmarkRunning ? "實測中…" : "執行實測") {
                    hub.runTranslationBenchmark()
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.small)
                .disabled(hub.isBenchmarkRunning)
            }

            if let report = hub.benchmarkReport {
                VStack(alignment: .leading, spacing: 6) {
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

                ForEach(report.entries) { entry in
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Text(entry.engineName)
                                .font(.caption.weight(.semibold))
                            Spacer()
                            switch entry.status {
                            case .measured:
                                Text("\(entry.avgLatencyMs) ms • \(String(format: "%.1f", entry.charsPerSec)) c/s")
                                    .font(.caption2)
                                    .foregroundColor(accent)
                            case .notInstalled:
                                Text("未安裝")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            case .failed:
                                Text("測試失敗")
                                    .font(.caption2)
                                    .foregroundColor(.red)
                            }
                        }
                        if !entry.sampleTranslation.isEmpty {
                            Text("↳ \(entry.sampleTranslation)")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                                .lineLimit(1)
                        } else if !entry.note.isEmpty {
                            Text(entry.note)
                                .font(.caption2)
                                .foregroundColor(.secondary)
                                .lineLimit(1)
                        }
                    }
                }
            }
        }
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

            ForEach(IOSQwenModelVariant.allCases) { variant in
                let installed = qwen.downloadedVariants.contains(variant)
                let isLoaded = qwen.loadedVariant == variant
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(variant.displayName(in: lang))
                                .font(.subheadline.weight(.semibold))
                            Text(installed ? "\(strings.readyPrefix)\(variant.subtitle(in: lang))" : variant.subtitle(in: lang))
                                .font(.caption2)
                                .foregroundColor(installed ? .green : .secondary)
                        }
                        Spacer()
                        if isLoaded {
                            Text(strings.inUse)
                                .font(.caption2.bold())
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(Color.green.opacity(0.25))
                                .cornerRadius(6)
                        }
                    }

                    HStack(spacing: 10) {
                        if !variant.isBuiltInDownload {
                            Button(strings.importGguf) {
                                showGgufImporter = true
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }

                        if installed {
                            Button(isLoaded ? strings.reload : strings.loadAndEnable) {
                                prefs.selectedQwenVariant = variant
                                prefs.translatorBackend = .localQwen
                                qwen.loadModel(
                                    variant: variant,
                                    numThreads: prefs.numThreads,
                                    useMetal: prefs.qwenUseMetal
                                )
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                            .disabled(qwen.isLoadingModel)

                            if isLoaded {
                                Button(strings.unload) {
                                    qwen.unloadModel()
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                            }

                            Button(strings.delete, role: .destructive) {
                                qwen.deleteModel(variant)
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        } else if variant.isBuiltInDownload {
                            Button("\(strings.oneClickDownload) (\(LatencyFormatter.formatBytes(variant.expectedSizeBytes)))") {
                                prefs.selectedQwenVariant = variant
                                prefs.translatorBackend = .localQwen
                                qwen.download(
                                    variant: variant,
                                    autoLoadAfter: true,
                                    numThreads: prefs.numThreads,
                                    useMetal: prefs.qwenUseMetal
                                )
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                            .disabled(qwen.activeDownloadVariant != nil || qwen.isLoadingModel)
                        }
                    }
                }
                .padding(.vertical, 3)
            }
        }
        .fileImporter(
            isPresented: $showGgufImporter,
            allowedContentTypes: [.data, .item],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let picked = urls.first {
                prefs.selectedQwenVariant = .customGguf
                prefs.translatorBackend = .localQwen
                qwen.importCustomGguf(
                    from: picked,
                    autoLoadAfter: true,
                    numThreads: prefs.numThreads,
                    useMetal: prefs.qwenUseMetal
                )
            }
        }
    }
}
