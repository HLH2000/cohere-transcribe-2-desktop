import AVFoundation
import Foundation
import Network

/// Listens on loopback TCP `127.0.0.1:45821` for PCM audio frames streamed from `CohereBroadcastExtension`.
/// Runs a silent `AVAudioEngine` keep-alive loop + 32 ms silence heartbeat when connected so Silero VAD
/// flushes trailing utterances smoothly even when the other app pauses playback.
public final class BroadcastAudioReceiver {
    private let queue = DispatchQueue(label: "com.cohere.transcribe.broadcast.rx", qos: .userInteractive)
    private var listener: NWListener?
    private var activeConnection: NWConnection?
    private let parser = BroadcastPcmStreamParser()
    private var heartbeatTimer: DispatchSourceTimer?
    private var lastFrameAt: CFAbsoluteTime = 0
    private var keepAliveEngine: AVAudioEngine?
    private var isStarted = false

    private let silentFrame = Array(repeating: Float(0), count: SileroVadEngine.frameSamples)

    public var onConnectionChange: ((Bool) -> Void)?

    public init() {}

    public func start(onSamples: @escaping ([Float]) -> Void, onError: @escaping (String) -> Void) {
        stop()
        isStarted = true
        startSilentAudioKeepAlive()

        do {
            let params = NWParameters.tcp
            params.allowLocalEndpointReuse = true
            guard let port = NWEndpoint.Port(rawValue: BroadcastPcmProtocol.port) else {
                onError("無效的本機音訊埠號")
                return
            }
            params.requiredLocalEndpoint = NWEndpoint.hostPort(host: NWEndpoint.Host(BroadcastPcmProtocol.host), port: port)
            let listener = try NWListener(using: params)
            self.listener = listener

            listener.stateUpdateHandler = { state in
                if case .failed(let err) = state {
                    onError("本機音訊接收器啟動失敗：\(err.localizedDescription)")
                }
            }
            listener.newConnectionHandler = { [weak self] conn in
                self?.accept(conn, onSamples: onSamples)
            }
            listener.start(queue: queue)
            startHeartbeat(onSamples: onSamples)
        } catch {
            onError("無法啟動 ReplayKit 音訊接收器：\(error.localizedDescription)")
        }
    }

    private func accept(_ conn: NWConnection, onSamples: @escaping ([Float]) -> Void) {
        activeConnection?.cancel()
        activeConnection = conn
        parser.reset()
        lastFrameAt = CFAbsoluteTimeGetCurrent()

        conn.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                self.onConnectionChange?(true)
                self.receiveNext(on: conn, onSamples: onSamples)
            case .failed, .cancelled:
                if self.activeConnection === conn {
                    self.activeConnection = nil
                    self.onConnectionChange?(false)
                }
            default:
                break
            }
        }
        conn.start(queue: queue)
    }

    private func receiveNext(on conn: NWConnection, onSamples: @escaping ([Float]) -> Void) {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            if let data, !data.isEmpty {
                let frames = self.parser.append(data)
                if !frames.isEmpty {
                    self.lastFrameAt = CFAbsoluteTimeGetCurrent()
                    for f in frames {
                        onSamples(f.samples)
                    }
                }
            }
            if isComplete || error != nil {
                conn.cancel()
                if self.activeConnection === conn {
                    self.activeConnection = nil
                    self.onConnectionChange?(false)
                }
                return
            }
            if self.isStarted && self.activeConnection === conn {
                self.receiveNext(on: conn, onSamples: onSamples)
            }
        }
    }

    private func startHeartbeat(onSamples: @escaping ([Float]) -> Void) {
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + .milliseconds(120), repeating: .milliseconds(32))
        timer.setEventHandler { [weak self] in
            guard let self, self.isStarted, self.activeConnection != nil else { return }
            if CFAbsoluteTimeGetCurrent() - self.lastFrameAt >= 0.12 {
                onSamples(self.silentFrame)
            }
        }
        heartbeatTimer = timer
        timer.resume()
    }

    private func startSilentAudioKeepAlive() {
        // Keeps the app process eligible for background audio processing while listening to ReplayKit.
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
        try? session.setActive(true)

        let engine = AVAudioEngine()
        guard let format = AVAudioFormat(standardFormatWithSampleRate: 16_000, channels: 1) else { return }
        let source = AVAudioSourceNode(format: format) { _, _, frameCount, audioBufferList -> OSStatus in
            let abl = UnsafeMutableAudioBufferListPointer(audioBufferList)
            for buf in abl {
                if let ptr = buf.mData {
                    memset(ptr, 0, Int(buf.mDataByteSize))
                }
            }
            return noErr
        }
        engine.attach(source)
        engine.connect(source, to: engine.mainMixerNode, format: format)
        engine.mainMixerNode.outputVolume = 0
        do {
            try engine.start()
            keepAliveEngine = engine
        } catch {
            keepAliveEngine = nil
        }
    }

    public func stop() {
        isStarted = false
        heartbeatTimer?.cancel()
        heartbeatTimer = nil
        activeConnection?.cancel()
        activeConnection = nil
        listener?.cancel()
        listener = nil
        keepAliveEngine?.stop()
        keepAliveEngine = nil
        onConnectionChange?(false)
    }

    deinit {
        stop()
    }
}
