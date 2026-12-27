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
        emptyPlaceholder: String = "等待語音輸入中..."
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
        let hasOrigLine = showOriginal && !origTrimmed.isEmpty

        let statusText = status.isEmpty ? "Cohere 2.0" : status
        let statusPara = NSMutableParagraphStyle()
        statusPara.alignment = .right
        statusPara.lineBreakMode = .byTruncatingTail

        // Compact corner status tag so vertical space goes almost entirely to subtitles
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

        let origFontSize: CGFloat
        let mainFontSize: CGFloat
        let origRect: CGRect
        let mainRect: CGRect

        switch aspectPreset {
        case .ultraSlim:
            if hasOrigLine {
                origFontSize = min(22, max(15, fontSize * 0.88))
                mainFontSize = min(38, max(24, fontSize * 1.45))
                origRect = CGRect(x: padX, y: 8, width: contentW, height: 28)
                mainRect = CGRect(x: padX, y: 38, width: contentW, height: 58)
            } else {
                origFontSize = 0
                mainFontSize = min(44, max(28, fontSize * 1.65))
                origRect = .zero
                mainRect = CGRect(x: padX, y: 20, width: contentW, height: 68)
            }
        case .slimWide:
            if hasOrigLine {
                origFontSize = min(26, max(17, fontSize * 0.96))
                mainFontSize = min(44, max(26, fontSize * 1.55))
                origRect = CGRect(x: padX, y: 22, width: contentW, height: 34)
                mainRect = CGRect(x: padX, y: 58, width: contentW, height: 70)
            } else {
                origFontSize = 0
                mainFontSize = min(48, max(30, fontSize * 1.75))
                origRect = .zero
                mainRect = CGRect(x: padX, y: 32, width: contentW, height: 84)
            }
        case .standard:
            if hasOrigLine {
                origFontSize = min(26, max(17, fontSize * 0.95))
                mainFontSize = min(40, max(24, fontSize * 1.45))
                origRect = CGRect(x: padX, y: 26, width: contentW, height: 42)
                mainRect = CGRect(x: padX, y: 72, width: contentW, height: 86)
            } else {
                origFontSize = 0
                mainFontSize = min(44, max(28, fontSize * 1.65))
                origRect = .zero
                mainRect = CGRect(x: padX, y: 42, width: contentW, height: 102)
            }
        }

        if hasOrigLine {
            let origAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: origFontSize, weight: .regular),
                .foregroundColor: UIColor(red: 203/255, green: 213/255, blue: 225/255, alpha: 0.92),
                .paragraphStyle: para
            ]
            (origTrimmed as NSString).draw(in: origRect, withAttributes: origAttrs)
        }

        let mainText = !transTrimmed.isEmpty ? transTrimmed : (!origTrimmed.isEmpty ? origTrimmed : emptyPlaceholder)
        let mainColor: UIColor = (!transTrimmed.isEmpty || !origTrimmed.isEmpty)
            ? .white
            : UIColor(red: 148/255, green: 163/255, blue: 184/255, alpha: 0.85)

        let transAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: mainFontSize, weight: .semibold),
            .foregroundColor: mainColor,
            .paragraphStyle: para
        ]
        (mainText as NSString).draw(in: mainRect, withAttributes: transAttrs)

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
    private var lastOriginal: String = ""
    private var lastTranslated: String = ""
    private var lastStatus: String = "Cohere 2.0 即時字幕"
    private var emptyPlaceholder: String = "等待語音輸入中..."
    private var showOriginal: Bool = true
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

    public func applyAppearance(showOriginal: Bool, fontSize: Float, aspectPreset: PiPSubtitleAspectPreset) {
        let aspectChanged = (self.aspectPreset != aspectPreset)
        self.showOriginal = showOriginal
        self.fontSize = CGFloat(fontSize)
        self.aspectPreset = aspectPreset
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
        aspectPreset: PiPSubtitleAspectPreset = .slimWide
    ) {
        let aspectChanged = (self.aspectPreset != aspectPreset)
        self.lastOriginal = original
        self.lastTranslated = translated
        self.lastStatus = status
        self.showOriginal = showOriginal
        self.fontSize = CGFloat(fontSize)
        self.aspectPreset = aspectPreset
        if aspectChanged {
            displayLayer.flush()
            pipController?.invalidatePlaybackState()
        }
        pushCurrentFrame()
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

    private func pushCurrentFrame() {
        guard let pb = PiPSubtitleRenderer.renderPixelBuffer(
            original: lastOriginal,
            translated: lastTranslated,
            status: lastStatus,
            showOriginal: showOriginal,
            fontSize: fontSize,
            aspectPreset: aspectPreset,
            emptyPlaceholder: emptyPlaceholder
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
