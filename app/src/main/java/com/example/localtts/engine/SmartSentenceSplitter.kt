package com.example.localtts.engine

object SmartSentenceSplitter {
    private const val DOT_PLACEHOLDER = '\uE000'
    private val decimalRegex = Regex("""(\d)\.(\d)""")
    private val abbrRegex = Regex(
        """\b(TP|TS|PGS|ThS|BS|GS|KS|CN|Q|P|St|Mr|Mrs|Ms|Dr|Prof|vd|v\.v)\.(?=\s*[A-Za-zÀ-ỹ0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val sentenceBreakRegex = Regex("""(?<=[.!?…])\s+|[\r\n]+""")
    private val clauseBreakRegex = Regex("""(?<=[,;:])\s+""")

    fun split(rawText: String, maxChunkChars: Int = 260): List<String> {
        val cleaned = rawText
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        // Protect decimal / thousand dots and common abbreviations before sentence splitting.
        var protectedText = decimalRegex.replace(cleaned) { "${it.groupValues[1]}$DOT_PLACEHOLDER${it.groupValues[2]}" }
        protectedText = abbrRegex.replace(protectedText) { it.value.replace('.', DOT_PLACEHOLDER) }

        val roughSentences = protectedText
            .split(sentenceBreakRegex)
            .map { it.replace(DOT_PLACEHOLDER, '.').trim() }
            .filter { s -> s.any { it.isLetterOrDigit() } }

        val result = ArrayList<String>(roughSentences.size)
        for (sentence in roughSentences) {
            if (sentence.length <= maxChunkChars) {
                result += sentence
            } else {
                val clauses = sentence.split(clauseBreakRegex)
                for (clause in clauses) {
                    if (clause.length <= maxChunkChars) {
                        if (clause.any { it.isLetterOrDigit() }) result += clause.trim()
                    } else {
                        splitByWords(clause, maxChunkChars, result)
                    }
                }
            }
        }
        return result
    }

    private fun splitByWords(text: String, maxChunkChars: Int, out: MutableList<String>) {
        val words = text.trim().split(Regex("""\s+"""))
        val current = StringBuilder()
        for (w in words) {
            if (current.isNotEmpty() && current.length + 1 + w.length > maxChunkChars) {
                out += current.toString()
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(w)
        }
        if (current.isNotEmpty()) out += current.toString()
    }
}

fun FloatArray.toPcm16Le(): ByteArray {
    val out = ByteArray(size * 2)
    for (i in indices) {
        val sample = (this[i].coerceIn(-1f, 1f) * 32767f).toInt()
        out[2 * i] = (sample and 0xFF).toByte()
        out[2 * i + 1] = ((sample ushr 8) and 0xFF).toByte()
    }
    return out
}
