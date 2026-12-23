import Foundation

public struct GoogleTranslateParsed: Equatable, Sendable {
    public let translatedText: String
    public let detectedSourceLanguage: String?

    public init(translatedText: String, detectedSourceLanguage: String?) {
        self.translatedText = translatedText
        self.detectedSourceLanguage = detectedSourceLanguage
    }
}

/// Parser for `translate.googleapis.com/translate_a/single` JSON array responses.
public enum GoogleTranslateResponseParser {
    public static func parse(_ json: String) throws -> GoogleTranslateParsed {
        guard let data = json.data(using: .utf8) else {
            throw NSError(
                domain: "com.cohere.transcribe.translate",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Invalid UTF-8 JSON from translate endpoint"]
            )
        }
        let raw = try JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
        guard let root = raw as? [Any] else {
            throw NSError(
                domain: "com.cohere.transcribe.translate",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "Expected root JSON array from translate endpoint"]
            )
        }
        guard let segments = root.first as? [Any] else {
            throw NSError(
                domain: "com.cohere.transcribe.translate",
                code: 3,
                userInfo: [NSLocalizedDescriptionKey: "Missing translation segments array in response"]
            )
        }

        var combined = ""
        for entry in segments {
            guard let seg = entry as? [Any], let textPart = seg.first as? String else { continue }
            combined.append(textPart)
        }

        var detected: String?
        if root.count > 2, let src = root[2] as? String {
            let trimmed = src.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                detected = trimmed
            }
        }
        return GoogleTranslateParsed(translatedText: combined, detectedSourceLanguage: detected)
    }
}
