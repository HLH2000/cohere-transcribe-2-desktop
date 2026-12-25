import AVFoundation
import PhotosUI
import ReplayKit
import SwiftUI
import UniformTypeIdentifiers

struct LiveTranscribeView: View {
    @ObservedObject var hub: IOSEngineHub
    @ObservedObject var prefs: IOSPreferences
    @ObservedObject var pipManager: PiPSubtitleManager
    let onGoToModels: () -> Void

    @State private var selectedMode: InputMode = .systemAudio
    @State private var latencyTab: InputMode = .systemAudio
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var showFileImporter = false

    private let accent = Color(red: 56/255, green: 189/255, blue: 248/255)
    private let cardBg = Color(red: 15/255, green: 23/255, blue: 42/255)

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if let banner = hub.memoryWarningBanner {
                    warningBanner(banner)
                }

                modelStatusCard
                modePicker
                languageBarCard

                switch selectedMode {
                case .systemAudio:
                    systemBroadcastCard
                    liveSubtitleCard
                case .microphone:
                    micControlCard
                    liveSubtitleCard
                case .mediaFile:
                    mediaImportCard
                }

                latencyCard

                // Embedded PiP layer host so AVPictureInPictureController stays attached to window
                PiPDisplayLayerHost(layer: pipManager.displayLayer)
                    .frame(maxWidth: .infinity)
                    .frame(height: 42)
                    .cornerRadius(8)
                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color.white.opacity(0.08)))
            }
            .padding()
        }
        .background(Color(red: 2/255, green: 6/255, blue: 23/255))
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.audio, .movie, .mpeg4Movie, .quickTimeMovie, .wav, .mp3],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                hub.transcribeMediaFile(url: url, displayName: url.lastPathComponent)
            }
        }
        .onChange(of: selectedPhotoItem) { _, newItem in
            guard let newItem else { return }
            Task {
                if let movie = try? await newItem.loadTransferable(type: PickedMovieFile.self) {
                    hub.transcribeMediaFile(url: movie.url, displayName: "相簿影片")
                } else {
                    hub.mediaStatusText = "無法讀取所選影片，請改用「檔案」App 匯入"
                }
            }
        }
        .onChange(of: selectedMode) { _, newMode in
            latencyTab = newMode
        }
    }

    private func warningBanner(_ text: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill").foregroundColor(.orange)
            Text(text).font(.caption).foregroundColor(.orange)
            Spacer()
        }
        .padding(12)
        .background(Color.orange.opacity(0.14))
        .cornerRadius(12)
    }

    private var modelStatusCard: some View {
        HStack(spacing: 10) {
            Circle()
                .fill(hub.loadedEngine != nil ? Color.green : (hub.isModelLoading ? Color.yellow : Color.red.opacity(0.8)))
                .frame(width: 10, height: 10)
            VStack(alignment: .leading, spacing: 2) {
                Text(hub.loadedEngine != nil ? (hub.loadedModelVariant?.displayNameZh ?? "模型已就緒") : "尚未載入語音模型")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.white)
                Text(hub.modelStatusMessage)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .lineLimit(2)
            }
            Spacer()
            if hub.isModelLoading {
                ProgressView()
            } else if hub.loadedEngine == nil {
                Button(prefs.selectedModelVariant.isDownloaded(customPath: prefs.customModelPath) ? "載入" : "下載") {
                    if prefs.selectedModelVariant.isDownloaded(customPath: prefs.customModelPath) {
                        hub.loadSelectedModel()
                    } else {
                        onGoToModels()
                    }
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.small)
            }
        }
        .padding(12)
        .background(cardBg)
        .cornerRadius(14)
    }

    private var modePicker: some View {
        Picker("輸入模式", selection: $selectedMode) {
            ForEach(InputMode.allCases) { mode in
                Text(mode.shortLabelZh).tag(mode)
            }
        }
        .pickerStyle(.segmented)
    }

    private var languageBarCard: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                Menu {
                    ForEach(CohereLanguage.allCases) { lang in
                        Button(lang.displayNameZh) { prefs.sourceLanguage = lang }
                    }
                } label: {
                    HStack {
                        Text(prefs.sourceLanguage.displayNameZh)
                            .lineLimit(1)
                        Image(systemName: "chevron.down").font(.caption2)
                    }
                    .font(.subheadline.weight(.medium))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(Color.white.opacity(0.07))
                    .cornerRadius(10)
                }

                Image(systemName: "arrow.right").foregroundColor(accent).font(.caption.bold())

                Menu {
                    ForEach(TargetLanguage.allCases) { lang in
                        Button(lang.displayNameZh) { prefs.targetLanguage = lang }
                    }
                } label: {
                    HStack {
                        Text(prefs.targetLanguage.displayNameZh)
                            .lineLimit(1)
                        Image(systemName: "chevron.down").font(.caption2)
                    }
                    .font(.subheadline.weight(.medium))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(Color.white.opacity(0.07))
                    .cornerRadius(10)
                }
            }

            HStack {
                Toggle("自動翻譯", isOn: $prefs.autoTranslate)
                    .font(.caption)
                    .toggleStyle(.switch)
                Spacer()
                Picker("模式", selection: $prefs.transcriptMode) {
                    ForEach(TranscriptMode.allCases) { m in
                        Text(m.displayNameZh).tag(m)
                    }
                }
                .pickerStyle(.menu)
                .font(.caption)
            }
        }
        .padding(12)
        .background(cardBg)
        .cornerRadius(14)
    }

    private var systemBroadcastCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("跨 App 螢幕廣播 + 子母畫面字幕", systemImage: "rectangle.inset.filled.and.person.filled")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.white)
                Spacer()
                Circle()
                    .fill(hub.liveState.isBroadcastConnected ? Color.green : Color.gray)
                    .frame(width: 9, height: 9)
                Text(hub.liveState.isBroadcastConnected ? "音訊串流中" : "等待廣播")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }

            HStack(spacing: 12) {
                Button {
                    if hub.liveState.isRunning && hub.liveState.activeMode == .systemAudio {
                        hub.liveController.stop()
                    } else {
                        hub.liveController.start(mode: .systemAudio)
                    }
                } label: {
                    Label(
                        hub.liveState.isRunning && hub.liveState.activeMode == .systemAudio ? "停止監聽" : "1. 啟動監聽",
                        systemImage: hub.liveState.isRunning && hub.liveState.activeMode == .systemAudio ? "stop.fill" : "ear.badge.waveform"
                    )
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .tint(hub.liveState.isRunning && hub.liveState.activeMode == .systemAudio ? .red : accent)

                Button {
                    if pipManager.isPiPActive {
                        pipManager.stopPiP()
                    } else {
                        pipManager.applyAppearance(
                            showOriginal: prefs.pipShowOriginal,
                            fontSize: prefs.pipFontSize,
                            aspectPreset: prefs.pipAspectPreset
                        )
                        pipManager.startPiP()
                    }
                } label: {
                    Label(pipManager.isPiPActive ? "關閉 PiP" : "2. PiP 懸浮字幕", systemImage: "pip")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
            }

            if let extBundleId = Self.resolvedBroadcastExtensionBundleId() {
                HStack(spacing: 12) {
                    BroadcastPickerRepresentable(preferredExtension: extBundleId)
                        .frame(width: 48, height: 48)
                        .background(Color.white.opacity(0.08))
                        .cornerRadius(12)

                    VStack(alignment: .leading, spacing: 3) {
                        Text("3. 點擊左側圓形圖示開始「螢幕廣播」")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.white)
                        Text("選擇「Cohere 2.0 音訊廣播」即可即時擷取其他 App 音訊（DRM 影音／通話受系統保護時請改用麥克風模式；iPad 建議搭配 Split View）。")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                }
            } else {
                Text("目前為單包相容版（不含螢幕廣播延伸模組）：可直接使用「麥克風即時」或「影片／音檔」模式，或改以支援 App Extension 的憑證安裝完整版 IPA。")
                    .font(.caption2)
                    .foregroundColor(.orange)
            }
            if !pipManager.statusMessage.isEmpty {
                Text(pipManager.statusMessage)
                    .font(.caption2)
                    .foregroundColor(accent)
            }
        }
        .padding(14)
        .background(cardBg)
        .cornerRadius(14)
    }

    private var micControlCard: some View {
        HStack(spacing: 12) {
            Button {
                if hub.liveState.isRunning && hub.liveState.activeMode == .microphone {
                    hub.liveController.stop()
                } else {
                    hub.liveController.start(mode: .microphone)
                }
            } label: {
                Label(
                    hub.liveState.isRunning && hub.liveState.activeMode == .microphone ? "停止麥克風" : "開始麥克風即時字幕",
                    systemImage: hub.liveState.isRunning && hub.liveState.activeMode == .microphone ? "stop.fill" : "mic.fill"
                )
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .tint(hub.liveState.isRunning && hub.liveState.activeMode == .microphone ? .red : accent)

            if hub.liveState.isRunning && hub.liveState.activeMode == .microphone {
                Button {
                    hub.liveController.togglePause()
                } label: {
                    Image(systemName: hub.liveState.isPaused ? "play.fill" : "pause.fill")
                }
                .buttonStyle(.bordered)
            }
        }
        .padding(14)
        .background(cardBg)
        .cornerRadius(14)
    }

    private var mediaImportCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                PhotosPicker(selection: $selectedPhotoItem, matching: .videos) {
                    Label("選取相簿影片", systemImage: "photo.on.rectangle")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .disabled(hub.isTranscribingMedia)

                Button {
                    showFileImporter = true
                } label: {
                    Label("匯入檔案", systemImage: "folder")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .disabled(hub.isTranscribingMedia)
            }

            if hub.isTranscribingMedia {
                ProgressView(value: hub.mediaProgress)
                    .tint(accent)
                HStack {
                    Text(hub.mediaStatusText).font(.caption).foregroundColor(.secondary)
                    Spacer()
                    Button("取消") { hub.cancelMediaTranscription() }
                        .font(.caption.bold())
                        .foregroundColor(.red)
                }
            } else if !hub.mediaStatusText.isEmpty {
                Text(hub.mediaStatusText).font(.caption).foregroundColor(.secondary)
            }

            if !hub.mediaResultOriginal.isEmpty || !hub.mediaResultTranslated.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Text(hub.mediaResultOriginal)
                        .font(.subheadline)
                        .foregroundColor(.white.opacity(0.88))
                    if !hub.mediaResultTranslated.isEmpty {
                        Divider().background(Color.white.opacity(0.12))
                        Text(hub.mediaResultTranslated)
                            .font(.body.weight(.semibold))
                            .foregroundColor(accent)
                    }
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.black.opacity(0.35))
                .cornerRadius(10)
            }
        }
        .padding(14)
        .background(cardBg)
        .cornerRadius(14)
    }

    private var liveSubtitleCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(hub.liveState.statusText)
                    .font(.caption)
                    .foregroundColor(.secondary)
                Spacer()
                if !hub.liveState.stickyAutoLangCode.isEmpty {
                    Text("鎖定：\(hub.liveState.stickyAutoLangCode)")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(accent.opacity(0.2))
                        .cornerRadius(6)
                }
                Text(hub.liveState.isVadSpeaking ? "人聲中" : "靜音")
                    .font(.caption2.bold())
                    .foregroundColor(hub.liveState.isVadSpeaking ? .green : .secondary)
            }

            ProgressView(value: Double(hub.liveState.audioLevel))
                .tint(hub.liveState.isVadSpeaking ? .green : accent)

            if let err = hub.liveState.errorMessage, !err.isEmpty {
                Text(err).font(.caption).foregroundColor(.orange)
            }

            VStack(alignment: .leading, spacing: 4) {
                let showOrig = !hub.liveState.interimOriginal.isEmpty ? hub.liveState.interimOriginal : hub.liveState.latestOriginal
                let showTrans = !hub.liveState.interimTranslated.isEmpty ? hub.liveState.interimTranslated : hub.liveState.latestTranslated
                Text(showOrig.isEmpty ? "等待語音辨識中..." : showOrig)
                    .font(.caption)
                    .foregroundColor(showOrig.isEmpty ? .secondary : .white.opacity(0.85))
                    .lineLimit(2)
                if !showTrans.isEmpty {
                    Text(showTrans)
                        .font(.headline.weight(.semibold))
                        .foregroundColor(accent)
                        .lineLimit(2)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
            .background(Color.black.opacity(0.4))
            .cornerRadius(10)

            if !hub.liveState.recentLines.isEmpty {
                Divider().background(Color.white.opacity(0.1))
                ForEach(hub.liveState.recentLines.prefix(6)) { line in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(line.originalText)
                            .font(.caption)
                            .foregroundColor(.white.opacity(0.75))
                        if !line.translatedText.isEmpty {
                            Text(line.translatedText)
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(.white)
                        }
                        Text("\(LatencyFormatter.formatMs(line.latencyMs)) • RTF \(LatencyFormatter.formatRtf(line.rtf)) • \(line.reason)")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                    .padding(.vertical, 4)
                }
            }
        }
        .padding(14)
        .background(cardBg)
        .cornerRadius(14)
    }

    private var latencyCard: some View {
        let stats = hub.statsByMode[latencyTab] ?? ModeLatencyStats(mode: latencyTab)
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("三模式獨立延遲統計", systemImage: "speedometer")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.white)
                Spacer()
                Button("重置") { hub.resetStats(for: latencyTab) }
                    .font(.caption2)
                    .foregroundColor(accent)
            }

            Picker("統計模式", selection: $latencyTab) {
                ForEach(InputMode.allCases) { mode in
                    Text(mode.shortLabelZh).tag(mode)
                }
            }
            .pickerStyle(.segmented)

            if let latest = stats.latest {
                HStack(spacing: 8) {
                    metricPill("總延遲", LatencyFormatter.formatMs(latest.totalLatencyMs), avg: LatencyFormatter.formatMs(stats.avgTotalLatencyMs))
                    metricPill("TTFT", LatencyFormatter.formatMs(latest.firstTokenLatencyMs), avg: LatencyFormatter.formatMs(stats.avgFirstTokenLatencyMs))
                    metricPill("ASR", LatencyFormatter.formatMs(latest.asrLatencyMs), avg: LatencyFormatter.formatMs(stats.avgAsrLatencyMs))
                    metricPill("翻譯", LatencyFormatter.formatMs(latest.translateLatencyMs), avg: LatencyFormatter.formatMs(stats.avgTranslateLatencyMs))
                }
                Text("樣本 \(stats.sampleCount) 筆 • 最新 RTF \(LatencyFormatter.formatRtf(latest.rtf)) • 平均 RTF \(LatencyFormatter.formatRtf(stats.avgRtf))")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            } else {
                Text("尚無「\(latencyTab.displayNameZh)」的延遲紀錄")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
        }
        .padding(14)
        .background(cardBg)
        .cornerRadius(14)
    }

    private func metricPill(_ title: String, _ latest: String, avg: String) -> some View {
        VStack(spacing: 2) {
            Text(title).font(.caption2).foregroundColor(.secondary)
            Text(latest).font(.caption.weight(.bold)).foregroundColor(.white)
            Text("均 \(avg)").font(.system(size: 10)).foregroundColor(accent)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(Color.white.opacity(0.05))
        .cornerRadius(8)
    }

    private static func resolvedBroadcastExtensionBundleId() -> String? {
        guard let plugInsURL = Bundle.main.builtInPlugInsURL,
              let entries = try? FileManager.default.contentsOfDirectory(
                  at: plugInsURL,
                  includingPropertiesForKeys: nil,
                  options: [.skipsHiddenFiles]
              ) else {
            return nil
        }
        for url in entries where url.pathExtension == "appex" {
            guard let extBundle = Bundle(url: url),
                  let extId = extBundle.bundleIdentifier, !extId.isEmpty else {
                continue
            }
            let nsExt = extBundle.object(forInfoDictionaryKey: "NSExtension") as? [String: Any]
            let pointId = nsExt?["NSExtensionPointIdentifier"] as? String
            if pointId == "com.apple.broadcast-services-upload" || url.lastPathComponent.contains("Broadcast") {
                return extId
            }
        }
        return nil
    }
}

