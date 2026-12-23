import AVFoundation
import Foundation

/// Captures live microphone audio via `AVAudioEngine` and converts it to 16 kHz mono Float32 PCM.
public final class IOSMicrophoneCapture {
    public static let targetSampleRate: Double = 16_000

    private let engine = AVAudioEngine()
    private var converter: AVAudioConverter?
    private var isRunning = false

    public init() {}

    public func start(onSamples: @escaping ([Float]) -> Void) throws {
        stop()

        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playAndRecord, mode: .measurement, options: [.defaultToSpeaker, .allowBluetooth, .mixWithOthers])
        try session.setPreferredSampleRate(Self.targetSampleRate)
        try session.setActive(true)

        let inputNode = engine.inputNode
        let hwFormat = inputNode.outputFormat(forBus: 0)
        guard hwFormat.sampleRate > 0, hwFormat.channelCount > 0 else {
            throw NSError(
                domain: "com.cohere.transcribe.mic",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "無法初始化麥克風輸入格式"]
            )
        }
        guard let targetFormat = AVAudioFormat(
            commonFormat: .pcmFormatFloat32,
            sampleRate: Self.targetSampleRate,
            channels: 1,
            interleaved: false
        ), let conv = AVAudioConverter(from: hwFormat, to: targetFormat) else {
            throw NSError(
                domain: "com.cohere.transcribe.mic",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "無法建立音訊轉檔器 (16 kHz mono)"]
            )
        }
        self.converter = conv

        inputNode.installTap(onBus: 0, bufferSize: 1024, format: hwFormat) { [weak self] buffer, _ in
            guard let self, let converter = self.converter else { return }
            let ratio = Self.targetSampleRate / hwFormat.sampleRate
            let outCapacity = max(64, AVAudioFrameCount(Double(buffer.frameLength) * ratio + 32))
            guard let outBuf = AVAudioPCMBuffer(pcmFormat: targetFormat, frameCapacity: outCapacity) else { return }

            var provided = false
            var convErr: NSError?
            let status = converter.convert(to: outBuf, error: &convErr) { _, outStatus in
                if provided {
                    outStatus.pointee = .noDataNow
                    return nil
                }
                provided = true
                outStatus.pointee = .haveData
                return buffer
            }
            if status != .error, convErr == nil, outBuf.frameLength > 0, let ptr = outBuf.floatChannelData?[0] {
                let samples = Array(UnsafeBufferPointer(start: ptr, count: Int(outBuf.frameLength)))
                onSamples(samples)
            }
        }

        engine.prepare()
        try engine.start()
        isRunning = true
    }

    public func stop() {
        guard isRunning else { return }
        isRunning = false
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        converter = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: [.notifyOthersOnDeactivation])
    }

    deinit {
        stop()
    }
}
