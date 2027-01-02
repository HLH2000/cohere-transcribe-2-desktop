import AVFoundation
import PhotosUI
import ReplayKit
import SwiftUI
import UIKit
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
    @State private var copiedLiveBanner = false
    @State private var copiedMediaBanner = false
    @State private var showLatencyDetails = false

    private var lang: IOSResolvedLanguage { prefs.resolvedUiLanguage }
    private var strings: IOSAppStrings { prefs.strings }
    private var needsMarianPack: Bool {
        prefs.autoTranslate && prefs.translatorBackend == .marianMt && hub.marianTranslator.installedPacks.isEmpty
    }

    private let accent = Color(red: 56/255, green: 189/255, blue: 248/255)
    private var cardBg: Color { Color(uiColor: .secondarySystemGroupedBackground) }
    private var innerSurfaceBg: Color { Color(uiColor: .tertiarySystemGroupedBackground) }
    private var anyAsrLoaded: Bool { hub.loadedEngine != nil || hub.senseVoiceEngine != nil }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if let banner = hub.memoryWarningBanner {
                    warningBanner(banner)
                }

                if !prefs.onboardingDismissed && !anyAsrLoaded {
                    quickStartCard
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
                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color.primary.opacity(0.10)))
            }
            .padding()
        }
        .background(Color(uiColor: .systemGroupedBackground))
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
            let albumLabel = strings.albumVideoLabel
            let errText = strings.cannotReadVideo
            Task {
                if let movie = try? await newItem.loadTransferable(type: PickedMovieFile.self) {
                    hub.transcribeMediaFile(url: movie.url, displayName: albumLabel)
                } else {
                    hub.mediaStatusText = errText
                }
            }
        }
        .onChange(of: selectedMode) { _, newMode in
            latencyTab = newMode
        }
        .onChange(of: prefs.noHistoryMode) { _, newVal in
            hub.liveState.noHistoryMode = newVal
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

    private var quickStartCard: some View {
        HStack(spacing: 8) {
            Image(systemName: "sparkles").foregroundColor(.orange)
            Text("請先至設定載入語音模型（Cohere / SenseVoice）與 MarianMT 語言包")
                .font(.caption2)
                .foregroundColor(.primary)
            Spacer(minLength: 4)
            Button(strings.quickStartGoSettings) {
                onGoToModels()
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.mini)
            Button {
                prefs.onboardingDismissed = true
            } label: {
                Image(systemName: "xmark")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(10)
        .background(Color.orange.opacity(0.12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color.orange.opacity(0.32)))
        .cornerRadius(12)
    }

    private var modelStatusCard: some View {
        HStack(spacing: 10) {
            Circle()
                .fill(anyAsrLoaded ? Color.green : (hub.isModelLoading ? Color.yellow : Color.red.opacity(0.8)))
                .frame(width: 10, height: 10)
            VStack(alignment: .leading, spacing: 2) {
                Text(
                    hub.loadedEngine != nil
                        ? (hub.loadedModelVariant?.displayName(in: lang) ?? strings.modelReady)
                        : (hub.senseVoiceEngine != nil ? "SenseVoice-Small INT8" : strings.speechModelMissing)
                )
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.primary)
                Text(hub.modelStatusMessage)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .lineLimit(2)
            }
            Spacer()
            if hub.isModelLoading {
                ProgressView()
            } else if !anyAsrLoaded {
                Button(prefs.selectedModelVariant.isDownloaded(customPath: prefs.customModelPath) ? strings.load : strings.download) {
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
        Picker(strings.inputModeLabel, selection: $selectedMode) {
            ForEach(InputMode.allCases) { mode in
                Text(mode.shortLabel(in: lang)).tag(mode)
            }
        }
        .pickerStyle(.segmented)
    }

    private var languageBarCard: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                Menu {
                    ForEach(CohereLanguage.allCases) { option in
                        Button(option.displayName(in: lang)) { prefs.sourceLanguage = option }
                    }
                } label: {
                    HStack {
                        Text(prefs.sourceLanguage.displayName(in: lang))
                            .lineLimit(1)
                        Image(systemName: "chevron.down").font(.caption2)
                    }
                    .font(.subheadline.weight(.medium))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(innerSurfaceBg)
                    .cornerRadius(10)
                }

                Button {
                    swapLanguageSelection()
                } label: {
                    Image(systemName: "arrow.left.arrow.right")
                        .foregroundColor(accent)
                        .font(.caption.bold())
                        .padding(8)
                        .background(innerSurfaceBg)
                        .clipShape(Circle())
                }
                .accessibilityLabel(strings.swapLanguages)

                Menu {
                    ForEach(TargetLanguage.allCases) { option in
                        Button(option.displayName(in: lang)) { prefs.targetLanguage = option }
                    }
                } label: {
                    HStack {
                        Text(prefs.targetLanguage.displayName(in: lang))
                            .lineLimit(1)
                        Image(systemName: "chevron.down").font(.caption2)
                    }
                    .font(.subheadline.weight(.medium))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(innerSurfaceBg)
                    .cornerRadius(10)
                }
            }

            HStack {
                Toggle(strings.autoTranslate, isOn: $prefs.autoTranslate)
                    .font(.caption)
                    .toggleStyle(.switch)
                Spacer()
                Picker(strings.modeLabel, selection: $prefs.transcriptMode) {
                    ForEach(TranscriptMode.allCases) { m in
                        Text(m.displayName(in: lang)).tag(m)
                    }
                }
                .pickerStyle(.menu)
                .font(.caption)
            }

            HStack {
                Toggle("無紀錄翻譯（不寫入紀錄頁）", isOn: $prefs.noHistoryMode)
                    .font(.caption)
                    .toggleStyle(.switch)
                if prefs.noHistoryMode {
                    Text("隱私中")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.orange.opacity(0.25))
                        .foregroundColor(.orange)
                        .cornerRadius(6)
                }
            }
        }
        .padding(12)
        .background(cardBg)
        .cornerRadius(14)
    }

    private func swapLanguageSelection() {
        let oldSource = prefs.sourceLanguage
        let oldTarget = prefs.targetLanguage
        if oldSource == .auto {
            prefs.sourceLanguage = oldTarget.toCohereLanguage()
            prefs.targetLanguage = (oldTarget == .en) ? .zhTW : .en
        } else {
            let newSource = oldTarget.toCohereLanguage()
            let newTarget: TargetLanguage
            switch oldSource {
            case .zh: newTarget = prefs.convertChineseToTraditional ? .zhTW : .zhCN
            case .en: newTarget = .en
            case .ja: newTarget = .ja
            case .ko: newTarget = .ko
            case .fr: newTarget = .fr
            case .de: newTarget = .de
            case .es: newTarget = .es
            case .it: newTarget = .it
            case .la: newTarget = .la
            case .pt: newTarget = .pt
            case .nl: newTarget = .nl
            case .pl: newTarget = .pl
            case .el: newTarget = .el
            case .vi: newTarget = .vi
            case .ar: newTarget = .ar
            case .auto: newTarget = .en
            }
            prefs.sourceLanguage = newSource
            prefs.targetLanguage = newTarget
        }
    }

    private var systemBroadcastCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label(strings.crossAppTitle, systemImage: "rectangle.inset.filled.and.person.filled")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.primary)
                Spacer()
                Circle()
                    .fill(hub.liveState.isBroadcastConnected ? Color.green : Color.gray)
                    .frame(width: 9, height: 9)
                Text(hub.liveState.isBroadcastConnected ? strings.broadcastStreaming : strings.broadcastWaiting)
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
                        hub.liveState.isRunning && hub.liveState.activeMode == .systemAudio ? strings.step1StopListen : strings.step1StartListen,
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
                            aspectPreset: prefs.pipAspectPreset,
                            historyLineCount: prefs.overlayHistoryLines
                        )
                        pipManager.startPiP()
                    }
                } label: {
                    Label(pipManager.isPiPActive ? strings.step2StopPiP : strings.step2StartPiP, systemImage: "pip")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
            }

            if let extBundleId = Self.resolvedBroadcastExtensionBundleId() {
                HStack(spacing: 12) {
                    BroadcastPickerRepresentable(preferredExtension: extBundleId)
                        .frame(width: 48, height: 48)
                        .background(innerSurfaceBg)
                        .cornerRadius(12)

                    VStack(alignment: .leading, spacing: 3) {
                        Text(strings.step3Title)
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.primary)
                        Text(strings.step3Body)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                }
            } else {
                Text(strings.singleAppNotice)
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
                    hub.liveState.isRunning && hub.liveState.activeMode == .microphone ? strings.stopMicLive : strings.startMicLive,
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

    private var mediaExportURL: URL? {
        guard !hub.mediaSegments.isEmpty || !hub.mediaResultOriginal.isEmpty || !hub.mediaResultTranslated.isEmpty else {
            return nil
        }
        let stem = hub.mediaSourceFileStem.isEmpty ? "cohere-subtitles" : hub.mediaSourceFileStem
        let segs: [TimedTranscriptSegment] = !hub.mediaSegments.isEmpty
            ? hub.mediaSegments
            : [
                TimedTranscriptSegment(
                    index: 1,
                    startMs: 0,
                    endMs: 5_000,
                    originalText: hub.mediaResultOriginal,
                    translatedText: hub.mediaResultTranslated
                )
            ]
        let content = SubtitleExporter.export(segments: segs, format: hub.mediaExportFormat, trackMode: hub.mediaExportTrack, title: stem)
        guard !content.isEmpty else { return nil }
        return IOSHistoryRepository.writeTempExportFile(
            content: content,
            filename: "\(stem).\(hub.mediaExportFormat.fileExtension)",
            format: hub.mediaExportFormat
        )
    }

    private var mediaTxtExportURL: URL? {
        guard !hub.mediaSegments.isEmpty || !hub.mediaResultOriginal.isEmpty || !hub.mediaResultTranslated.isEmpty else {
            return nil
        }
        let stem = hub.mediaSourceFileStem.isEmpty ? "cohere-subtitles" : hub.mediaSourceFileStem
        let segs: [TimedTranscriptSegment] = !hub.mediaSegments.isEmpty
            ? hub.mediaSegments
            : [
                TimedTranscriptSegment(
                    index: 1,
                    startMs: 0,
                    endMs: 5_000,
                    originalText: hub.mediaResultOriginal,
                    translatedText: hub.mediaResultTranslated
                )
            ]
        let content = SubtitleExporter.export(segments: segs, format: .txt, trackMode: hub.mediaExportTrack, title: stem)
        guard !content.isEmpty else { return nil }
        return IOSHistoryRepository.writeTempExportFile(content: content, filename: "\(stem).txt", format: .txt)
    }

    private var liveTxtExportURL: URL? {
        guard !hub.liveState.recentLines.isEmpty else { return nil }
        let ordered = Array(hub.liveState.recentLines.reversed())
        var segments: [TimedTranscriptSegment] = []
        var cursorMs: Int64 = 0
        for (idx, line) in ordered.enumerated() {
            let startMs = cursorMs
            let endMs = startMs + 2_000
            cursorMs = endMs + 100
            segments.append(
                TimedTranscriptSegment(
                    index: idx + 1,
                    startMs: startMs,
                    endMs: endMs,
                    originalText: line.originalText,
                    translatedText: line.translatedText
                )
            )
        }
        let content = SubtitleExporter.export(segments: segments, format: .txt, trackMode: .bilingual, title: "Cohere Live Subtitles")
        guard !content.isEmpty else { return nil }
        return IOSHistoryRepository.writeTempExportFile(content: content, filename: "cohere_live.txt", format: .txt)
    }

    private var mediaImportCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                PhotosPicker(selection: $selectedPhotoItem, matching: .videos) {
                    Label(strings.pickAlbumVideo, systemImage: "photo.on.rectangle")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .disabled(hub.isTranscribingMedia)

                Button {
                    showFileImporter = true
                } label: {
                    Label(strings.importMediaFile, systemImage: "folder")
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
                    Button(strings.cancel) { hub.cancelMediaTranscription() }
                        .font(.caption.bold())
                        .foregroundColor(.red)
                }
            } else if !hub.mediaStatusText.isEmpty {
                Text(hub.mediaStatusText).font(.caption).foregroundColor(.secondary)
            }

            if !hub.mediaSegments.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Text("匯出時間軸字幕（\(hub.mediaSegments.count) 段）")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.primary)
                    HStack(spacing: 8) {
                        Menu {
                            ForEach(SubtitleExportFormat.allCases) { fmt in
                                Button {
                                    hub.mediaExportFormat = fmt
                                } label: {
                                    if fmt == hub.mediaExportFormat {
                                        Label(fmt.displayNameZh, systemImage: "checkmark")
                                    } else {
                                        Text(fmt.displayNameZh)
                                    }
                                }
                            }
                        } label: {
                            Text(".\(hub.mediaExportFormat.fileExtension.uppercased()) ▾")
                                .font(.caption.bold())
                        }
                        .buttonStyle(.bordered)

                        Menu {
                            ForEach(SubtitleTrackMode.allCases) { tr in
                                Button {
                                    hub.mediaExportTrack = tr
                                } label: {
                                    if tr == hub.mediaExportTrack {
                                        Label(tr.displayNameZh, systemImage: "checkmark")
                                    } else {
                                        Text(tr.displayNameZh)
                                    }
                                }
                            }
                        } label: {
                            Text("\(hub.mediaExportTrack.displayNameZh) ▾")
                                .font(.caption.bold())
                        }
                        .buttonStyle(.bordered)

                        Spacer()

                        if let txtUrl = mediaTxtExportURL {
                            ShareLink(item: txtUrl) {
                                Label(".TXT", systemImage: "doc.text")
                                    .font(.caption.bold())
                            }
                            .buttonStyle(.bordered)
                        }

                        if let url = mediaExportURL {
                            ShareLink(item: url) {
                                Label("匯出", systemImage: "square.and.arrow.up")
                                    .font(.caption.bold())
                            }
                            .buttonStyle(.borderedProminent)
                        }
                    }

                    Divider()
                    ForEach(hub.mediaSegments.prefix(15)) { seg in
                        VStack(alignment: .leading, spacing: 2) {
                            Text("[\(SubtitleExporter.formatVttTime(seg.startMs)) → \(SubtitleExporter.formatVttTime(seg.endMs))]")
                                .font(.caption2)
                                .foregroundColor(accent)
                            if !seg.translatedText.isEmpty {
                                Text(seg.translatedText)
                                    .font(.caption.weight(.medium))
                                    .foregroundColor(.primary)
                            }
                            Text(seg.originalText)
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }
                    if hub.mediaSegments.count > 15 {
                        Text("… +\(hub.mediaSegments.count - 15)")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                }
                .padding(12)
                .background(innerSurfaceBg)
                .cornerRadius(10)
            }

            if !hub.mediaResultOriginal.isEmpty || !hub.mediaResultTranslated.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Spacer()
                        Button("清空畫面（不影響紀錄）") {
                            hub.clearLiveDisplayOnly()
                        }
                        .font(.caption2)
                        .foregroundColor(.red.opacity(0.85))
                        Button(copiedMediaBanner ? "✓ \(strings.copiedShort)" : strings.copyBilingual) {
                            let combined = hub.mediaResultTranslated.isEmpty
                                ? hub.mediaResultOriginal
                                : "\(hub.mediaResultOriginal)\n\(hub.mediaResultTranslated)"
                            UIPasteboard.general.string = combined
                            copiedMediaBanner = true
                            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                                copiedMediaBanner = false
                            }
                        }
                        .font(.caption2.bold())
                        .foregroundColor(copiedMediaBanner ? .green : accent)
                    }
                    Text(hub.mediaResultOriginal)
                        .font(.subheadline)
                        .foregroundColor(.primary)
                    if !hub.mediaResultTranslated.isEmpty {
                        Divider()
                        Text(hub.mediaResultTranslated)
                            .font(.body.weight(.semibold))
                            .foregroundColor(accent)
                    }
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(innerSurfaceBg)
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
                if hub.liveState.noHistoryMode {
                    Text("無紀錄")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.orange.opacity(0.25))
                        .foregroundColor(.orange)
                        .cornerRadius(6)
                }
                if !hub.liveState.stickyAutoLangCode.isEmpty {
                    Text("\(strings.lockPrefix)\(hub.liveState.stickyAutoLangCode)")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(accent.opacity(0.2))
                        .cornerRadius(6)
                }
                Text(hub.liveState.isVadSpeaking ? strings.vadSpeaking : strings.vadSilence)
                    .font(.caption2.bold())
                    .foregroundColor(hub.liveState.isVadSpeaking ? .green : .secondary)
            }

            ProgressView(value: Double(hub.liveState.audioLevel))
                .tint(hub.liveState.isVadSpeaking ? .green : accent)

            if hub.liveState.isRunning && !hub.liveState.autoVadStatus.isEmpty {
                Text(hub.liveState.autoVadStatus)
                    .font(.caption2)
                    .foregroundColor(.primary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(accent.opacity(0.18))
                    .cornerRadius(6)
            }

            if let err = hub.liveState.errorMessage, !err.isEmpty {
                Text(err).font(.caption).foregroundColor(.orange)
            }

            VStack(alignment: .leading, spacing: 4) {
                let hasInterim = !hub.liveState.interimOriginal.isEmpty || !hub.liveState.interimTranslated.isEmpty
                let prevOffset = hasInterim ? 0 : 1
                let histCount = max(0, min(2, prefs.overlayHistoryLines))
                let prevSlice: [LiveSubtitleLine] = hub.liveState.recentLines.count > prevOffset
                    ? Array(hub.liveState.recentLines.dropFirst(prevOffset).prefix(histCount).reversed())
                    : []

                ForEach(prevSlice) { prev in
                    let prevText = prev.translatedText.isEmpty ? prev.originalText : prev.translatedText
                    Text(prevText)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                        .lineLimit(1)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                let showOrig = !hub.liveState.interimOriginal.isEmpty ? hub.liveState.interimOriginal : hub.liveState.latestOriginal
                let showTrans = !hub.liveState.interimTranslated.isEmpty ? hub.liveState.interimTranslated : hub.liveState.latestTranslated
                Text(showOrig.isEmpty ? strings.waitingForSpeech : showOrig)
                    .font(.caption)
                    .foregroundColor(showOrig.isEmpty ? .secondary : .primary.opacity(0.85))
                    .lineLimit(2)
                if !showTrans.isEmpty {
                    Text(showTrans)
                        .font(.headline.weight(.semibold))
                        .foregroundColor(accent)
                        .lineLimit(2)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.easeOut(duration: 0.24), value: hub.liveState.recentLines.first?.id)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
            .background(innerSurfaceBg)
            .cornerRadius(10)

            if !hub.liveState.recentLines.isEmpty {
                Divider()
                HStack {
                    Spacer()
                    if let liveTxt = liveTxtExportURL {
                        ShareLink(item: liveTxt) {
                            Label("匯出 .TXT", systemImage: "doc.text")
                                .font(.caption2.bold())
                        }
                    }
                    Button(copiedLiveBanner ? "✓ \(strings.copiedShort)" : strings.copyBilingual) {
                        let text = hub.liveState.recentLines.prefix(10).reversed().map { line in
                            line.translatedText.isEmpty ? line.originalText : "\(line.originalText)\n\(line.translatedText)"
                        }.joined(separator: "\n\n")
                        UIPasteboard.general.string = text
                        copiedLiveBanner = true
                        DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                            copiedLiveBanner = false
                        }
                    }
                    .font(.caption2.bold())
                    .foregroundColor(copiedLiveBanner ? .green : accent)

                    Button("清空畫面（不影響紀錄）") {
                        hub.clearLiveDisplayOnly()
                    }
                    .font(.caption2)
                    .foregroundColor(.red.opacity(0.85))
                }
                ForEach(hub.liveState.recentLines.prefix(6)) { line in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(line.originalText)
                            .font(.caption)
                            .foregroundColor(.secondary)
                        if !line.translatedText.isEmpty {
                            Text(line.translatedText)
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(.primary)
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
        return DisclosureGroup(isExpanded: $showLatencyDetails) {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Picker(strings.statsModeLabel, selection: $latencyTab) {
                        ForEach(InputMode.allCases) { mode in
                            Text(mode.shortLabel(in: lang)).tag(mode)
                        }
                    }
                    .pickerStyle(.segmented)
                    Button(strings.reset) { hub.resetStats(for: latencyTab) }
                        .font(.caption2)
                        .foregroundColor(accent)
                }

                if let latest = stats.latest {
                    HStack(spacing: 8) {
                        metricPill(strings.metricTotal, LatencyFormatter.formatMs(latest.totalLatencyMs), avg: LatencyFormatter.formatMs(stats.avgTotalLatencyMs))
                        metricPill("TTFT", LatencyFormatter.formatMs(latest.firstTokenLatencyMs), avg: LatencyFormatter.formatMs(stats.avgFirstTokenLatencyMs))
                        metricPill("ASR", LatencyFormatter.formatMs(latest.asrLatencyMs), avg: LatencyFormatter.formatMs(stats.avgAsrLatencyMs))
                        metricPill(strings.metricTranslate, LatencyFormatter.formatMs(latest.translateLatencyMs), avg: LatencyFormatter.formatMs(stats.avgTranslateLatencyMs))
                    }
                    Text(strings.latencySummary(count: stats.sampleCount, latestRtf: LatencyFormatter.formatRtf(latest.rtf), avgRtf: LatencyFormatter.formatRtf(stats.avgRtf)))
                        .font(.caption2)
                        .foregroundColor(.secondary)
                } else {
                    Text(strings.noLatencySamples(latencyTab.displayName(in: lang)))
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
            .padding(.top, 8)
        } label: {
            HStack {
                Label(strings.latencyTitle, systemImage: "speedometer")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.primary)
                Spacer()
                if let latest = stats.latest {
                    Text("\(LatencyFormatter.formatMs(latest.totalLatencyMs)) • RTF \(LatencyFormatter.formatRtf(latest.rtf))")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }
        }
        .padding(14)
        .background(cardBg)
        .cornerRadius(14)
    }

    private func metricPill(_ title: String, _ latest: String, avg: String) -> some View {
        VStack(spacing: 2) {
            Text(title).font(.caption2).foregroundColor(.secondary)
            Text(latest).font(.caption.weight(.bold)).foregroundColor(.primary)
            Text("\(strings.metricAvgPrefix)\(avg)").font(.system(size: 10)).foregroundColor(accent)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(innerSurfaceBg)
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
