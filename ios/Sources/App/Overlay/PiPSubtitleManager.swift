import AVFoundation
import AVKit
import CoreGraphics
import CoreMedia
import CoreVideo
import Foundation
import UIKit

/// Renders sleek wide, low-height bilingual caption frames (default `1280x136`, ~9.4:1)
/// for Picture-in-Picture floating subtitles on iPadOS & iOS.
public enum PiPSubtitleRenderer {
    public static let defaultWidth = PiPSubtitleAspectPreset.slimWide.pixelWidth
    public static let defaultHeight = PiPSubtitleAspectPreset.slimWide.pixelHeight

    public static func renderPixelBuffer(
        original: String,
        translated: String,
        status: String,
        showOriginal: Bool,
        fontSize: CGFloat,
        aspectPreset: PiPSubtitleAspectPreset = .slimWide,
        emptyPlaceholder: String = "等待語音輸入中...",
        previousLines: [String] = [],
        historyLineCount: Int = 1,
        slideOffset: CGFloat = 0,
        autoTranslate: Bool = true
    ) -> CVPixelBuffer? {
        let width = aspectPreset.pixelWidth
        let height = aspectPreset.pixelHeight

        var pixelBuffer: CVPixelBuffer?
        let attrs: [String: Any] = [
            kCVPixelBufferCGImageCompatibilityKey as String: true,
            kCVPixelBufferCGBitmapContextCompatibilityKey as String: true,
            kCVPixelBufferIOSurfacePropertiesKey as String: [:]
        ]
        let statusCode = CVPixelBufferCreate(
            kCFAllocatorDefault,
            width,
            height,
            kCVPixelFormatType_32BGRA,
            attrs as CFDictionary,
            &pixelBuffer
        )
        guard statusCode == kCVReturnSuccess, let pb = pixelBuffer else { return nil }

        CVPixelBufferLockBaseAddress(pb, [])
        defer { CVPixelBufferUnlockBaseAddress(pb, []) }

        guard let base = CVPixelBufferGetBaseAddress(pb) else { return nil }
        let bytesPerRow = CVPixelBufferGetBytesPerRow(pb)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        guard let ctx = CGContext(
            data: base,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: bytesPerRow,
            space: colorSpace,
            bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) else { return nil }

        UIGraphicsPushContext(ctx)
        defer { UIGraphicsPopContext() }

        // Flip UIKit coordinates to top-left origin inside CoreGraphics context
        ctx.translateBy(x: 0, y: CGFloat(height))
        ctx.scaleBy(x: 1, y: -1)

        let bounds = CGRect(x: 0, y: 0, width: width, height: height)
        UIColor(red: 11/255, green: 17/255, blue: 32/255, alpha: 0.96).setFill()
        UIRectFill(bounds)

        // Slim cyan accent top bar
        let accentH: CGFloat = aspectPreset == .ultraSlim ? 2.5 : 3.0
        UIColor(red: 56/255, green: 189/255, blue: 248/255, alpha: 0.85).setFill()
        UIRectFill(CGRect(x: 0, y: 0, width: CGFloat(width), height: accentH))

        let padX: CGFloat = 24
        let contentW = CGFloat(width) - padX * 2
        let origTrimmed = original.trimmingCharacters(in: .whitespacesAndNewlines)
        let transTrimmed = translated.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveShowOriginal = showOriginal && autoTranslate
        let hasOrigLine = effectiveShowOriginal && !origTrimmed.isEmpty && origTrimmed != transTrimmed

        let visibleHistoryCount = max(0, min(2, historyLineCount))
        let historyTexts = Array(
            previousLines
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
                .prefix(visibleHistoryCount)
        )
        // Render oldest first (top -> bottom)
        let orderedHistory = Array(historyTexts.reversed())

        let statusText = status.isEmpty ? "Cohere 2.0" : status
        let statusPara = NSMutableParagraphStyle()
        statusPara.alignment = .right
        statusPara.lineBreakMode = .byTruncatingTail

        if aspectPreset != .ultraSlim {
            let statusAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 12, weight: .semibold),
                .foregroundColor: UIColor(red: 125/255, green: 211/255, blue: 252/255, alpha: 0.88),
                .paragraphStyle: statusPara
            ]
            (statusText as NSString).draw(
                in: CGRect(x: CGFloat(width) - 260 - padX, y: 5, width: 260, height: 16),
                withAttributes: statusAttrs
            )
        }

        let para = NSMutableParagraphStyle()
        para.lineBreakMode = .byTruncatingHead
        para.alignment = .left

        let historyPara = NSMutableParagraphStyle()
        historyPara.lineBreakMode = .byTruncatingTail
        historyPara.alignment = .left

        // Clip text rendering strictly beneath the accent bar so slideOffset never bleeds over chrome
        ctx.saveGState()
        ctx.clip(to: CGRect(x: 0, y: accentH + 2, width: CGFloat(width), height: CGFloat(height) - accentH - 4))

        let topPad: CGFloat
        if aspectPreset == .ultraSlim {
            topPad = 6
        } else if orderedHistory.isEmpty && !hasOrigLine {
            topPad = 16
        } else {
            topPad = 20
        }
        let bottomPad: CGFloat = 6
        let usableH = CGFloat(height) - topPad - bottomPad

        let mainText = (autoTranslate && !transTrimmed.isEmpty)
            ? transTrimmed
            : (!origTrimmed.isEmpty ? origTrimmed : emptyPlaceholder)
        let mainColor: UIColor = ((autoTranslate && !transTrimmed.isEmpty) || !origTrimmed.isEmpty)
            ? .white
            : UIColor(red: 148/255, green: 163/255, blue: 184/255, alpha: 0.85)

        if orderedHistory.isEmpty {
            // Compact vertically centered stack to eliminate dead space when history/original are off
            let origFontSize: CGFloat = min(aspectPreset == .ultraSlim ? 20 : 26, max(13, fontSize * 0.92))
            let origFont = UIFont.systemFont(ofSize: origFontSize, weight: .regular)
            let origLineH: CGFloat = hasOrigLine ? ceil(origFont.lineHeight) : 0
            let gap: CGFloat = hasOrigLine ? 4 : 0

            let mainFontCap: CGFloat
            switch aspectPreset {
            case .ultraSlim: mainFontCap = hasOrigLine ? 34 : 42
            case .slimWide: mainFontCap = hasOrigLine ? 40 : 48
            case .standard: mainFontCap = hasOrigLine ? 42 : 50
            }
            let maxMainH = max(24, usableH - origLineH - gap)
            let mainFontSize = min(mainFontCap, min(maxMainH - 4, max(18, fontSize * (hasOrigLine ? 1.38 : 1.62))))
            let mainFont = UIFont.systemFont(ofSize: mainFontSize, weight: .semibold)
            let mainLineH = min(maxMainH, ceil(mainFont.lineHeight))

            let stackH = origLineH + gap + mainLineH
            var cursorY = topPad + max(0, (usableH - stackH) * 0.5) + slideOffset

            if hasOrigLine {
                let origAttrs: [NSAttributedString.Key: Any] = [
                    .font: origFont,
                    .foregroundColor: UIColor(red: 203/255, green: 213/255, blue: 225/255, alpha: 0.90),
                    .paragraphStyle: para
                ]
                (origTrimmed as NSString).draw(
                    in: CGRect(x: padX, y: cursorY, width: contentW, height: origLineH + 2),
                    withAttributes: origAttrs
                )
                cursorY += origLineH + gap
            }

            let transAttrs: [NSAttributedString.Key: Any] = [
                .font: mainFont,
                .foregroundColor: mainColor,
                .paragraphStyle: para
            ]
            (mainText as NSString).draw(
                in: CGRect(x: padX, y: cursorY, width: contentW, height: max(mainLineH, maxMainH)),
                withAttributes: transAttrs
            )

            ctx.restoreGState()
            return pb
        }

        var cursorY = topPad + slideOffset
        let perHistH: CGFloat
        let maxHistFont: CGFloat
        if aspectPreset == .ultraSlim {
            perHistH = orderedHistory.count == 2 ? 17 : 21
            maxHistFont = orderedHistory.count == 2 ? 13 : 16
        } else if aspectPreset == .slimWide {
            perHistH = orderedHistory.count == 2 ? 20 : 25
            maxHistFont = orderedHistory.count == 2 ? 15 : 19
        } else {
            perHistH = orderedHistory.count == 2 ? 24 : 30
            maxHistFont = orderedHistory.count == 2 ? 18 : 22
        }

        for (idx, line) in orderedHistory.enumerated() {
            let isOlder = orderedHistory.count == 2 && idx == 0
            let alpha: CGFloat = isOlder ? 0.50 : 0.72
            let histFont = min(maxHistFont, max(12, fontSize * (isOlder ? 0.68 : 0.78)))
            let histAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: histFont, weight: .regular),
                .foregroundColor: UIColor(red: 203/255, green: 213/255, blue: 225/255, alpha: alpha),
                .paragraphStyle: historyPara
            ]
            (line as NSString).draw(
                in: CGRect(x: padX, y: cursorY, width: contentW, height: perHistH),
                withAttributes: histAttrs
            )
            cursorY += perHistH + 2
        }

        let remainingH = max(32, usableH - (cursorY - (topPad + slideOffset)))

        if hasOrigLine {
            let origH = min(remainingH * 0.36, aspectPreset == .ultraSlim ? 24 : 32)
            let origFontSize = min(origH - 4, max(13, fontSize * 0.78))
            let origAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: origFontSize, weight: .regular),
                .foregroundColor: UIColor(red: 203/255, green: 213/255, blue: 225/255, alpha: 0.90),
                .paragraphStyle: para
            ]
            (origTrimmed as NSString).draw(
                in: CGRect(x: padX, y: cursorY, width: contentW, height: origH),
                withAttributes: origAttrs
            )
            cursorY += origH + 2
        }

        let mainH = max(28, CGFloat(height) - bottomPad - (cursorY - slideOffset))
        let mainFontCap: CGFloat
        switch aspectPreset {
        case .ultraSlim: mainFontCap = 28
        case .slimWide: mainFontCap = 34
        case .standard: mainFontCap = 36
        }
        let mainFontSize = min(mainFontCap, min(mainH - 6, max(18, fontSize * 1.25)))
        let transAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: mainFontSize, weight: .semibold),
            .foregroundColor: mainColor,
            .paragraphStyle: para
        ]
        (mainText as NSString).draw(
            in: CGRect(x: padX, y: cursorY, width: contentW, height: mainH),
            withAttributes: transAttrs
        )

        ctx.restoreGState()
        return pb
    }

    public static func makeSampleBuffer(from pixelBuffer: CVPixelBuffer, pts: CMTime) -> CMSampleBuffer? {
        var formatDesc: CMVideoFormatDescription?
        let fmtStatus = CMVideoFormatDescriptionCreateForImageBuffer(
            allocator: kCFAllocatorDefault,
            imageBuffer: pixelBuffer,
            formatDescriptionOut: &formatDesc
        )
        guard fmtStatus == noErr, let desc = formatDesc else { return nil }

        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 2), presentationTimeStamp: pts, decodeTimeStamp: .invalid)
        var sampleBuffer: CMSampleBuffer?
        let sbStatus = CMSampleBufferCreateReadyWithImageBuffer(
            allocator: kCFAllocatorDefault,
            imageBuffer: pixelBuffer,
            formatDescription: desc,
            sampleTiming: &timing,
            sampleBufferOut: &sampleBuffer
        )
        guard sbStatus == noErr, let sb = sampleBuffer else { return nil }
        if let attachments = CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: true) as? [NSMutableDictionary],
           let first = attachments.first {
            first[kCMSampleAttachmentKey_DisplayImmediately as String] = true
        }
        return sb
    }
}

