package com.cohere.transcribe.desktop.translate

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.Reader
import java.text.Normalizer

/**
 * Memory-efficient, zero-AST HuggingFace `tokenizer.json` BPE tokenizer supporting
 * Meta NLLB-200 (`256,206` vocab, `514,098` merges) and M2M100 (`128,112` vocab).
 *
 * Uses a primitive open-addressing hash table ([LongIntRankMap]) for merge pair ranks
 * so loading 514k BPE merges allocates zero boxed `Long`/`Integer` objects on the JVM heap.
 */
class HuggingFaceBpeTokenizer private constructor(
    private val tokenToIdMap: HashMap<String, Int>,
    private val idToToken: Array<String?>,
    private val mergeRanks: LongIntRankMap,
    private val specialIds: BooleanArray,
    val unkId: Int,
    val bosId: Int,
    val padId: Int,
    val eosId: Int
) {
    val vocabSize: Int get() = idToToken.size

    fun tokenToId(token: String): Int? = tokenToIdMap[token]

    fun idToToken(id: Int): String? = if (id in idToToken.indices) idToToken[id] else null

    fun isSpecialId(id: Int): Boolean = id in specialIds.indices && specialIds[id]

    /**
     * Encodes raw text into subword token IDs (without BOS/EOS or language prefix/suffix).
     * Applies NFKC normalization, whitespace collapsing, and SentencePiece Metaspace (`\u2581`).
     */
    fun encode(text: String): IntArray {
        if (text.isBlank()) return IntArray(0)
        val normalized = collapseSpaces(Normalizer.normalize(text, Normalizer.Form.NFKC)).trim()
        if (normalized.isEmpty()) return IntArray(0)

        // SentencePiece Metaspace: prefix with '▁' and replace spaces with '▁', splitting before each '▁'
        val out = IntArrayList(normalized.length + 8)
        var i = 0
        val n = normalized.length
        while (i < n) {
            // Skip any leading spaces (already collapsed)
            while (i < n && normalized[i] == ' ') i++
            if (i >= n) break
            val start = i
            while (i < n && normalized[i] != ' ') i++
            val word = METASPACE_CHAR + normalized.substring(start, i)
            encodeMetaspacePiece(word, out)
        }
        return out.toArray()
    }

    private fun encodeMetaspacePiece(piece: String, out: IntArrayList) {
        // Fast path: whole piece is already a single vocabulary token
        val directId = tokenToIdMap[piece]
        if (directId != null) {
            out.add(directId)
            return
        }

        // Split into Unicode code points (handles supplementary emoji / CJK Extension B properly)
        val symbols = ArrayList<String>(piece.length)
        var offset = 0
        while (offset < piece.length) {
            val cp = piece.codePointAt(offset)
            val charCount = Character.charCount(cp)
            symbols.add(piece.substring(offset, offset + charCount))
            offset += charCount
        }
        if (symbols.size == 1) {
            out.add(tokenToIdMap[symbols[0]] ?: unkId)
            return
        }

        while (symbols.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestIdx = -1
            for (idx in 0 until symbols.size - 1) {
                val leftId = tokenToIdMap[symbols[idx]] ?: -1
                val rightId = tokenToIdMap[symbols[idx + 1]] ?: -1
                if (leftId >= 0 && rightId >= 0) {
                    val rank = mergeRanks.get(leftId, rightId)
                    if (rank >= 0 && rank < bestRank) {
                        bestRank = rank
                        bestIdx = idx
                    }
                }
            }
            if (bestIdx < 0) break
            val merged = symbols[bestIdx] + symbols[bestIdx + 1]
            symbols[bestIdx] = merged
            symbols.removeAt(bestIdx + 1)
        }

        for (sym in symbols) {
            out.add(tokenToIdMap[sym] ?: unkId)
        }
    }

    /**
     * Decodes generated token IDs into clean text, skipping special & language tag tokens.
     */
    fun decode(ids: IntArray, startIndex: Int = 0, endIndex: Int = ids.size): String {
        if (startIndex >= endIndex) return ""
        val sb = StringBuilder((endIndex - startIndex) * 4)
        for (idx in startIndex until endIndex) {
            val id = ids[idx]
            if (id <= 3 || isSpecialId(id)) continue
            val piece = idToToken(id) ?: continue
            sb.append(piece)
        }
        return sb.toString().replace(METASPACE_CHAR, ' ').trim()
    }

    fun decode(ids: List<Int>): String {
        if (ids.isEmpty()) return ""
        val sb = StringBuilder(ids.size * 4)
        for (id in ids) {
            if (id <= 3 || isSpecialId(id)) continue
            val piece = idToToken(id) ?: continue
            sb.append(piece)
        }
        return sb.toString().replace(METASPACE_CHAR, ' ').trim()
    }

    private fun collapseSpaces(s: String): String {
        if (!s.contains("  ") && !s.contains('\n') && !s.contains('\t') && !s.contains('\r')) {
            return s
        }
        val sb = StringBuilder(s.length)
        var prevSpace = false
        for (ch in s) {
            val isWs = ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r'
            if (isWs) {
                if (!prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else {
                sb.append(ch)
                prevSpace = false
            }
        }
        return sb.toString()
    }

    private class IntArrayList(initialCapacity: Int) {
        private var data = IntArray(initialCapacity.coerceAtLeast(8))
        var size: Int = 0
            private set

        fun add(value: Int) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        fun toArray(): IntArray = data.copyOf(size)
    }

    /**
     * Open-addressing hash map from `(leftTokenId, rightTokenId)` packed into a `Long` to BPE merge rank.
     */
    internal class LongIntRankMap(expectedEntries: Int) {
        private val capacity: Int = highestPowerOfTwoAtLeast(((expectedEntries * 4L) / 3L + 16L).toInt().coerceAtLeast(64))
        private val mask: Int = capacity - 1
        private val keys = LongArray(capacity) { EMPTY_KEY }
        private val values = IntArray(capacity)

        fun putIfAbsent(leftId: Int, rightId: Int, rank: Int) {
            val key = pack(leftId, rightId)
            var slot = mix(key) and mask
            while (true) {
                val existing = keys[slot]
                if (existing == EMPTY_KEY) {
                    keys[slot] = key
                    values[slot] = rank
                    return
                }
                if (existing == key) return
                slot = (slot + 1) and mask
            }
        }

        fun get(leftId: Int, rightId: Int): Int {
            val key = pack(leftId, rightId)
            var slot = mix(key) and mask
            while (true) {
                val existing = keys[slot]
                if (existing == EMPTY_KEY) return -1
                if (existing == key) return values[slot]
                slot = (slot + 1) and mask
            }
        }

        companion object {
            private const val EMPTY_KEY = -1L

            private fun pack(leftId: Int, rightId: Int): Long {
                return (leftId.toLong() shl 32) or (rightId.toLong() and 0xFFFFFFFFL)
            }

            private fun mix(k: Long): Int {
                var h = k xor (k ushr 33)
                h *= -0xae502812aa7333L
                h = h xor (h ushr 33)
                return h.toInt()
            }

            private fun highestPowerOfTwoAtLeast(n: Int): Int {
                var v = 1
                while (v < n && v < (1 shl 20) * 2) {
                    v = v shl 1
                }
                return v
            }
        }
    }

    companion object {
        private const val METASPACE_CHAR = '\u2581'

        /**
         * Streams `tokenizer.json` directly from disk without building a full JSON DOM tree.
         */
        fun fromFile(tokenizerJsonFile: File): HuggingFaceBpeTokenizer {
            require(tokenizerJsonFile.isFile) { "找不到 tokenizer.json: ${tokenizerJsonFile.absolutePath}" }
            BufferedReader(InputStreamReader(FileInputStream(tokenizerJsonFile), Charsets.UTF_8), 131_072).use { reader ->
                return parseFromReader(reader)
            }
        }

        internal fun parseFromReader(reader: Reader): HuggingFaceBpeTokenizer {
            val lexer = MiniJsonLexer(reader)
            val vocabMap = HashMap<String, Int>(262_144)
            val addedList = ArrayList<Triple<Int, String, Boolean>>(512)
            val rawMerges = ArrayList<String>(524_288)
            var maxId = 3

            lexer.expectChar('{')
            while (true) {
                val ch = lexer.peekNonWs()
                if (ch == '}') {
                    lexer.readNonWs()
                    break
                }
                val topKey = lexer.readString()
                lexer.expectChar(':')
                when (topKey) {
                    "added_tokens" -> {
                        lexer.expectChar('[')
                        while (lexer.peekNonWs() != ']') {
                            lexer.expectChar('{')
                            var id = -1
                            var content = ""
                            var special = false
                            while (lexer.peekNonWs() != '}') {
                                val k = lexer.readString()
                                lexer.expectChar(':')
                                when (k) {
                                    "id" -> id = lexer.readInt()
                                    "content" -> content = lexer.readString()
                                    "special" -> special = lexer.readBoolean()
                                    else -> lexer.skipValue()
                                }
                                if (lexer.peekNonWs() == ',') lexer.readNonWs()
                            }
                            lexer.expectChar('}')
                            if (id >= 0 && content.isNotEmpty()) {
                                addedList.add(Triple(id, content, special))
                                if (id > maxId) maxId = id
                            }
                            if (lexer.peekNonWs() == ',') lexer.readNonWs()
                        }
                        lexer.expectChar(']')
                    }
                    "model" -> {
                        lexer.expectChar('{')
                        while (lexer.peekNonWs() != '}') {
                            val mk = lexer.readString()
                            lexer.expectChar(':')
                            when (mk) {
                                "vocab" -> {
                                    lexer.expectChar('{')
                                    while (lexer.peekNonWs() != '}') {
                                        val token = lexer.readString()
                                        lexer.expectChar(':')
                                        val id = lexer.readInt()
                                        vocabMap[token] = id
                                        if (id > maxId) maxId = id
                                        if (lexer.peekNonWs() == ',') lexer.readNonWs()
                                    }
                                    lexer.expectChar('}')
                                }
                                "merges" -> {
                                    lexer.expectChar('[')
                                    while (lexer.peekNonWs() != ']') {
                                        val next = lexer.peekNonWs()
                                        if (next == '[') {
                                            // HuggingFace tokenizers >= 0.20 format: ["a", "b"]
                                            lexer.expectChar('[')
                                            val left = lexer.readString()
                                            lexer.expectChar(',')
                                            val right = lexer.readString()
                                            lexer.expectChar(']')
                                            rawMerges.add("$left $right")
                                        } else {
                                            rawMerges.add(lexer.readString())
                                        }
                                        if (lexer.peekNonWs() == ',') lexer.readNonWs()
                                    }
                                    lexer.expectChar(']')
                                }
                                else -> lexer.skipValue()
                            }
                            if (lexer.peekNonWs() == ',') lexer.readNonWs()
                        }
                        lexer.expectChar('}')
                    }
                    else -> lexer.skipValue()
                }
                if (lexer.peekNonWs() == ',') lexer.readNonWs()
            }

            val tableSize = maxId + 1
            val idToToken = arrayOfNulls<String>(tableSize)
            val specialIds = BooleanArray(tableSize)

            for ((tok, id) in vocabMap) {
                if (id in 0 until tableSize) {
                    idToToken[id] = tok
                }
            }
            for ((id, content, special) in addedList) {
                vocabMap[content] = id
                if (id in 0 until tableSize) {
                    idToToken[id] = content
                    if (special) specialIds[id] = true
                }
            }

            val rankMap = LongIntRankMap(rawMerges.size.coerceAtLeast(16))
            for (rank in rawMerges.indices) {
                val m = rawMerges[rank]
                val sp = m.indexOf(' ')
                if (sp <= 0 || sp >= m.length - 1) continue
                val leftId = vocabMap[m.substring(0, sp)] ?: continue
                val rightId = vocabMap[m.substring(sp + 1)] ?: continue
                rankMap.putIfAbsent(leftId, rightId, rank)
            }

            val bosId = vocabMap["<s>"] ?: 0
            val padId = vocabMap["<pad>"] ?: 1
            val eosId = vocabMap["</s>"] ?: 2
            val unkId = vocabMap["<unk>"] ?: 3
            for (sid in intArrayOf(bosId, padId, eosId, unkId)) {
                if (sid in specialIds.indices) specialIds[sid] = true
            }

            return HuggingFaceBpeTokenizer(
                tokenToIdMap = vocabMap,
                idToToken = idToToken,
                mergeRanks = rankMap,
                specialIds = specialIds,
                unkId = unkId,
                bosId = bosId,
                padId = padId,
                eosId = eosId
            )
        }
    }

    private class MiniJsonLexer(private val reader: Reader) {
        private var peeked: Int = -2
        private val sb = StringBuilder(64)

        private fun nextChar(): Int {
            val p = peeked
            if (p != -2) {
                peeked = -2
                return p
            }
            return reader.read()
        }

        private fun peekChar(): Int {
            if (peeked == -2) {
                peeked = reader.read()
            }
            return peeked
        }

        fun peekNonWs(): Char {
            while (true) {
                val c = peekChar()
                if (c < 0) error("Unexpected EOF in tokenizer.json")
                if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) {
                    nextChar()
                } else {
                    return c.toChar()
                }
            }
        }

        fun readNonWs(): Char {
            val ch = peekNonWs()
            nextChar()
            return ch
        }

        fun expectChar(expected: Char) {
            val actual = readNonWs()
            require(actual == expected) { "Expected '$expected' in tokenizer.json but got '$actual'" }
        }

        fun readString(): String {
            expectChar('"')
            sb.setLength(0)
            while (true) {
                val c = nextChar()
                if (c < 0) error("Unterminated string in tokenizer.json")
                val ch = c.toChar()
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    val esc = nextChar()
                    if (esc < 0) error("Unterminated escape in tokenizer.json")
                    when (esc.toChar()) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            var code = 0
                            repeat(4) {
                                val hc = nextChar()
                                val digit = Character.digit(hc, 16)
                                require(digit >= 0) { "Invalid \\u hex digit in tokenizer.json" }
                                code = (code shl 4) or digit
                            }
                            sb.append(code.toChar())
                        }
                        else -> sb.append(esc.toChar())
                    }
                } else {
                    sb.append(ch)
                }
            }
        }

        fun readInt(): Int {
            val first = readNonWs()
            var neg = false
            var acc = 0
            if (first == '-') {
                neg = true
            } else {
                require(first in '0'..'9') { "Expected integer, got '$first'" }
                acc = first - '0'
            }
            while (true) {
                val p = peekChar()
                if (p in '0'.code..'9'.code) {
                    nextChar()
                    acc = acc * 10 + (p - '0'.code)
                } else {
                    break
                }
            }
            return if (neg) -acc else acc
        }

        fun readBoolean(): Boolean {
            val first = readNonWs()
            return when (first) {
                't' -> {
                    repeat(3) { nextChar() }
                    true
                }
                'f' -> {
                    repeat(4) { nextChar() }
                    false
                }
                else -> error("Expected boolean, got '$first'")
            }
        }

        fun skipValue() {
            when (val ch = peekNonWs()) {
                '"' -> readString()
                '{' -> {
                    nextChar()
                    var depth = 1
                    while (depth > 0) {
                        when (val c = nextChar()) {
                            -1 -> error("EOF while skipping object")
                            '"'.code -> skipStringBody()
                            '{'.code -> depth++
                            '}'.code -> depth--
                        }
                    }
                }
                '[' -> {
                    nextChar()
                    var depth = 1
                    while (depth > 0) {
                        when (val c = nextChar()) {
                            -1 -> error("EOF while skipping array")
                            '"'.code -> skipStringBody()
                            '['.code -> depth++
                            ']'.code -> depth--
                        }
                    }
                }
                else -> {
                    // number, true, false, null
                    nextChar()
                    while (true) {
                        val p = peekChar()
                        if (p < 0) break
                        val pc = p.toChar()
                        if (pc == ',' || pc == '}' || pc == ']' || pc == ' ' || pc == '\n' || pc == '\r' || pc == '\t') {
                            break
                        }
                        nextChar()
                    }
                }
            }
        }

        private fun skipStringBody() {
            while (true) {
                val c = nextChar()
                if (c < 0 || c == '"'.code) return
                if (c == '\\'.code) nextChar()
            }
        }
    }
}
