import Foundation

/// Vocabulary loader, v2 prompt builder, and byte-fallback UTF-8 decoder for Cohere Transcribe 2.0.
public final class CohereTokenizer {
    public static let eosToken = "<|endoftext|>"
    public static let noSpeechToken = "<|nospeech|>"
    private static let byteRegex = try! NSRegularExpression(pattern: "<0x([0-9A-Fa-f]{2})>", options: [])

    private let tokenToId: [String: Int]
    private let idToToken: [String]
    public let vocabSize: Int
    public let eosId: Int
    public let noSpeechId: Int?

    public init(tokenToId: [String: Int], idToToken: [String]) throws {
        guard let eos = tokenToId[Self.eosToken] else {
            throw NSError(
                domain: "com.cohere.transcribe.tokenizer",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Missing required EOS token '\(Self.eosToken)' in tokens.txt"]
            )
        }
        self.tokenToId = tokenToId
        self.idToToken = idToToken
        self.vocabSize = idToToken.count
        self.eosId = eos
        self.noSpeechId = tokenToId[Self.noSpeechToken]
    }

    public func tokenId(_ token: String) throws -> Int {
        guard let id = tokenToId[token] else {
            throw NSError(
                domain: "com.cohere.transcribe.tokenizer",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "Missing required token '\(token)' in tokens.txt"]
            )
        }
        return id
    }

    /// Builds the 6-token Cohere Transcribe 2.0 prompt:
    /// `▁`, `<|startofcontext|>`, `<|startoftranscript|>`, `<|pnc|>`, `<|{mode}|>`, `<|{lang}|>`
    public func buildV2PromptIds(language: CohereLanguage, mode: TranscriptMode = .clean) throws -> [Int64] {
        let langTag: String
        switch language {
        case .auto: langTag = "unklang"
        case .la: langTag = "it"
        default: langTag = language.code
        }
        let tokens = [
            "\u{2581}",
            "<|startofcontext|>",
            "<|startoftranscript|>",
            "<|pnc|>",
            "<|\(mode.tokenName)|>",
            "<|\(langTag)|>"
        ]
        return try tokens.map { Int64(try tokenId($0)) }
    }

    /// Decodes generated token IDs into UTF-8 text, skipping special tokens and reconstructing
    /// SentencePiece byte-fallback sequences (`<0xE4><0xB8><0xAD>` -> `中`).
    public func decodeIds(_ ids: [Int]) -> String {
        if ids.isEmpty { return "" }
        var joined = ""
        joined.reserveCapacity(ids.count * 4)
        for id in ids {
            guard id >= 0 && id < idToToken.count else { continue }
            let tok = idToToken[id]
            if tok.isEmpty { continue }
            if tok.hasPrefix("<|") && tok.hasSuffix("|>") { continue }
            if tok == "<unk>" || tok == "<pad>" { continue }
            joined.append(tok)
        }

        let nsJoined = joined as NSString
        let matches = Self.byteRegex.matches(in: joined, options: [], range: NSRange(location: 0, length: nsJoined.length))
        var bytes: [UInt8] = []
        bytes.reserveCapacity(joined.utf8.count)
        var pos = 0
        for match in matches {
            let start = match.range.location
            if start > pos {
                let prefix = nsJoined.substring(with: NSRange(location: pos, length: start - pos))
                bytes.append(contentsOf: prefix.utf8)
            }
            let hexStr = nsJoined.substring(with: match.range(at: 1))
            if let b = UInt8(hexStr, radix: 16) {
                bytes.append(b)
            }
            pos = match.range.location + match.range.length
        }
        if pos < nsJoined.length {
            let tail = nsJoined.substring(from: pos)
            bytes.append(contentsOf: tail.utf8)
        }

        var text = String(decoding: bytes, as: UTF8.self)
        text = text.replacingOccurrences(of: "\u{2581}", with: " ")
        if text.hasPrefix(" ") {
            text.removeFirst()
        }
        return text
    }

    public static func fromFile(url: URL) throws -> CohereTokenizer {
        let content = try String(contentsOf: url, encoding: .utf8)
        return try fromString(content)
    }

    public static func fromString(_ content: String) throws -> CohereTokenizer {
        var tokenToId: [String: Int] = [:]
        tokenToId.reserveCapacity(16_384)
        var maxId = -1

        content.enumerateLines { line, _ in
            let trimmedLine = line.trimmingCharacters(in: CharacterSet(charactersIn: "\r\n"))
            if trimmedLine.trimmingCharacters(in: .whitespaces).isEmpty { return }
            guard let splitIdx = trimmedLine.lastIndex(of: " ") else { return }
            let token = String(trimmedLine[..<splitIdx])
            let idStr = String(trimmedLine[trimmedLine.index(after: splitIdx)...]).trimmingCharacters(in: .whitespaces)
            guard !token.isEmpty, let id = Int(idStr), id >= 0 else { return }
            tokenToId[token] = id
            if id > maxId { maxId = id }
        }

        guard maxId >= 0 else {
            throw NSError(
                domain: "com.cohere.transcribe.tokenizer",
                code: 3,
                userInfo: [NSLocalizedDescriptionKey: "Empty or invalid tokens.txt"]
            )
        }

        var idToToken = Array(repeating: "", count: maxId + 1)
        for (tok, id) in tokenToId where id >= 0 && id < idToToken.count {
            idToToken[id] = tok
        }
        return try CohereTokenizer(tokenToId: tokenToId, idToToken: idToToken)
    }
}
