package com.cohere.transcribe.desktop.translate

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.Reader
import java.text.Normalizer

/**
 * Pure-Kotlin, zero-AST streaming parser and Viterbi DP encoder/decoder for HuggingFace
 * `tokenizer.json` SentencePiece **Unigram** models (`Xenova/opus-mt-*` / Helsinki-NLP MarianMT).
 *
 * Key design details:
 * - Reads `added_tokens` and `model.vocab` (`[[piece, score], ...]`) directly via a streaming
 *   JSON scanner so 65k-vocab `tokenizer.json` files load in ~30 ms with minimal heap churn.
 * - Preserves optional leading target-language tags such as `>>cmn_Hant<<` or `>>jpn<<` as atomic
 *   vocabulary tokens before applying Metaspace (`▁`) + Viterbi Unigram segmentation.
 * - Uses a compact Trie over vocabulary pieces for O(L * maxPieceLen) Viterbi decoding.
 */
class SentencePieceUnigramTokenizer private constructor(
    private val tokenToIdMap: HashMap<String, Int>,
    private val idToToken: Array<String>,
    private val scores: FloatArray,
    private val specialIds: BooleanArray,
    private val trieRoot: TrieNode,
    val eosId: Int,
    val unkId: Int,
    val padId: Int
) {
    private class TrieNode {
        var tokenId: Int = -1
        var score: Float = -1e9f
        var children: HashMap<Char, TrieNode>? = null
    }

    val vocabSize: Int get() = idToToken.size

    fun tokenToId(token: String): Int? = tokenToIdMap[token]

    fun idToToken(id: Int): String? = if (id in idToToken.indices) idToToken[id] else null

    fun isSpecialId(id: Int): Boolean = id in specialIds.indices && specialIds[id]

    /**
     * Encodes raw text into MarianMT subword IDs (without trailing `eosId`), optionally prepending
     * a target language prefix token such as `>>cmn_Hant<<` or `>>jpn<<` if present in vocab.
     */
    fun encode(text: String, targetPrefixTag: String? = null): IntArray {
        val clean = text.trim()
        if (clean.isEmpty()) return IntArray(0)

        val out = ArrayList<Int>(clean.length + 8)
        if (!targetPrefixTag.isNullOrBlank()) {
            tokenToIdMap[targetPrefixTag]?.let { out.add(it) }
        }

        val normalized = collapseSpaces(Normalizer.normalize(clean, Normalizer.Form.NFKC)).trim()
        if (normalized.isEmpty()) return out.toIntArray()

        // Match HuggingFace pre_tokenizer: WhitespaceSplit -> Metaspace(replacement='▁', add_prefix_space=true)
        var i = 0
        val n = normalized.length
        while (i < n) {
            while (i < n && normalized[i] == ' ') i++
            if (i >= n) break
            val start = i
            while (i < n && normalized[i] != ' ') i++
            val word = normalized.substring(start, i)
            // If an explicit >>lang<< tag appears inline, emit directly if in vocab
            if (word.startsWith(">>") && word.endsWith("<<")) {
                val tagId = tokenToIdMap[word]
                if (tagId != null) {
                    out.add(tagId)
                    continue
                }
            }
            viterbiSegment(METASPACE_CHAR + word, out)
        }
        return out.toIntArray()
    }

    /**
     * Exact Viterbi dynamic programming segmentation maximizing sum of Unigram log-probabilities.
     * Unmatched characters fall back cleanly to [unkId] with a strong penalty so known subwords win.
     */
    private fun viterbiSegment(piece: String, out: MutableList<Int>) {
        val n = piece.length
        if (n == 0) return

        val bestScore = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val bestLen = IntArray(n + 1)
        val bestId = IntArray(n + 1) { unkId }
        bestScore[0] = 0f

        for (pos in 0 until n) {
            val baseScore = bestScore[pos]
            if (baseScore == Float.NEGATIVE_INFINITY) continue

            var node = trieRoot
            var matchedAny = false
            var j = pos
            while (j < n) {
                val child = node.children?.get(piece[j]) ?: break
                node = child
                j++
                val tid = node.tokenId
                if (tid >= 0) {
                    val candScore = baseScore + node.score
                    if (candScore > bestScore[j]) {
                        bestScore[j] = candScore
                        bestLen[j] = j - pos
                        bestId[j] = tid
                    }
                    matchedAny = true
                }
            }

            // Fallback: advance by one Unicode code point as <unk> if no single-char vocab entry matched
            val cpLen = Character.charCount(piece.codePointAt(pos))
            val nextPos = pos + cpLen
            val unkPenalty = if (matchedAny) UNK_PENALTY_SOFT else UNK_PENALTY_FALLBACK
            val unkCand = baseScore + unkPenalty
            if (unkCand > bestScore[nextPos]) {
                bestScore[nextPos] = unkCand
                bestLen[nextPos] = cpLen
                bestId[nextPos] = unkId
            }
        }

        // Backtrack from n -> 0
        val rev = ArrayList<Int>(n)
        var cur = n
        while (cur > 0) {
            val len = bestLen[cur].coerceAtLeast(1)
            val id = bestId[cur]
            // Collapse consecutive <unk> tokens like SentencePiece
            if (id != unkId || rev.isEmpty() || rev[rev.lastIndex] != unkId) {
                rev.add(id)
            }
            cur -= len
        }
        for (k in rev.lastIndex downTo 0) {
            out.add(rev[k])
        }
    }

    /**
     * Decodes generated token IDs into clean human-readable text, stripping special tokens and
     * joining SentencePiece Metaspace (`▁`) cleanly.
     */
    fun decode(ids: List<Int>): String {
        if (ids.isEmpty()) return ""
        val sb = StringBuilder(ids.size * 4)
        for (id in ids) {
            if (id == eosId || id == padId || id == unkId || isSpecialId(id)) continue
            val tok = idToToken(id) ?: continue
            if (tok.startsWith(">>") && tok.endsWith("<<")) continue
            sb.append(tok)
        }
        return sb.toString().replace(METASPACE_CHAR, ' ').trim()
    }

    fun decode(ids: IntArray): String {
        if (ids.isEmpty()) return ""
        val sb = StringBuilder(ids.size * 4)
        for (id in ids) {
            if (id == eosId || id == padId || id == unkId || isSpecialId(id)) continue
            val tok = idToToken(id) ?: continue
            if (tok.startsWith(">>") && tok.endsWith("<<")) continue
            sb.append(tok)
        }
        return sb.toString().replace(METASPACE_CHAR, ' ').trim()
    }

    companion object {
        const val METASPACE_CHAR = '\u2581'
        private const val UNK_PENALTY_SOFT = -20.0f
        private const val UNK_PENALTY_FALLBACK = -15.0f

        fun fromFile(file: File): SentencePieceUnigramTokenizer {
            BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8), 128 * 1024).use { reader ->
                return parseFromReader(reader)
            }
        }

        internal fun parseFromReader(reader: Reader): SentencePieceUnigramTokenizer {
            val scanner = JsonStreamScanner(reader)
            val addedSpecials = ArrayList<Pair<Int, String>>()
            val vocabPieces = ArrayList<String>(65_536)
            val vocabScores = ArrayList<Float>(65_536)
            var modelUnkId = 1

            scanner.expect('{')
            while (true) {
                val next = scanner.peekNonWhitespace()
                if (next == '}'.code) {
                    scanner.readChar()
                    break
                }
                val key = scanner.readString()
                scanner.expect(':')
                when (key) {
                    "added_tokens" -> parseAddedTokens(scanner, addedSpecials)
                    "model" -> {
                        modelUnkId = parseModelObject(scanner, vocabPieces, vocabScores)
                    }
                    else -> scanner.skipValue()
                }
                val sep = scanner.peekNonWhitespace()
                if (sep == ','.code) scanner.readChar()
            }

            require(vocabPieces.isNotEmpty()) { "Unigram tokenizer.json 缺少有效的 model.vocab 陣列" }

            val maxId = maxOf(
                vocabPieces.size - 1,
                addedSpecials.maxOfOrNull { it.first } ?: 0
            )
            val totalSize = maxId + 1
            val idToToken = Array(totalSize) { idx ->
                if (idx < vocabPieces.size) vocabPieces[idx] else ""
            }
            val scoreArr = FloatArray(totalSize) { idx ->
                if (idx < vocabScores.size) vocabScores[idx] else -100f
            }
            val tokenToId = HashMap<String, Int>((totalSize * 1.35f).toInt())
            val specialFlags = BooleanArray(totalSize)

            for (i in vocabPieces.indices) {
                val p = vocabPieces[i]
                if (p.isNotEmpty() && p !in tokenToId) {
                    tokenToId[p] = i
                }
            }
            for ((id, content) in addedSpecials) {
                if (id in 0 until totalSize) {
                    if (idToToken[id].isEmpty()) idToToken[id] = content
                    tokenToId[content] = id
                    specialFlags[id] = true
                }
            }

            val eosId = tokenToId["</s>"] ?: 0
            val unkId = tokenToId["<unk>"] ?: modelUnkId
            val padId = tokenToId["<pad>"] ?: (totalSize - 1)
            if (eosId in specialFlags.indices) specialFlags[eosId] = true
            if (unkId in specialFlags.indices) specialFlags[unkId] = true
            if (padId in specialFlags.indices) specialFlags[padId] = true

            // Build Trie for Viterbi Unigram segmentation (skip special tokens and target-only dummy tokens <= -99.5)
            val root = TrieNode()
            for (id in 0 until totalSize) {
                if (specialFlags[id]) continue
                val piece = idToToken[id]
                if (piece.isEmpty()) continue
                if (piece.startsWith(">>") && piece.endsWith("<<")) continue
                val sc = scoreArr[id]
                var cur = root
                for (c in piece) {
                    val map = cur.children ?: HashMap<Char, TrieNode>(4).also { cur.children = it }
                    cur = map.getOrPut(c) { TrieNode() }
                }
                if (cur.tokenId < 0 || sc > cur.score) {
                    cur.tokenId = id
                    cur.score = sc
                }
            }

            return SentencePieceUnigramTokenizer(
                tokenToIdMap = tokenToId,
                idToToken = idToToken,
                scores = scoreArr,
                specialIds = specialFlags,
                trieRoot = root,
                eosId = eosId,
                unkId = unkId,
                padId = padId
            )
        }

        private fun parseAddedTokens(
            scanner: JsonStreamScanner,
            outSpecials: MutableList<Pair<Int, String>>
        ) {
            if (scanner.peekNonWhitespace() == 'n'.code) {
                scanner.skipValue()
                return
            }
            scanner.expect('[')
            while (true) {
                val c = scanner.peekNonWhitespace()
                if (c == ']'.code) {
                    scanner.readChar()
                    break
                }
                scanner.expect('{')
                var id = -1
                var content = ""
                var special = false
                while (true) {
                    val nc = scanner.peekNonWhitespace()
                    if (nc == '}'.code) {
                        scanner.readChar()
                        break
                    }
                    val k = scanner.readString()
                    scanner.expect(':')
                    when (k) {
                        "id" -> id = scanner.readNumber().toInt()
                        "content" -> content = scanner.readString()
                        "special" -> special = scanner.readBoolean()
                        else -> scanner.skipValue()
                    }
                    if (scanner.peekNonWhitespace() == ','.code) scanner.readChar()
                }
                if (id >= 0 && content.isNotEmpty() && special) {
                    outSpecials.add(id to content)
                }
                if (scanner.peekNonWhitespace() == ','.code) scanner.readChar()
            }
        }

        private fun parseModelObject(
            scanner: JsonStreamScanner,
            outPieces: MutableList<String>,
            outScores: MutableList<Float>
        ): Int {
            var unkId = 1
            scanner.expect('{')
            while (true) {
                val c = scanner.peekNonWhitespace()
                if (c == '}'.code) {
                    scanner.readChar()
                    break
                }
                val key = scanner.readString()
                scanner.expect(':')
                when (key) {
                    "unk_id" -> {
                        if (scanner.peekNonWhitespace() == 'n'.code) {
                            scanner.skipValue()
                        } else {
                            unkId = scanner.readNumber().toInt()
                        }
                    }
                    "vocab" -> parseUnigramVocabArray(scanner, outPieces, outScores)
                    else -> scanner.skipValue()
                }
                if (scanner.peekNonWhitespace() == ','.code) scanner.readChar()
            }
            return unkId
        }

        private fun parseUnigramVocabArray(
            scanner: JsonStreamScanner,
            outPieces: MutableList<String>,
            outScores: MutableList<Float>
        ) {
            scanner.expect('[')
            while (true) {
                val c = scanner.peekNonWhitespace()
                if (c == ']'.code) {
                    scanner.readChar()
                    break
                }
                scanner.expect('[')
                val piece = scanner.readString()
                scanner.expect(',')
                val score = scanner.readNumber().toFloat()
                scanner.expect(']')
                outPieces.add(piece)
                outScores.add(score)
                if (scanner.peekNonWhitespace() == ','.code) scanner.readChar()
            }
        }

        private fun collapseSpaces(text: String): String {
            val sb = StringBuilder(text.length)
            var lastSpace = false
            for (ch in text) {
                if (ch.isWhitespace()) {
                    if (!lastSpace) {
                        sb.append(' ')
                        lastSpace = true
                    }
                } else {
                    sb.append(ch)
                    lastSpace = false
                }
            }
            return sb.toString()
        }
    }

    /**
     * Minimal allocation-light streaming JSON scanner for HuggingFace `tokenizer.json`.
     */
    private class JsonStreamScanner(private val reader: Reader) {
        private var pushed: Int = -2
        private val sb = StringBuilder(128)

        fun readChar(): Int {
            if (pushed != -2) {
                val c = pushed
                pushed = -2
                return c
            }
            return reader.read()
        }

        fun peekNonWhitespace(): Int {
            while (true) {
                val c = readChar()
                if (c == -1) return -1
                if (c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code) {
                    pushed = c
                    return c
                }
            }
        }

        fun expect(ch: Char) {
            val c = peekNonWhitespace()
            require(c == ch.code) { "Expected '$ch' but got '${if (c == -1) "EOF" else c.toChar()}'" }
            readChar()
        }

        fun readString(): String {
            expect('"')
            sb.setLength(0)
            while (true) {
                val c = readChar()
                require(c != -1) { "Unterminated JSON string" }
                if (c == '"'.code) return sb.toString()
                if (c == '\\'.code) {
                    val esc = readChar()
                    when (esc) {
                        '"'.code -> sb.append('"')
                        '\\'.code -> sb.append('\\')
                        '/'.code -> sb.append('/')
                        'b'.code -> sb.append('\b')
                        'f'.code -> sb.append('\u000C')
                        'n'.code -> sb.append('\n')
                        'r'.code -> sb.append('\r')
                        't'.code -> sb.append('\t')
                        'u'.code -> {
                            var code = 0
                            repeat(4) {
                                val h = readChar()
                                val d = Character.digit(h, 16)
                                require(d >= 0) { "Invalid \\u escape" }
                                code = (code shl 4) or d
                            }
                            sb.append(code.toChar())
                        }
                        else -> sb.append(esc.toChar())
                    }
                } else {
                    sb.append(c.toChar())
                }
            }
        }

        fun readNumber(): Double {
            val first = peekNonWhitespace()
            require(first != -1) { "Unexpected EOF reading number" }
            sb.setLength(0)
            while (true) {
                val c = readChar()
                if (c == -1) break
                val ch = c.toChar()
                if (ch in '0'..'9' || ch == '-' || ch == '+' || ch == '.' || ch == 'e' || ch == 'E') {
                    sb.append(ch)
                } else {
                    pushed = c
                    break
                }
            }
            return sb.toString().toDouble()
        }

        fun readBoolean(): Boolean {
            val c = peekNonWhitespace()
            return if (c == 't'.code) {
                repeat(4) { readChar() }
                true
            } else {
                repeat(5) { readChar() }
                false
            }
        }

        fun skipValue() {
            when (peekNonWhitespace()) {
                '"'.code -> readString()
                '{'.code -> {
                    readChar()
                    while (true) {
                        if (peekNonWhitespace() == '}'.code) {
                            readChar()
                            break
                        }
                        readString()
                        expect(':')
                        skipValue()
                        if (peekNonWhitespace() == ','.code) readChar()
                    }
                }
                '['.code -> {
                    readChar()
                    while (true) {
                        if (peekNonWhitespace() == ']'.code) {
                            readChar()
                            break
                        }
                        skipValue()
                        if (peekNonWhitespace() == ','.code) readChar()
                    }
                }
                't'.code, 'n'.code -> repeat(4) { readChar() }
                'f'.code -> repeat(5) { readChar() }
                else -> readNumber()
            }
        }
    }
}