/// Manages an `AVPictureInPictureController` fed by an `AVSampleBufferDisplayLayer` to display
/// wide, low-height floating bilingual captions over other apps or alongside iPad Split View.
@MainActor
public final class PiPSubtitleManager: NSObject, ObservableObject {
    @Published public private(set) var isPiPActive = false
    @Published public private(set) var isPiPPossible = false
    @Published public private(set) var statusMessage: String = ""

    public let displayLayer = AVSampleBufferDisplayLayer()
    private var pipController: AVPictureInPictureController?
    private var keepAliveTimer: Timer?
    private var animTask: Task<Void, Never>?
    private var lastOriginal: String = ""
    private var lastTranslated: String = ""
    private var lastStatus: String = "Cohere 2.0 即時字幕"
    private var lastPreviousLines: [String] = []
    private var historyLineCount: Int = 1
    private var emptyPlaceholder: String = "等待語音輸入中..."
    private var showOriginal: Bool = true
    private var autoTranslate: Bool = true
    private var fontSize: CGFloat = 20
    private var aspectPreset: PiPSubtitleAspectPreset = .slimWide

    public override init() {
        super.init()
        displayLayer.videoGravity = .resizeAspect
        configureIfSupported()
    }

    public func applyLocalization(emptyPlaceholder: String, defaultStatus: String) {
        self.emptyPlaceholder = emptyPlaceholder
        if lastOriginal.isEmpty && lastTranslated.isEmpty {
            self.lastStatus = defaultStatus
        }
        pushCurrentFrame()
    }

