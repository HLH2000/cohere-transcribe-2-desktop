import Foundation

/// Neural Voice Activity Detection engine backed by official Silero VAD v5 ONNX (16 kHz, 512-sample frames).
/// Uses `CohereOrtSession` (ONNX Runtime C API) via Objective-C++ bridge.
public final class SileroVadEngine {
    public static let sampleRate = 16_000
    public static let frameSamples = 512
    public static let contextSamples = 64
    public static let digitalSilenceThreshold: Float = 0.0005
    public static let digitalSilenceDrainFrames = 8
    private static let stateSize = 2 * 1 * 128

    private let session: CohereOrtSession
    private let srTensor: CohereOrtTensor
    private let inputName: String
    private let stateInName: String
    private let srName: String
    private let outputNames: [String]
    private let lock = NSLock()

    private var context = Array(repeating: Float(0), count: contextSamples)
    private var state = Array(repeating: Float(0), count: stateSize)
    private var inputBuf = Array(repeating: Float(0), count: contextSamples + frameSamples)
    private let inputShape: [NSNumber] = [1, NSNumber(value: contextSamples + frameSamples)]
    private let stateShape: [NSNumber] = [2, 1, 128]
    private var consecutiveDigitalSilenceFrames = 0
    private var closed = false

    public init(modelURL: URL) throws {
        guard FileManager.default.fileExists(atPath: modelURL.path) else {
            throw NSError(
                domain: "com.cohere.transcribe.vad",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Silero VAD model not found: \(modelURL.path)"]
            )
        }
        let sess = try CohereOrtSession(
            modelPath: modelURL.path,
            numThreads: 1,
            allowSpinning: false,
            provider: .CPU
        )
        self.session = sess

        let inNames = sess.inputNames
        guard inNames.count >= 3 else {
            throw NSError(
                domain: "com.cohere.transcribe.vad",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "Unexpected Silero VAD inputs: \(inNames)"]
            )
        }
        self.inputName = inNames.first(where: { $0.localizedCaseInsensitiveContains("input") }) ?? inNames[0]
        self.stateInName = inNames.first(where: { $0.localizedCaseInsensitiveContains("state") }) ?? inNames[1]
        self.srName = inNames.first(where: { $0 == "sr" }) ?? inNames[2]

        let outNames = sess.outputNames
        guard outNames.count >= 2 else {
            throw NSError(
                domain: "com.cohere.transcribe.vad",
                code: 3,
                userInfo: [NSLocalizedDescriptionKey: "Unexpected Silero VAD outputs: \(outNames)"]
            )
        }
        self.outputNames = [outNames[0], outNames[1]]

        let declaredSrShape = sess.inputShapesByName[srName] ?? []
        let srShape: [NSNumber] = declaredSrShape.isEmpty ? [] : [1]
        var srVal = Int64(Self.sampleRate)
        let srData = Data(bytes: &srVal, count: MemoryLayout<Int64>.size)
        self.srTensor = try CohereOrtTensor(int64Data: srData, shape: srShape)
    }

    public static func bundledModelURL(in bundle: Bundle = .main) -> URL? {
        return bundle.url(forResource: "silero_vad", withExtension: "onnx")
            ?? bundle.url(forResource: "silero_vad", withExtension: "onnx", subdirectory: "vad")
    }

    public func reset() {
        lock.lock()
        defer { lock.unlock() }
        for i in 0..<Self.contextSamples { context[i] = 0 }
        for i in 0..<Self.stateSize { state[i] = 0 }
        consecutiveDigitalSilenceFrames = 0
    }

    /// Evaluates a 512-sample (32 ms @ 16 kHz) mono Float32 frame and returns speech probability in [0, 1].
    public func predictSpeechProbability(frame512: [Float], offset: Int = 0) throws -> Float {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else {
            throw NSError(
                domain: "com.cohere.transcribe.vad",
                code: 4,
                userInfo: [NSLocalizedDescriptionKey: "SileroVadEngine has already been closed"]
            )
        }
        guard offset >= 0 && offset + Self.frameSamples <= frame512.count else {
            throw NSError(
                domain: "com.cohere.transcribe.vad",
                code: 5,
                userInfo: [NSLocalizedDescriptionKey: "Expected >= \(Self.frameSamples) samples at offset \(offset)"]
            )
        }

        var maxAbs: Float = 0
        let end = offset + Self.frameSamples
        for i in offset..<end {
            let a = abs(frame512[i])
            if a > maxAbs { maxAbs = a }
        }
        if maxAbs < Self.digitalSilenceThreshold {
            consecutiveDigitalSilenceFrames += 1
            if consecutiveDigitalSilenceFrames > Self.digitalSilenceDrainFrames {
                if consecutiveDigitalSilenceFrames == Self.digitalSilenceDrainFrames + 1 {
                    for i in 0..<Self.contextSamples { context[i] = 0 }
                }
                return 0
            }
        } else {
            consecutiveDigitalSilenceFrames = 0
        }

        for i in 0..<Self.contextSamples {
            inputBuf[i] = context[i]
        }
        for i in 0..<Self.frameSamples {
            inputBuf[Self.contextSamples + i] = frame512[offset + i]
        }

        let inputData = inputBuf.withUnsafeBufferPointer { Data(buffer: $0) }
        let stateData = state.withUnsafeBufferPointer { Data(buffer: $0) }

        let inputTensor = try CohereOrtTensor(floatData: inputData, shape: inputShape)
        let stateTensor = try CohereOrtTensor(floatData: stateData, shape: stateShape)

        let outputs = try session.run(
            withInputs: [
                inputName: inputTensor,
                stateInName: stateTensor,
                srName: srTensor
            ],
            outputNames: outputNames
        )

        guard outputs.count >= 2,
              let probPtr = outputs[0].floatBytes,
              let newStatePtr = outputs[1].floatBytes else {
            throw NSError(
                domain: "com.cohere.transcribe.vad",
                code: 6,
                userInfo: [NSLocalizedDescriptionKey: "Invalid Silero VAD output tensors"]
            )
        }

        let prob = min(1.0, max(0.0, probPtr[0]))
        let copyCount = min(Self.stateSize, outputs[1].elementCount)
        for i in 0..<copyCount {
            state[i] = newStatePtr[i]
        }
        for i in 0..<Self.contextSamples {
            context[i] = inputBuf[Self.frameSamples + i]
        }
        return prob
    }

    public func close() {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else { return }
        closed = true
        session.close()
    }

    deinit {
        close()
    }
}