private struct BroadcastPickerRepresentable: UIViewRepresentable {
    let preferredExtension: String

    func makeUIView(context: Context) -> RPSystemBroadcastPickerView {
        let picker = RPSystemBroadcastPickerView(frame: CGRect(x: 0, y: 0, width: 48, height: 48))
        picker.preferredExtension = preferredExtension
        picker.showsMicrophoneButton = false
        for subview in picker.subviews {
            if let btn = subview as? UIButton {
                btn.imageView?.tintColor = UIColor(red: 56/255, green: 189/255, blue: 248/255, alpha: 1.0)
            }
        }
        return picker
    }

    func updateUIView(_ uiView: RPSystemBroadcastPickerView, context: Context) {
        uiView.preferredExtension = preferredExtension
    }
}

private struct PiPDisplayLayerHost: UIViewRepresentable {
    let layer: AVSampleBufferDisplayLayer

    func makeUIView(context: Context) -> PiPHostView {
        let view = PiPHostView()
        view.displayLayer = layer
        return view
    }

    func updateUIView(_ uiView: PiPHostView, context: Context) {
        uiView.displayLayer = layer
        uiView.setNeedsLayout()
    }

    final class PiPHostView: UIView {
        var displayLayer: AVSampleBufferDisplayLayer? {
            didSet {
                if oldValue !== displayLayer {
                    oldValue?.removeFromSuperlayer()
                    if let displayLayer {
                        layer.addSublayer(displayLayer)
                    }
                    setNeedsLayout()
                }
            }
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            displayLayer?.frame = bounds
        }
    }
}

private struct PickedMovieFile: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(contentType: .movie) { movie in
            SentTransferredFile(movie.url)
        } importing: { received in
            let dst = FileManager.default.temporaryDirectory.appendingPathComponent("cohere_pick_\(UUID().uuidString).mov")
            if FileManager.default.fileExists(atPath: dst.path) {
                try? FileManager.default.removeItem(at: dst)
            }
            try FileManager.default.copyItem(at: received.file, to: dst)
            return Self(url: dst)
        }
    }
}
