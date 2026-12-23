import Foundation

public struct ModelDownloadProgress: Equatable, Sendable {
    public let variant: IOSModelVariant
    public let currentFileName: String
    public let fileIndex: Int
    public let totalFiles: Int
    public let downloadedBytes: Int64
    public let totalBytes: Int64
    public let statusText: String

    public var fraction: Double {
        guard totalBytes > 0 else { return 0 }
        return min(1.0, max(0.0, Double(downloadedBytes) / Double(totalBytes)))
    }
}

/// Resumable `URLSession` model downloader with disk-space check and atomic placement.
@MainActor
public final class IOSModelDownloadManager: NSObject, ObservableObject {
    @Published public private(set) var activeDownload: ModelDownloadProgress?
    @Published public private(set) var lastError: String?

    private var downloadTask: URLSessionDownloadTask?
    private var continuation: CheckedContinuation<URL, Error>?
    private var currentFileBaseBytes: Int64 = 0
    private var currentTotalBytes: Int64 = 0
    private var currentVariant: IOSModelVariant?
    private var currentFileName: String = ""
    private var currentFileIndex: Int = 0
    private var currentFileCount: Int = 0
    private var isCancelled = false

    private lazy var session: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 60
        cfg.timeoutIntervalForResource = 3600
        return URLSession(configuration: cfg, delegate: self, delegateQueue: nil)
    }()

    public var isDownloading: Bool {
        activeDownload != nil
    }

    public func download(variant: IOSModelVariant) async throws {
        guard variant.isBuiltInDownload else { return }
        guard activeDownload == nil else {
            throw NSError(
                domain: "com.cohere.transcribe.download",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "目前已有模型正在下載中"]
            )
        }
        lastError = nil
        isCancelled = false

        let targetDir = variant.directoryURL()
        let fm = FileManager.default
        try fm.createDirectory(at: targetDir, withIntermediateDirectories: true)

        // Check available disk space (+500 MB headroom)
        if let freeSpace = Self.availableDiskBytes() {
            let needed = variant.totalApproxBytes + 500_000_000
            if freeSpace < needed {
                let errMsg = "儲存空間不足（可用 \(LatencyFormatter.formatBytes(freeSpace))，建議至少 \(LatencyFormatter.formatBytes(needed))）"
                lastError = errMsg
                throw NSError(domain: "com.cohere.transcribe.download", code: 2, userInfo: [NSLocalizedDescriptionKey: errMsg])
            }
        }

        let totalBytes = variant.files.reduce(Int64(0)) { $0 + $1.expectedSizeBytes }
        var completedBytes: Int64 = 0
        currentVariant = variant
        currentTotalBytes = totalBytes
        currentFileCount = variant.files.count

        do {
            for (idx, spec) in variant.files.enumerated() {
                if isCancelled { throw CancellationError() }
                let destURL = targetDir.appendingPathComponent(spec.fileName)
                if let attrs = try? fm.attributesOfItem(atPath: destURL.path),
                   let existingSize = attrs[.size] as? NSNumber,
                   existingSize.int64Value >= (spec.expectedSizeBytes * 99) / 100 {
                    completedBytes += existingSize.int64Value
                    continue
                }

                currentFileBaseBytes = completedBytes
                currentFileName = spec.fileName
                currentFileIndex = idx + 1
                activeDownload = ModelDownloadProgress(
                    variant: variant,
                    currentFileName: spec.fileName,
                    fileIndex: idx + 1,
                    totalFiles: variant.files.count,
                    downloadedBytes: completedBytes,
                    totalBytes: totalBytes,
                    statusText: "正在下載 \(spec.fileName) (\(idx + 1)/\(variant.files.count))..."
                )

                guard let url = URL(string: spec.urlString) else {
                    throw NSError(domain: "com.cohere.transcribe.download", code: 3, userInfo: [NSLocalizedDescriptionKey: "無效的模型下載網址"])
                }

                let tempURL = try await fetchFile(url: url)
                if fm.fileExists(atPath: destURL.path) {
                    try fm.removeItem(at: destURL)
                }
                try fm.moveItem(at: tempURL, to: destURL)
                let movedSize = ((try? fm.attributesOfItem(atPath: destURL.path)[.size] as? NSNumber)?.int64Value) ?? spec.expectedSizeBytes
                completedBytes += movedSize
            }
            activeDownload = nil
            currentVariant = nil
        } catch {
            activeDownload = nil
            currentVariant = nil
            if !(error is CancellationError) {
                lastError = error.localizedDescription
            }
            throw error
        }
    }

    public func cancel() {
        isCancelled = true
        downloadTask?.cancel()
        downloadTask = nil
        activeDownload = nil
    }

    private func fetchFile(url: URL) async throws -> URL {
        return try await withCheckedThrowingContinuation { cont in
            self.continuation = cont
            let task = session.downloadTask(with: url)
            self.downloadTask = task
            task.resume()
        }
    }

    public static func availableDiskBytes() -> Int64? {
        let home = URL(fileURLWithPath: NSHomeDirectory())
        let vals = try? home.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeAvailableCapacityKey])
        if let important = vals?.volumeAvailableCapacityForImportantUsage {
            return important
        }
        if let cap = vals?.volumeAvailableCapacity {
            return Int64(cap)
        }
        return nil
    }
}

extension IOSModelDownloadManager: URLSessionDownloadDelegate {
    nonisolated public func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didWriteData bytesWritten: Int64,
        totalBytesWritten: Int64,
        totalBytesExpectedToWrite: Int64
    ) {
        Task { @MainActor [weak self] in
            guard let self, let variant = self.currentVariant else { return }
            let done = self.currentFileBaseBytes + totalBytesWritten
            self.activeDownload = ModelDownloadProgress(
                variant: variant,
                currentFileName: self.currentFileName,
                fileIndex: self.currentFileIndex,
                totalFiles: self.currentFileCount,
                downloadedBytes: done,
                totalBytes: self.currentTotalBytes,
                statusText: "下載 \(self.currentFileName) (\(LatencyFormatter.formatBytes(done)) / \(LatencyFormatter.formatBytes(self.currentTotalBytes)))"
            )
        }
    }

    nonisolated public func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didFinishDownloadingTo location: URL
    ) {
        let fm = FileManager.default
        let stableURL = fm.temporaryDirectory.appendingPathComponent("cohere_dl_\(UUID().uuidString).part")
        do {
            try fm.copyItem(at: location, to: stableURL)
            Task { @MainActor [weak self] in
                guard let self else {
                    try? fm.removeItem(at: stableURL)
                    return
                }
                self.downloadTask = nil
                if let cont = self.continuation {
                    self.continuation = nil
                    cont.resume(returning: stableURL)
                } else {
                    try? fm.removeItem(at: stableURL)
                }
            }
        } catch {
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.downloadTask = nil
                if let cont = self.continuation {
                    self.continuation = nil
                    cont.resume(throwing: error)
                }
            }
        }
    }

    nonisolated public func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        didCompleteWithError error: Error?
    ) {
        guard let error else { return }
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.downloadTask = nil
            if let cont = self.continuation {
                self.continuation = nil
                cont.resume(throwing: error)
            }
        }
    }
}
