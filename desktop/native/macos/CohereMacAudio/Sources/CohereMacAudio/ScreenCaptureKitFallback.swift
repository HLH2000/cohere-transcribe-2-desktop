import CoreAudio
import CoreMedia
import Foundation
import ScreenCaptureKit

/// macOS 13.x fallback using ScreenCaptureKit audio-only capture when Core Audio Process Taps
/// (macOS 14.2+) are unavailable.
final class ScreenCaptureKitFallback: NSObject, SCStreamOutput, SCStreamDelegate, @unchecked Sendable {
    private let ring = AudioRingBuffer(capacity: 192_000)
    private let audioQueue = DispatchQueue(label: "com.cohere.mac.audio.sck")
    private var drainer: PcmStdoutDrainer?
    private var stream: SCStream?
    private let onFatalError: @Sendable (String) -> Void

    init(onFatalError: @escaping @Sendable (String) -> Void) {
        self.onFatalError = onFatalError
    }

    func start() {
        Task {
            do {
                let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false)
                guard let display = content.displays.first else {
                    onFatalError("No display available for ScreenCaptureKit audio capture")
                    return
                }
                let filter = SCContentFilter(display: display, excludingWindows: [])
                let config = SCStreamConfiguration()
                config.capturesAudio = true
                config.excludesCurrentProcessAudio = true
                config.sampleRate = 48_000
                config.channelCount = 2
                // Minimal placeholder video stream discarded immediately
                config.width = 2
                config.height = 2
                config.minimumFrameInterval = CMTime(value: 1, timescale: 1)

                let d = PcmStdoutDrainer(ring: ring, inputRate: 48_000.0) {
                    exit(0)
                }
                drainer = d
                d.start()

                let scStream = SCStream(filter: filter, configuration: config, delegate: self)
                try scStream.addStreamOutput(self, type: .audio, sampleHandlerQueue: audioQueue)
                try await scStream.startCapture()
                self.stream = scStream
                emitStatus("@READY", "backend=screencapturekit rate=48000")
                emitStatus("@DEVICE", "macOS System Audio (ScreenCaptureKit)")
            } catch {
                onFatalError("ScreenCaptureKit capture failed: \(error.localizedDescription)")
            }
        }
    }

    func stop() {
        let s = stream
        stream = nil
        if let s {
            let sem = DispatchSemaphore(value: 0)
            Task {
                try? await s.stopCapture()
                sem.signal()
            }
            _ = sem.wait(timeout: .now() + .seconds(2))
        }
        drainer?.stop()
        drainer = nil
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sampleBuffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .audio, sampleBuffer.isValid else { return }
        guard let desc = CMSampleBufferGetFormatDescription(sampleBuffer),
              let asbdPtr = CMAudioFormatDescriptionGetStreamBasicDescription(desc) else {
            return
        }
        let asbd = asbdPtr.pointee
        if asbd.mSampleRate > 0 && abs(asbd.mSampleRate - 48_000.0) > 1.0 {
            drainer?.updateInputRate(asbd.mSampleRate)
        }
        guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer) else { return }
        var totalLength = 0
        var dataPointer: UnsafeMutablePointer<Int8>?
        guard CMBlockBufferGetDataPointer(blockBuffer, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &totalLength, dataPointerOut: &dataPointer) == kCMBlockBufferNoErr,
              let raw = dataPointer,
              totalLength > 0 else {
            return
        }

        let isFloat = (asbd.mFormatFlags & kAudioFormatFlagIsFloat) != 0
        let isNonInterleaved = (asbd.mFormatFlags & kAudioFormatFlagIsNonInterleaved) != 0
        let ch = max(1, Int(asbd.mChannelsPerFrame))
        guard isFloat else { return }

        raw.withMemoryRebound(to: Float.self, capacity: totalLength / MemoryLayout<Float>.size) { floatPtr in
            if isNonInterleaved && ch > 1 {
                let frames = (totalLength / MemoryLayout<Float>.size) / ch
                var ptrs: [UnsafePointer<Float>] = []
                ptrs.reserveCapacity(ch)
                for c in 0..<ch {
                    ptrs.append(UnsafePointer(floatPtr.advanced(by: c * frames)))
                }
                ring.writeNonInterleavedFloat(pointers: ptrs, frameCount: frames)
            } else {
                let frames = (totalLength / MemoryLayout<Float>.size) / ch
                ring.writeInterleavedFloat(data: UnsafePointer(floatPtr), frameCount: frames, channels: ch)
            }
        }
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        onFatalError("ScreenCaptureKit stream stopped: \(error.localizedDescription)")
    }
}