    public func configureIfSupported() {
        isPiPPossible = AVPictureInPictureController.isPictureInPictureSupported()
        guard isPiPPossible else {
            statusMessage = "此裝置／模擬器不支援系統子母畫面（PiP）"
            return
        }
        if pipController == nil {
            let source = AVPictureInPictureController.ContentSource(
                sampleBufferDisplayLayer: displayLayer,
                playbackDelegate: self
            )
            let controller = AVPictureInPictureController(contentSource: source)
            controller.delegate = self
            controller.canStartPictureInPictureAutomaticallyFromInline = true
            pipController = controller
        }
        pushCurrentFrame()
    }

    public func applyAppearance(
        showOriginal: Bool,
        fontSize: Float,
        aspectPreset: PiPSubtitleAspectPreset,
        historyLineCount: Int? = nil,
        autoTranslate: Bool? = nil
    ) {
        let aspectChanged = (self.aspectPreset != aspectPreset)
        self.showOriginal = showOriginal
        self.fontSize = CGFloat(fontSize)
        self.aspectPreset = aspectPreset
        if let hc = historyLineCount {
            self.historyLineCount = max(0, min(2, hc))
        }
        if let at = autoTranslate {
            self.autoTranslate = at
        }
        if aspectChanged {
            displayLayer.flush()
            pipController?.invalidatePlaybackState()
        }
        pushCurrentFrame()
    }

