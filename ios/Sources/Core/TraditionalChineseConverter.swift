import Foundation

/// Pure Swift two-stage OpenCC-compatible Simplified-to-Taiwan-Traditional Chinese converter.
/// Mirrors `TraditionalChineseConverter.kt`.
public final class TraditionalChineseConverter {
    private final class TrieNode {
        var children: [UInt32: TrieNode]?
        var value: String?

        func insert(key: String, target: String) {
            var current = self
            for scalar in key.unicodeScalars {
                if current.children == nil {
                    current.children = [:]
                }
                if let next = current.children?[scalar.value] {
                    current = next
                } else {
                    let next = TrieNode()
                    current.children?[scalar.value] = next
                    current = next
                }
            }
            current.value = target
        }
    }

    private let stage1Trie: TrieNode
    private let stage2Trie: TrieNode?

    private init(stage1Trie: TrieNode, stage2Trie: TrieNode?) {
        self.stage1Trie = stage1Trie
        self.stage2Trie = stage2Trie
    }

    public func convert(_ input: String) -> String {
        guard !input.isEmpty else { return input }
        let normalized = Self.collapseCjkInternalSpaces(input)
        let stage1 = applyTrie(normalized, root: stage1Trie)
        if let stage2Trie {
            return applyTrie(stage1, root: stage2Trie)
        }
        return stage1
    }

    /// Strips spurious spaces strictly between adjacent CJK Unified Ideographs (e.g. from OPUS-MT),
    /// while preserving all spaces adjacent to Latin, digits, or punctuation (e.g. "Hello 世界").
    public static func collapseCjkInternalSpaces(_ text: String) -> String {
        guard text.contains(" ") else { return text }
        let scalars = Array(text.unicodeScalars)
        var out = String.UnicodeScalarView()
        out.reserveCapacity(scalars.count)
        let count = scalars.count
        var i = 0
        while i < count {
            let s = scalars[i]
            if s.value == 0x20 {
                var j = i
                while j < count && scalars[j].value == 0x20 { j += 1 }
                let prevIsCjk = !out.isEmpty && isCjkIdeograph(out.last!)
                let nextIsCjk = j < count && isCjkIdeograph(scalars[j])
                if prevIsCjk && nextIsCjk {
                    i = j
                    continue
                }
            }
            out.append(s)
            i += 1
        }
        return String(out)
    }

    private static func isCjkIdeograph(_ s: UnicodeScalar) -> Bool {
        let v = s.value
        return (v >= 0x3400 && v <= 0x4DBF) ||
            (v >= 0x4E00 && v <= 0x9FFF) ||
            (v >= 0xF900 && v <= 0xFAFF)
    }

    private func applyTrie(_ text: String, root: TrieNode) -> String {
        let scalars = Array(text.unicodeScalars)
        let len = scalars.count
        var out = String.UnicodeScalarView()
        out.reserveCapacity(len)
        var i = 0
        while i < len {
            var node: TrieNode? = root
            var matchValue: String?
            var matchEnd = i
            var j = i
            while j < len, let cur = node {
                guard let next = cur.children?[scalars[j].value] else { break }
                j += 1
                if let v = next.value {
                    matchValue = v
                    matchEnd = j
                }
                node = next
            }
            if let matchValue {
                out.append(contentsOf: matchValue.unicodeScalars)
                i = matchEnd
            } else {
                out.append(scalars[i])
                i += 1
            }
        }
        return String(out)
    }

    public static func fromOpenCcStrings(
        stCharacters: String,
        stPhrases: String,
        twVariants: String? = nil,
        twPhrases: String? = nil
    ) -> TraditionalChineseConverter {
        let stage1 = TrieNode()
        loadDictionary(stCharacters, into: stage1)
        loadDictionary(stPhrases, into: stage1)

        var stage2: TrieNode?
        if twVariants != nil || twPhrases != nil {
            let trie = TrieNode()
            if let twVariants { loadDictionary(twVariants, into: trie) }
            if let twPhrases { loadDictionary(twPhrases, into: trie) }
            stage2 = trie
        }
        return TraditionalChineseConverter(stage1Trie: stage1, stage2Trie: stage2)
    }

    private static func loadDictionary(_ content: String, into root: TrieNode) {
        content.enumerateLines { rawLine, _ in
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty || line.hasPrefix("#") { return }
            guard let tabIdx = line.firstIndex(of: "\t") else { return }
            let source = String(line[..<tabIdx])
            let afterTab = line.index(after: tabIdx)
            guard afterTab < line.endIndex else { return }
            let targets = String(line[afterTab...])
            let primaryTarget = targets.split(separator: " ", maxSplits: 1).first.map(String.init) ?? targets
            if !source.isEmpty && !primaryTarget.isEmpty {
                root.insert(key: source, target: primaryTarget)
            }
        }
    }
}

/// Lazily loads OpenCC dictionaries from the app bundle (flat or `opencc/` subdirectory).
public final class OpenCcBundleLoader {
    public static let shared = OpenCcBundleLoader()
    private let lock = NSLock()
    private var cached: TraditionalChineseConverter?

    private init() {}

    public func converter(in bundle: Bundle = .main) throws -> TraditionalChineseConverter {
        lock.lock()
        defer { lock.unlock() }
        if let cached { return cached }

        func loadText(_ name: String) throws -> String {
            let url = bundle.url(forResource: name, withExtension: "txt")
                ?? bundle.url(forResource: name, withExtension: "txt", subdirectory: "opencc")
            guard let resolved = url else {
                throw NSError(
                    domain: "com.cohere.transcribe.opencc",
                    code: 1,
                    userInfo: [NSLocalizedDescriptionKey: "Missing bundled OpenCC dictionary: \(name).txt"]
                )
            }
            return try String(contentsOf: resolved, encoding: .utf8)
        }

        let stChars = try loadText("STCharacters")
        let stPhrases = try loadText("STPhrases")
        let twVariants = try? loadText("TWVariants")
        let twPhrases = try? loadText("TWPhrases")
        let conv = TraditionalChineseConverter.fromOpenCcStrings(
            stCharacters: stChars,
            stPhrases: stPhrases,
            twVariants: twVariants,
            twPhrases: twPhrases
        )
        cached = conv
        return conv
    }

    public func toTraditional(_ text: String, in bundle: Bundle = .main) -> String {
        guard let conv = try? converter(in: bundle) else { return text }
        return conv.convert(text)
    }
}
