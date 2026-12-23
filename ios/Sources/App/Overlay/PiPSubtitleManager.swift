import AVFoundation
import AVKit
import CoreGraphics
import CoreMedia
import CoreVideo
import Foundation
import UIKit

/// Renders sleek bilingual caption frames (`720x180` BGRA) for Picture-in-Picture floating subtitles.
public enum PiPSubtitleRenderer {
    public static let width = 720
    public static let height = 180

    public static func renderPixelBuffer(
        original: String,
        translated: String,
        status: String,
        showOriginal: Bool,
        fontSize: CGFloat
    ) -> CVPixelBuffer? {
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

        // Subtle cyan accent top bar
        UIColor(red: 56/255, green: 189/255, blue: 248/255, alpha: 0.85).setFill()
        UIRectFill(CGRect(x: 0, y: 0, width: width, height: 4))

        let padX: CGFloat = 24
        let contentW = CGFloat(width) - padX * 2

        let statusText = status.isEmpty ? "Cohere 2.0 即時字幕" : status
        let statusAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 13, weight: .semibold),
            .foregroundColor: UIColor(red: 125/255, green: 211/255, blue: 252/255, alpha: 1.0)
        ]
        (statusText as NSString).draw(in: CGRect(x: padX, y: 12, width: contentW, height: 20), withAttributes: statusAttrs)

        let origTrimmed = original.trimmingCharacters(in: .whitespacesAndNewlines)
        let transTrimmed = translated.trimmingCharacters(in: .whitespacesAndNewlines)

        let para = NSMutableParagraphStyle()
        para.lineBreakMode = .byTruncatingHead

        if showOriginal && !origTrimmed.isEmpty {
            let origAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: max(14, fontSize * 0.78), weight: .regular),
                .foregroundColor: UIColor(red: 203/255, green: 213/255, blue: 225/255, alpha: 0.92),
                .paragraphStyle: para
            ]
            (origTrimmed as NSString).draw(in: CGRect(x: padX, y: 38, width: contentW, height: 46), withAttributes: origAttrs)
        }

        let mainText = !transTrimmed.isEmpty ? transTrimmed : (!origTrimmed.isEmpty ? origTrimmed : "等待語音輸入中...")
        let mainColor: UIColor = (!transTrimmed.isEmpty || !origTrimmed.isEmpty)
            ? .white
            : UIColor(red: 148/255, green: 163/255, blue: 184/255, alpha: 0.85)
        let mainY: CGFloat = (showOriginal && !origTrimmed.isEmpty) ? 88 : 54
        let mainHeight: CGFloat = (showOriginal && !origTrimmed.isEmpty) ? 78 : 108

        let transAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: max(18, fontSize * 1.25), weight: .semibold),
            .foregroundColor: mainColor,
            .paragraphStyle: para
        ]
        (mainText as NSString).draw(in: CGRect(x: padX, y: mainY, width: contentW, height: mainHeight), withAttributes: transAttrs)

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
/// floating bilingual captions over other apps or alongside iPad Split View.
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
    private var showOriginal: Bool = true
    private var fontSize: CGFloat = 20

    public override init() {
        super.init()
        displayLayer.videoGravity = .resizeAspect
        configureIfSupported()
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

    public func updateSubtitle(original: String, translated: String, status: String, showOriginal: Bool, fontSize: Float) {
        self.lastOriginal = original
        self.lastTranslated = translated
        self.lastStatus = status
        self.showOriginal = showOriginal
        self.fontSize = CGFloat(fontSize)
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
            fontSize: fontSize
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
