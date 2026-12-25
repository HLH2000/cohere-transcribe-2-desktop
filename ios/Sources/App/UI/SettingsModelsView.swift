import SwiftUI
import UniformTypeIdentifiers

struct SettingsModelsView: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    @ObservedObject var downloadManager: IOSModelDownloadManager
    @State private var showCustomModelPicker = false

    private let accent = Color(red: 56/255, green: 189/255, blue: 248/255)

    var body: some View {
        Form {
            Section("裝置記憶體與建議") {
                let ramGB = IOSModelVariant.physicalMemoryGB
                HStack {
                    Image(systemName: IOSModelVariant.isFullModelMemoryRecommended ? "checkmark.shield.fill" : "memorychip")
                        .foregroundColor(IOSModelVariant.isFullModelMemoryRecommended ? .green : accent)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(String(format: "偵測到實體記憶體：%.1f GB", ramGB))
                            .font(.subheadline.weight(.semibold))
                        Text(IOSModelVariant.isFullModelMemoryRecommended
                             ? "記憶體充裕，可依需求嘗試 Full 2.1B 或預設 Nano 450M。"
                             : "建議使用 Nano 450M INT8，避免 iOS 背景記憶體限制（Jetsam）閃退。")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
            }

            Section("Cohere Transcribe 2.0 模型") {
                ForEach(IOSModelVariant.allCases) { variant in
                    modelRow(variant)
                }

                if let active = downloadManager.activeDownload {
                    VStack(alignment: .leading, spacing: 6) {
                        ProgressView(value: active.fraction).tint(accent)
                        HStack {
                            Text(active.statusText).font(.caption2).foregroundColor(.secondary)
                            Spacer()
                            Button("取消下載", role: .destructive) { downloadManager.cancel() }
                                .font(.caption2.bold())
                        }
                    }
                }
                if let err = downloadManager.lastError {
                    Text(err).font(.caption).foregroundColor(.red)
                }
            }

            Section("推論引擎與硬體加速") {
                Picker("Execution Provider", selection: $prefs.executionProvider) {
                    ForEach(IOSExecutionProvider.allCases) { ep in
                        Text(ep.displayNameZh).tag(ep)
                    }
                }
                Text(prefs.executionProvider.descriptionZh)
                    .font(.caption2)
                    .foregroundColor(.secondary)

                Stepper("CPU 執行緒數：\(prefs.numThreads)", value: $prefs.numThreads, in: 1...8)
                Toggle("允許 CPU Spin-Wait（低延遲但較耗電）", isOn: $prefs.cpuAllowSpinning)

                if hub.loadedEngine != nil {
                    Button("套用設定並重新載入模型") { hub.loadSelectedModel() }
                    Button("卸載模型釋放記憶體", role: .destructive) { hub.unloadModel() }
                }
            }

            Section("翻譯後端與繁體中文") {
                Picker("翻譯引擎", selection: $prefs.translatorBackend) {
                    ForEach(IOSTranslatorBackend.allCases) { backend in
                        Text(backend.displayNameZh).tag(backend)
                    }
                }
                Toggle("中文輸出轉為台灣繁體（OpenCC）", isOn: $prefs.convertChineseToTraditional)

                if prefs.translatorBackend == .customApi {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("⚠ 效能與運算資源提醒：Qwen3.5 LLM 翻譯準確度與自然度最高，但非常吃伺服器／電腦算力與電力；日常極速即時字幕優先推薦 MarianMT 離線翻譯。")
                            .font(.caption2)
                            .foregroundColor(.orange)
                        HStack(spacing: 8) {
                            Button("Qwen3.5 0.8B") {
                                prefs.apiModel = "qwen3.5:0.8b"
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            Button("Qwen3.5 2B（高精度）") {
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
                    TextField("Model 名稱（建議 qwen3.5:0.8b 或 qwen3.5:2b）", text: $prefs.apiModel)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("API Key（本機 Ollama 可留空）", text: $prefs.apiKey)
                }
            }

            IOSMarianPacksSection(marian: hub.marianTranslator, accent: accent)

            Section("子母畫面（PiP）懸浮字幕外觀") {
                Toggle("同時顯示原文", isOn: $prefs.pipShowOriginal)
                VStack(alignment: .leading) {
                    Text("字幕字體大小：\(Int(prefs.pipFontSize)) pt").font(.caption)
                    Slider(value: $prefs.pipFontSize, in: 14...30, step: 1)
                }
            }

            Section("即時字幕速度與 Silero VAD v5") {
                HStack(spacing: 8) {
                    Button("極速即時") {
                        prefs.vadThreshold = 0.42
                        prefs.vadHangoverMs = 240
                        prefs.vadHardSplitMs = 3_200
                        prefs.liveInterimEnabled = true
                    }.buttonStyle(.bordered)
                    Button("平衡推薦") {
                        prefs.vadThreshold = 0.45
                        prefs.vadHangoverMs = 300
                        prefs.vadHardSplitMs = 3_800
                        prefs.liveInterimEnabled = true
                    }.buttonStyle(.borderedProminent)
                    Button("完整長句") {
                        prefs.vadThreshold = 0.50
                        prefs.vadHangoverMs = 550
                        prefs.vadHardSplitMs = 6_000
                        prefs.liveInterimEnabled = false
                    }.buttonStyle(.bordered)
                }

                VStack(alignment: .leading) {
                    Text(String(format: "VAD 觸發門檻：%.2f", prefs.vadThreshold)).font(.caption)
                    Slider(value: $prefs.vadThreshold, in: 0.25...0.75, step: 0.01)
                }
                Stepper("停頓切句等待：\(prefs.vadHangoverMs) ms", value: $prefs.vadHangoverMs, in: 180...1000, step: 20)
                Stepper("強制切句上限：\(prefs.vadHardSplitMs) ms", value: $prefs.vadHardSplitMs, in: 2500...9000, step: 200)
                Toggle("啟用句中即時預覽（Interim）", isOn: $prefs.liveInterimEnabled)
            }

            Section(header: Text("進階防重寫／過濾選項（預設全部關閉以維持最低延遲）")) {
                Toggle("鎖定自動偵測語言（Sticky Auto-Lang）", isOn: $prefs.enableStickyAutoLanguage)
                Toggle("解碼重複迴圈防護（Repetition Guard）", isOn: $prefs.enableRepetitionGuard)
                Toggle("純標點雜訊清理（Transcript Sanitizer）", isOn: $prefs.enableTranscriptSanitizer)
                Toggle("嚴格 VAD 雜訊過濾（Strict VAD Filter）", isOn: $prefs.enableStrictVadFilter)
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
                    Text(variant.displayNameZh)
                        .font(.subheadline.weight(.semibold))
                    Text(variant.subtitleZh)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Spacer()
                if isSelected && hub.loadedModelVariant == variant {
                    Text("使用中")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.green.opacity(0.25))
                        .cornerRadius(6)
                }
            }

            HStack(spacing: 10) {
                if variant == .customLocal {
                    Button("選擇模型資料夾") { showCustomModelPicker = true }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                } else if downloaded {
                    Button(hub.loadedModelVariant == variant ? "重新載入" : "載入模型") {
                        prefs.selectedModelVariant = variant
                        hub.loadSelectedModel()
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)

                    Button("刪除檔案", role: .destructive) {
                        if hub.loadedModelVariant == variant {
                            hub.unloadModel()
                        }
                        try? FileManager.default.removeItem(at: variant.directoryURL())
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                } else {
                    Button("下載（\(LatencyFormatter.formatBytes(variant.totalApproxBytes))）") {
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

private struct IOSMarianPacksSection: View {
    @ObservedObject var marian: IOSMarianOnnxTranslator
    let accent: Color

    var body: some View {
        Section("MarianMT 極速離線翻譯（主力推薦 • 6 層 INT8 ONNX）") {
            if let activePack = marian.activeDownloadPack {
                VStack(alignment: .leading, spacing: 6) {
                    ProgressView(value: marian.downloadFraction).tint(accent)
                    HStack {
                        Text(marian.downloadStatusText).font(.caption2).foregroundColor(.secondary)
                        Spacer()
                        Button("取消下載", role: .destructive) { marian.cancelDownload() }
                            .font(.caption2.bold())
                    }
                    Text("下載中：\(activePack.displayNameZh)")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }
            if let err = marian.lastError {
                Text(err).font(.caption).foregroundColor(.red)
            }

            ForEach(IOSMarianModelPack.allCases) { pack in
                let installed = marian.installedPacks.contains(pack)
                HStack(alignment: .center, spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(pack.displayNameZh)
                            .font(.subheadline.weight(.semibold))
                        Text(installed ? "● 已就緒 • \(pack.subtitleZh)" : pack.subtitleZh)
                            .font(.caption2)
                            .foregroundColor(installed ? .green : .secondary)
                    }
                    Spacer()
                    if installed {
                        Button("移除", role: .destructive) {
                            marian.deletePack(pack)
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    } else {
                        Button("下載") {
                            marian.downloadPack(pack)
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)
                        .disabled(marian.activeDownloadPack != nil)
                    }
                }
                .padding(.vertical, 2)
            }
        }
    }
}
