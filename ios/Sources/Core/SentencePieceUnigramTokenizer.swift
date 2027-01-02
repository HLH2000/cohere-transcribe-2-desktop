import Foundation

/// Pure-Swift SentencePiece Unigram tokenizer for HuggingFace `tokenizer.json`
/// (`Xenova/opus-mt-*` / Helsinki-NLP MarianMT INT8 ONNX models).
///
/// Uses a UTF-16 code-unit Trie for fast O(L * maxPieceLen) Viterbi DP segmentation
/// maximizing the sum of Unigram log-probabilities, and supports optional `>>lang<<`
/// target prefix tokens.
public final class SentencePieceUnigramTokenizer {
    public static let metaspaceChar: Character = "\u{2581}"
    private static let unkPenaltySoft: Float = -20.0
    private static let unkPenaltyFallback: Float = -15.0

    private final class TrieNode {
        var tokenId: Int = -1
        var score: Float = -1e9
        var children: [UInt16: TrieNode]?
    }

    private let tokenToIdMap: [String: Int]
    private let idToToken: [String]
    private let specialIds: [Bool]
    private let trieRoot: TrieNode

    public let eosId: Int
    public let unkId: Int
    public let padId: Int

    public var vocabSize: Int { idToToken.count }

    private init(
        tokenToIdMap: [String: Int],
        idToToken: [String],
        specialIds: [Bool],
        trieRoot: TrieNode,
        eosId: Int,
        unkId: Int,
        padId: Int
    ) {
        self.tokenToIdMap = tokenToIdMap
        self.idToToken = idToToken
        self.specialIds = specialIds
        self.trieRoot = trieRoot
        self.eosId = eosId
        self.unkId = unkId
        self.padId = padId
    }

    public func tokenToId(_ token: String) -> Int? {
        tokenToIdMap[token]
    }

    public func idToToken(_ id: Int) -> String? {
        guard id >= 0 && id < idToToken.count else { return nil }
        return idToToken[id]
    }

    public func isSpecialId(_ id: Int) -> Bool {
        guard id >= 0 && id < specialIds.count else { return false }
        return specialIds[id]
    }

    public static func fromFile(url: URL) throws -> SentencePieceUnigramTokenizer {
        let data = try Data(contentsOf: url)
        return try fromJSONData(data)
    }

    public static func fromJSONData(_ data: Data) throws -> SentencePieceUnigramTokenizer {
        guard let root = try JSONSerialization.jsonObject(with: data, options: []) as? [String: Any],
              let model = root["model"] as? [String: Any],
              let rawVocab = model["vocab"] as? [[Any]],
              !rawVocab.isEmpty else {
            throw NSError(
                domain: "com.cohere.transcribe.marian",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Invalid Unigram tokenizer.json format (missing model.vocab)"]
            )
        }

        let modelUnkId = (model["unk_id"] as? NSNumber)?.intValue ?? 1
        var addedSpecials: [(Int, String)] = []
        if let added = root["added_tokens"] as? [[String: Any]] {
            addedSpecials.reserveCapacity(added.count)
            for entry in added {
                if let id = (entry["id"] as? NSNumber)?.intValue,
                   let content = entry["content"] as? String,
                   (entry["special"] as? Bool) == true,
                   !content.isEmpty {
                    addedSpecials.append((id, content))
                }
            }
        }

        var maxId = rawVocab.count - 1
        for (id, _) in addedSpecials where id > maxId {
            maxId = id
        }
        let totalSize = maxId + 1

        var idToToken = Array(repeating: "", count: totalSize)
        var scores = Array(repeating: Float(-100.0), count: totalSize)
        var tokenToId = [String: Int](minimumCapacity: totalSize)
        var specialFlags = Array(repeating: false, count: totalSize)

        for (idx, pair) in rawVocab.enumerated() {
            guard pair.count >= 2, let piece = pair[0] as? String else { continue }
            let sc = (pair[1] as? NSNumber)?.floatValue ?? -100.0
            idToToken[idx] = piece
            scores[idx] = sc
            if !piece.isEmpty && tokenToId[piece] == nil {
                tokenToId[piece] = idx
            }
        }

        for (id, content) in addedSpecials where id >= 0 && id < totalSize {
            if idToToken[id].isEmpty { idToToken[id] = content }
            tokenToId[content] = id
            specialFlags[id] = true
        }

        let eosId = tokenToId["</s>"] ?? 0
        let unkId = tokenToId["<unk>"] ?? modelUnkId
        let padId = tokenToId["<pad>"] ?? (totalSize - 1)
        if eosId >= 0 && eosId < totalSize { specialFlags[eosId] = true }
        if unkId >= 0 && unkId < totalSize { specialFlags[unkId] = true }
        if padId >= 0 && padId < totalSize { specialFlags[padId] = true }

        let trieRoot = TrieNode()
        for id in 0..<totalSize {
            if specialFlags[id] { continue }
            let piece = idToToken[id]
            if piece.isEmpty { continue }
            if piece.hasPrefix(">>") && piece.hasSuffix("<<") { continue }
            let sc = scores[id]
            var cur = trieRoot
            for u in piece.utf16 {
                if cur.children == nil {
                    cur.children = [UInt16: TrieNode](minimumCapacity: 4)
                }
                if let next = cur.children?[u] {
                    cur = next
                } else {
                    let next = TrieNode()
                    cur.children?[u] = next
                    cur = next
                }
            }
            if cur.tokenId < 0 || sc > cur.score {
                cur.tokenId = id
                cur.score = sc
            }
        }

        return SentencePieceUnigramTokenizer(
            tokenToIdMap: tokenToId,
            idToToken: idToToken,
            specialIds: specialFlags,
            trieRoot: trieRoot,
            eosId: eosId,
            unkId: unkId,
            padId: padId
        )
    }

