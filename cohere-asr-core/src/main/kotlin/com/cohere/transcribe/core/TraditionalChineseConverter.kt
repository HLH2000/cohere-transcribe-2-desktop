package com.cohere.transcribe.core

import java.io.InputStream

/**
 * Pure Kotlin two-stage OpenCC-compatible Simplified-to-Taiwan-Traditional Chinese converter.
 *
 * Stage 1: Longest-match Trie over STPhrases + STCharacters (Simplified -> Traditional).
 * Stage 2: Longest-match Trie over TWPhrases (optional) + TWVariants (Traditional -> Taiwan variant).
 */
class TraditionalChineseConverter private constructor(
    private val stage1Trie: TrieNode,
    private val stage2Trie: TrieNode?
) {
    fun convert(input: String): String {
        if (input.isEmpty()) return input
        val normalized = collapseCjkInternalSpaces(input)
        val stage1 = applyTrie(normalized, stage1Trie)
        return if (stage2Trie != null) applyTrie(stage1, stage2Trie) else stage1
    }

    private fun applyTrie(text: String, root: TrieNode): String {
        val len = text.length
        val out = StringBuilder(len)
        var i = 0
        while (i < len) {
            var node: TrieNode? = root
            var matchValue: String? = null
            var matchEnd = i
            var j = i
            while (j < len && node != null) {
                val cp = text.codePointAt(j)
                val next = node.children?.get(cp) ?: break
                j += Character.charCount(cp)
                if (next.value != null) {
                    matchValue = next.value
                    matchEnd = j
                }
                node = next
            }
            if (matchValue != null) {
                out.append(matchValue)
                i = matchEnd
            } else {
                val cp = text.codePointAt(i)
                out.appendCodePoint(cp)
                i += Character.charCount(cp)
            }
        }
        return out.toString()
    }

    private class TrieNode {
        var children: HashMap<Int, TrieNode>? = null
        var value: String? = null

        fun insert(key: String, target: String) {
            var current = this
            var i = 0
            while (i < key.length) {
                val cp = key.codePointAt(i)
                val map = current.children ?: HashMap<Int, TrieNode>(4).also { current.children = it }
                current = map.getOrPut(cp) { TrieNode() }
                i += Character.charCount(cp)
            }
            current.value = target
        }
    }

    companion object {
        /**
         * Strips spurious spaces strictly between adjacent CJK Unified Ideographs (e.g. from OPUS-MT),
         * while preserving all spaces adjacent to Latin, digits, or punctuation (e.g. "Hello 世界").
         */
        fun collapseCjkInternalSpaces(text: String): String {
            if (!text.contains(' ')) return text
            val len = text.length
            val out = StringBuilder(len)
            var i = 0
            while (i < len) {
                val ch = text[i]
                if (ch == ' ') {
                    var j = i
                    while (j < len && text[j] == ' ') j++
                    val prevIsCjk = out.isNotEmpty() && isCjkIdeograph(out.codePointBefore(out.length))
                    val nextIsCjk = j < len && isCjkIdeograph(text.codePointAt(j))
                    if (prevIsCjk && nextIsCjk) {
                        i = j
                        continue
                    }
                }
                val cp = text.codePointAt(i)
                out.appendCodePoint(cp)
                i += Character.charCount(cp)
            }
            return out.toString()
        }

        private fun isCjkIdeograph(cp: Int): Boolean {
            return (cp in 0x3400..0x4DBF) ||
                (cp in 0x4E00..0x9FFF) ||
                (cp in 0xF900..0xFAFF)
        }

        /**
         * Builds a converter from OpenCC dictionary streams.
         * Dictionary precedence within a stage: later streams override earlier entries
         * (load characters first, then phrases so phrase mappings take longest-match precedence).
         */
        fun fromOpenCcStreams(
            stCharacters: InputStream,
            stPhrases: InputStream,
            twVariants: InputStream? = null,
            twPhrases: InputStream? = null
        ): TraditionalChineseConverter {
            val stage1 = TrieNode()
            loadDictionary(stCharacters, stage1)
            loadDictionary(stPhrases, stage1)

            val stage2 = if (twVariants != null || twPhrases != null) {
                TrieNode().also { trie ->
                    if (twVariants != null) loadDictionary(twVariants, trie)
                    if (twPhrases != null) loadDictionary(twPhrases, trie)
                }
            } else {
                null
            }
            return TraditionalChineseConverter(stage1, stage2)
        }

        private fun loadDictionary(inputStream: InputStream, root: TrieNode) {
            inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.forEachLine { rawLine ->
                    val line = rawLine.trim()
                    if (line.isEmpty() || line.startsWith('#')) return@forEachLine
                    val tabIdx = line.indexOf('\t')
                    if (tabIdx <= 0 || tabIdx >= line.lastIndex) return@forEachLine
                    val source = line.substring(0, tabIdx)
                    val targets = line.substring(tabIdx + 1)
                    val spaceIdx = targets.indexOf(' ')
                    val primaryTarget = if (spaceIdx > 0) targets.substring(0, spaceIdx) else targets
                    if (source.isNotEmpty() && primaryTarget.isNotEmpty()) {
                        root.insert(source, primaryTarget)
                    }
                }
            }
        }
    }
}
