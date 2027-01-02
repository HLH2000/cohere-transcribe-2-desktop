package com.cohere.transcribe.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Vocabulary loader, v2 prompt builder, and byte-fallback UTF-8 decoder for Cohere Transcribe 2.0.
 */
class CohereTokenizer(
    private val tokenToId: Map<String, Int>,
    private val idToToken: Array<String>
) {
    val vocabSize: Int get() = idToToken.size
    val eosId: Int = tokenToId[EOS_TOKEN]
        ?: error("Missing required EOS token '$EOS_TOKEN' in tokens.txt")
    val noSpeechId: Int? = tokenToId[NO_SPEECH_TOKEN]

    fun tokenId(token: String): Int {
        return tokenToId[token]
            ?: error("Missing required token '$token' in tokens.txt")
    }

    /**
     * Builds the 6-token Cohere Transcribe 2.0 prompt:
     * `▁`, `<|startofcontext|>`, `<|startoftranscript|>`, `<|pnc|>`, `<|{mode}|>`, `<|{lang}|>`
     * where `auto` maps to `<|unklang|>`.
     */
    fun buildV2PromptIds(
        language: CohereLanguage,
        mode: TranscriptMode = TranscriptMode.CLEAN
    ): LongArray {
        val langTag = when (language) {
            CohereLanguage.AUTO -> "unklang"
            CohereLanguage.LA -> "it"
            else -> language.code
        }
        val tokens = listOf(
            "▁",
            "<|startofcontext|>",
            "<|startoftranscript|>",
            "<|pnc|>",
            "<|${mode.tokenName}|>",
            "<|$langTag|>"
        )
        return LongArray(tokens.size) { i -> tokenId(tokens[i]).toLong() }
    }

    /**
     * Decodes generated token IDs into UTF-8 text, skipping special tokens and reconstructing
     * SentencePiece byte-fallback sequences (`<0xE4><0xB8><0xAD>` -> `中`).
     */
    fun decodeIds(ids: List<Int>): String {
        if (ids.isEmpty()) return ""
        val sb = StringBuilder(ids.size * 4)
        for (id in ids) {
            if (id !in idToToken.indices) continue
            val tok = idToToken[id]
            if (tok.isEmpty()) continue
            if (tok.startsWith("<|") && tok.endsWith("|>")) continue
            if (tok == "<unk>" || tok == "<pad>") continue
            sb.append(tok)
        }
        val joined = sb.toString()

        val bytes = ByteArrayOutputStream(joined.length * 2)
        var pos = 0
        for (match in BYTE_TOKEN_REGEX.findAll(joined)) {
            if (match.range.first > pos) {
                bytes.write(joined.substring(pos, match.range.first).toByteArray(Charsets.UTF_8))
            }
            val byteVal = match.groupValues[1].toInt(16)
            bytes.write(byteVal)
            pos = match.range.last + 1
        }
        if (pos < joined.length) {
            bytes.write(joined.substring(pos).toByteArray(Charsets.UTF_8))
        }

        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        var text = decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        text = text.replace('\u2581', ' ')
        return if (text.startsWith(' ')) text.substring(1) else text
    }

    companion object {
        const val EOS_TOKEN = "<|endoftext|>"
        const val NO_SPEECH_TOKEN = "<|nospeech|>"
        private val BYTE_TOKEN_REGEX = Regex("<0x([0-9A-Fa-f]{2})>")

        fun fromFile(tokensFile: File): CohereTokenizer {
            require(tokensFile.isFile) { "tokens.txt not found: ${tokensFile.absolutePath}" }
            return tokensFile.inputStream().buffered().use(::fromStream)
        }

        fun fromStream(inputStream: InputStream): CohereTokenizer {
            val tokenToId = LinkedHashMap<String, Int>(16_384)
            var maxId = -1
            inputStream.bufferedReader(Charsets.UTF_8).forEachLine { rawLine ->
                val line = rawLine.trimEnd('\r', '\n')
                if (line.isBlank()) return@forEachLine
                val splitIdx = line.lastIndexOf(' ')
                if (splitIdx <= 0 || splitIdx >= line.lastIndex) return@forEachLine
                val token = line.substring(0, splitIdx)
                val id = line.substring(splitIdx + 1).trim().toIntOrNull() ?: return@forEachLine
                tokenToId[token] = id
                if (id > maxId) maxId = id
            }
            require(maxId >= 0) { "Empty or invalid tokens.txt" }
            val idToToken = Array(maxId + 1) { "" }
            for ((token, id) in tokenToId) {
                if (id in idToToken.indices) {
                    idToToken[id] = token
                }
            }
            return CohereTokenizer(tokenToId, idToToken)
        }
    }
}
