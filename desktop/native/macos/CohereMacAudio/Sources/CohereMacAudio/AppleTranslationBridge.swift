import Foundation

#if canImport(Translation) && compiler(>=6.2)
import Translation
#endif

/// Optional headless Apple native on-device offline translation daemon (`--translate-daemon`).
/// Reads JSON lines on stdin: `{"id":1,"text":"...","source":"en","target":"zh-Hant"}`
/// Writes JSON lines on stdout: `{"id":1,"ok":true,"text":"..."}` or `{"supported":false}`.
enum AppleTranslationBridge {
    static func runDaemon() async -> Int32 {
        #if canImport(Translation) && compiler(>=6.2)
        if #available(macOS 26.0, *) {
            writeJsonLine(["ready": true, "supported": true, "backend": "apple_translation_26"])
            var sessionCache: [String: TranslationSession] = [:]

            while let line = readLine(strippingNewline: true) {
                let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
                if trimmed.isEmpty { continue }
                guard let reqData = trimmed.data(using: .utf8),
                      let json = try? JSONSerialization.jsonObject(with: reqData) as? [String: Any] else {
                    writeJsonLine(["ok": false, "error": "Invalid JSON request"])
                    continue
                }
                let id = json["id"] ?? 0
                let text = (json["text"] as? String) ?? ""
                let source = (json["source"] as? String) ?? "en"
                let target = (json["target"] as? String) ?? "zh-Hant"

                if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    writeJsonLine(["id": id, "ok": true, "text": ""])
                    continue
                }

                let cacheKey = "\(source)->\(target)"
                do {
                    let session: TranslationSession
                    if let existing = sessionCache[cacheKey] {
                        session = existing
                    } else {
                        let created = TranslationSession(
                            installedSource: Locale.Language(identifier: source),
                            target: Locale.Language(identifier: target)
                        )
                        sessionCache[cacheKey] = created
                        session = created
                    }
                    let response = try await session.translate(text)
                    writeJsonLine([
                        "id": id,
                        "ok": true,
                        "text": response.targetText,
                        "source": source,
                        "target": target
                    ])
                } catch {
                    sessionCache.removeValue(forKey: cacheKey)
                    writeJsonLine([
                        "id": id,
                        "ok": false,
                        "error": error.localizedDescription
                    ])
                }
            }
            return 0
        }
        #endif
        writeJsonLine([
            "ready": true,
            "supported": false,
            "reason": "Headless Apple TranslationSession requires macOS 26.0+ and Xcode 26 SDK"
        ])
        return 0
    }

    private static func writeJsonLine(_ dict: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: dict, options: []),
              var str = String(data: data, encoding: .utf8) else {
            return
        }
        str.append("\n")
        if let out = str.data(using: .utf8) {
            FileHandle.standardOutput.write(out)
        }
    }
}