    public func updateSubtitle(
        original: String,
        translated: String,
        status: String,
        showOriginal: Bool,
        fontSize: Float,
        aspectPreset: PiPSubtitleAspectPreset = .slimWide,
        previousLines: [String] = [],
        historyLineCount: Int = 1,
        autoTranslate: Bool? = nil
    ) {
        let aspectChanged = (self.aspectPreset != aspectPreset)
        let advanced = !previousLines.isEmpty && previousLines != self.lastPreviousLines
        self.lastOriginal = original
        self.lastTranslated = translated
        self.lastStatus = status
        self.showOriginal = showOriginal
        self.fontSize = CGFloat(fontSize)
        self.aspectPreset = aspectPreset
        self.lastPreviousLines = previousLines
        self.historyLineCount = max(0, min(2, historyLineCount))
        if let at = autoTranslate {
            self.autoTranslate = at
        }
        if aspectChanged {
            displayLayer.flush()
            pipController?.invalidatePlaybackState()
        }
        if advanced && !original.isEmpty {
            runSlideUpAnimation()
        } else {
            pushCurrentFrame(slideOffset: 0)
        }
    }

    private func runSlideUpAnimation() {
        animTask?.cancel()
        let offsets: [CGFloat] = [16, 11, 7, 4, 1.5, 0]
        animTask = Task { @MainActor [weak self] in
            for offset in offsets {
                guard let self, !Task.isCancelled else { return }
                self.pushCurrentFrame(slideOffset: offset)
                if offset > 0 {
                    try? await Task.sleep(nanoseconds: 34_000_000)
                }
            }
        }
    }