    public func encode(_ text: String, targetPrefixTag: String? = nil) -> [Int] {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return [] }

        var out: [Int] = []
        out.reserveCapacity(clean.count + 8)
        if let tag = targetPrefixTag, !tag.isEmpty, let tagId = tokenToIdMap[tag] {
            out.append(tagId)
        }

        let normalized = clean.precomposedStringWithCompatibilityMapping
        let words = normalized.split(whereSeparator: { $0.isWhitespace })
        for rawWord in words {
            let word = String(rawWord)
            if word.hasPrefix(">>") && word.hasSuffix("<<"), let tid = tokenToIdMap[word] {
                out.append(tid)
                continue
            }
            viterbiSegment(String(Self.metaspaceChar) + word, into: &out)
        }
        return out
    }

    private func viterbiSegment(_ piece: String, into out: inout [Int]) {
        let units = Array(piece.utf16)
        let n = units.count
        guard n > 0 else { return }

        var bestScore = Array(repeating: -Float.infinity, count: n + 1)
        var bestLen = Array(repeating: 0, count: n + 1)
        var bestId = Array(repeating: unkId, count: n + 1)
        bestScore[0] = 0.0

        for pos in 0..<n {
            let baseScore = bestScore[pos]
            if baseScore == -Float.infinity { continue }

            var node = trieRoot
            var matchedAny = false
            var j = pos
            while j < n {
                guard let child = node.children?[units[j]] else { break }
                node = child
                j += 1
                let tid = node.tokenId
                if tid >= 0 {
                    let candScore = baseScore + node.score
                    if candScore > bestScore[j] {
                        bestScore[j] = candScore
                        bestLen[j] = j - pos
                        bestId[j] = tid
                    }
                    matchedAny = true
                }
            }

            // Advance by 1 UTF-16 code unit (or 2 if UTF-16 surrogate pair)
            let isHighSurrogate = units[pos] >= 0xD800 && units[pos] <= 0xDBFF && (pos + 1) < n
            let stepLen = isHighSurrogate ? 2 : 1
            let nextPos = pos + stepLen
            let unkCand = baseScore + (matchedAny ? Self.unkPenaltySoft : Self.unkPenaltyFallback)
            if unkCand > bestScore[nextPos] {
                bestScore[nextPos] = unkCand
                bestLen[nextPos] = stepLen
                bestId[nextPos] = unkId
            }
        }

        var rev: [Int] = []
        rev.reserveCapacity(n)
        var cur = n
        while cur > 0 {
            let len = max(1, bestLen[cur])
            let id = bestId[cur]
            if id != unkId || rev.isEmpty || rev.last != unkId {
                rev.append(id)
            }
            cur -= len
        }
        for id in rev.reversed() {
            out.append(id)
        }
    }

    public func decode(_ ids: [Int]) -> String {
        guard !ids.isEmpty else { return "" }
        var combined = ""
        combined.reserveCapacity(ids.count * 4)
        for id in ids {
            if id == eosId || id == padId || id == unkId || isSpecialId(id) { continue }
            guard let tok = idToToken(id) else { continue }
            if tok.hasPrefix(">>") && tok.hasSuffix("<<") { continue }
            combined.append(tok)
        }
        return combined.replacingOccurrences(of: String(Self.metaspaceChar), with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

/// Pure-Swift 15-language offline detector for MarianMT routing when `CohereLanguage.auto` is active.
public enum IOSOfflineLanguageDetector {
    private static let vietnameseScalars: Set<Unicode.Scalar> = Set("ăâđơưảấầẩẫậắằẳẵặẻẽếềểễệỉĩịỏốồổỗộớờởỡợủũụứừửữựỳỷỹỵ".unicodeScalars)
    private static let polishScalars: Set<Unicode.Scalar> = Set("ąćęłńśźż".unicodeScalars)
    private static let germanScalars: Set<Unicode.Scalar> = Set("äöüß".unicodeScalars)
    private static let spanishScalars: Set<Unicode.Scalar> = Set("ñ¿¡".unicodeScalars)
    private static let portugueseScalars: Set<Unicode.Scalar> = Set("ãõ".unicodeScalars)
    private static let frenchScalars: Set<Unicode.Scalar> = Set("œæçëïûù".unicodeScalars)

    private static let latinStopwords: [String: Set<String>] = [
        "en": ["the", "and", "you", "that", "this", "have", "for", "not", "with", "are", "from", "what", "about", "would", "there", "their", "your", "will", "can", "they", "how", "today", "where", "when", "we", "is", "it", "was", "been"],
        "fr": ["je", "tu", "il", "elle", "nous", "vous", "ils", "les", "des", "une", "est", "pas", "pour", "dans", "avec", "mais", "sur", "sont", "cette", "tout", "bien", "bonjour", "merci", "très", "comme"],
        "de": ["ich", "du", "er", "sie", "wir", "ihr", "und", "das", "ist", "nicht", "mit", "auf", "für", "aber", "haben", "sind", "ein", "eine", "wie", "kann", "guten", "morgen", "danke", "bitte", "auch"],
        "es": ["el", "la", "los", "las", "del", "una", "por", "para", "con", "pero", "como", "está", "muy", "hola", "gracias", "qué", "este", "esta", "son", "todo", "nos", "más", "hay", "tiene", "donde"],
        "it": ["il", "lo", "gli", "che", "non", "per", "con", "una", "sono", "della", "delle", "degli", "siamo", "questo", "questa", "anche", "come", "più", "molto", "grazie", "ciao", "hanno", "casa", "dove", "quando", "tutti", "essere", "abbiamo", "buongiorno", "chiesa", "città", "vaticano", "italia", "italiano", "italiana", "dio", "signore", "gesù", "gesu", "cristo", "padre", "figlio", "spirito", "santo", "santa", "madre", "pace", "prega", "noi", "voi", "del", "dello", "nel", "nello", "nella", "nei", "negli", "nelle", "al", "allo", "alla", "ai", "agli", "alle", "dal", "dalla", "sul", "sulla", "fratelli", "sorelle", "grazia", "piena", "vergine", "preghiera", "benedetta", "benedetto", "frutto", "tuo", "tua", "tuoi", "nostro", "nostra", "nostri", "nostre", "cieli", "peccatori", "adesso", "morte", "oggi", "così", "cosi", "sempre", "mondo", "vita", "amore", "cuore", "popolo", "popoli", "anno", "festa", "messa", "vangelo", "parola", "lode", "rendiamo", "chiediamo", "siete", "è", "sei", "mia", "mio", "tutto", "tutta", "tutte", "questi", "queste", "quella", "quello"],
        "pt": ["não", "uma", "para", "com", "mais", "como", "mas", "são", "está", "muito", "você", "isso", "este", "esta", "pelo", "pela", "nosso", "obrigado", "obrigada", "bom", "dia", "tudo", "bem"],
        "nl": ["het", "een", "niet", "van", "dat", "zijn", "voor", "met", "maar", "ook", "naar", "deze", "hebben", "wat", "wij", "jij", "hoe", "waar", "goed", "dank", "wel", "nog", "kan", "worden"],
        "pl": ["nie", "się", "jest", "jak", "czy", "ale", "dla", "tak", "tylko", "bardzo", "tego", "ten", "mam", "mamy", "gdzie", "kiedy", "dobry", "dzień", "dziękuję", "proszę", "może", "już"],
        "vi": ["của", "không", "và", "là", "có", "người", "trong", "này", "được", "cho", "tôi", "bạn", "chúng", "một", "những", "rất", "xin", "chào", "cảm", "ơn", "hôm", "nay"]
    ]

    public static func detectBaseCode(_ text: String, configuredSource: CohereLanguage) -> (code: String, confidence: Float) {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else {
            return (configuredSource == .auto ? "en" : configuredSource.code, 0.5)
        }
        if ScriptLanguageResolver.isPureChineseCandidate(clean, sourceHint: configuredSource) {
            return ("zh", configuredSource == .zh ? 1.0 : 0.92)
        }
        if let scriptHit = ScriptLanguageResolver.detectByScript(clean) {
            return (scriptHit.code, scriptHit.confidence)
        }
        if configuredSource != .auto && !ScriptLanguageResolver.isPureLatinForNonLatinHint(clean, hint: configuredSource) {
            return (configuredSource.code, 1.0)
        }
        if ScriptLanguageResolver.looksLikeLatin(clean) {
            return ("la", 0.85)
        }

        let lower = clean.lowercased()
        var scores: [String: Float] = [:]
        for k in latinStopwords.keys { scores[k] = 0 }

        for s in lower.unicodeScalars {
            if vietnameseScalars.contains(s) { scores["vi", default: 0] += 3.5 }
            if polishScalars.contains(s) { scores["pl", default: 0] += 3.5 }
            if germanScalars.contains(s) { scores["de", default: 0] += 2.5 }
            if spanishScalars.contains(s) { scores["es", default: 0] += 3.0 }
            if portugueseScalars.contains(s) { scores["pt", default: 0] += 3.0 }
            if frenchScalars.contains(s) { scores["fr", default: 0] += 2.2 }
        }
        if lower.contains("c'est") || lower.contains("j'ai") || lower.contains("n'est") || lower.contains("qu'") {
            scores["fr", default: 0] += 3.0
        }
        if (lower.contains("ì") || lower.contains("ò") || lower.contains("à")) &&
            (scores["fr"] ?? 0) == 0 && (scores["es"] ?? 0) == 0 && (scores["pt"] ?? 0) == 0 {
            scores["it", default: 0] += 1.2
        }

        let words = lower.components(separatedBy: CharacterSet.letters.inverted).filter { !$0.isEmpty }
        for w in words {
            for (lang, stopSet) in latinStopwords where stopSet.contains(w) {
                scores[lang, default: 0] += 1.5
            }
        }
        scores["en", default: 0] += 0.25

        var bestLang = "en"
        var bestScore: Float = -1
        var secondScore: Float = -1
        for (lang, sc) in scores {
            if sc > bestScore {
                secondScore = bestScore
                bestScore = sc
                bestLang = lang
            } else if sc > secondScore {
                secondScore = sc
            }
        }
        let margin = max(Float(0), bestScore - secondScore)
        let conf = 0.55 + min(Float(0.40), margin / 8.0)
        return (bestLang, conf)
    }
}