    public func startPiP() {
        configureIfSupported()
        guard let pipController, AVPictureInPictureController.isPictureInPictureSupported() else {
            statusMessage = "目前無法啟動子母畫面（需於實機 iOS/iPadOS 操作）"
            return
        }
        pushCurrentFrame()
        startKeepAliveTimer()
        if !pipController.isPictureInPictureActive {
            pipController.startPictureInPicture()
        }
    }

    public func stopPiP() {
        animTask?.cancel()
        animTask = nil
        keepAliveTimer?.invalidate()
        keepAliveTimer = nil
        if let pipController, pipController.isPictureInPictureActive {
            pipController.stopPictureInPicture()
        }
        isPiPActive = false
    }

    private func startKeepAliveTimer() {
        keepAliveTimer?.invalidate()
        keepAliveTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.pushCurrentFrame()
            }
        }
    }

    private func pushCurrentFrame(slideOffset: CGFloat = 0) {
        guard let pb = PiPSubtitleRenderer.renderPixelBuffer(
            original: lastOriginal,
            translated: lastTranslated,
            status: lastStatus,
            showOriginal: showOriginal,
            fontSize: fontSize,
            aspectPreset: aspectPreset,
            emptyPlaceholder: emptyPlaceholder,
            previousLines: lastPreviousLines,
            historyLineCount: historyLineCount,
            slideOffset: slideOffset,
            autoTranslate: autoTranslate
        ) else { return }

        let now = CMClockGetTime(CMClockGetHostTimeClock())
        guard let sb = PiPSubtitleRenderer.makeSampleBuffer(from: pb, pts: now) else { return }
        if displayLayer.status == .failed {
            displayLayer.flush()
        }
        displayLayer.enqueue(sb)
    }
}

extension PiPSubtitleManager: AVPictureInPictureControllerDelegate {
    nonisolated public func pictureInPictureControllerDidStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        Task { @MainActor in
            self.isPiPActive = true
            self.statusMessage = "子母畫面懸浮字幕已開啟"
        }
    }

    nonisolated public func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        Task { @MainActor in
            self.isPiPActive = false
            self.keepAliveTimer?.invalidate()
            self.keepAliveTimer = nil
        }
    }

    nonisolated public func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        Task { @MainActor in
            self.isPiPActive = false
            self.statusMessage = "PiP 啟動失敗：\(error.localizedDescription)"
        }
    }
}

extension PiPSubtitleManager: AVPictureInPictureSampleBufferPlaybackDelegate {
    nonisolated public func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, setPlaying playing: Bool) {}

    nonisolated public func pictureInPictureControllerTimeRangeForPlayback(_ pictureInPictureController: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .zero, duration: .positiveInfinity)
    }

    nonisolated public func pictureInPictureControllerIsPlaybackPaused(_ pictureInPictureController: AVPictureInPictureController) -> Bool {
        false
    }

    nonisolated public func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}

    nonisolated public func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, skipByInterval skipInterval: CMTime, completion completionHandler: @escaping () -> Void) {
        completionHandler()
    }
}
