package com.sinodrill.app.core.unicode

import java.text.Normalizer

object PinyinNormalizer {
    private val EXTRA_MAP = mapOf(
        'ɡ' to "g", // U+0261 Latin small letter script g used in Shuowen dataset
        'ü' to "v",
        'ǖ' to "v",
        'ǘ' to "v",
        'ǚ' to "v",
        'ǜ' to "v",
        'ā' to "a", 'á' to "a", 'ǎ' to "a", 'à' to "a",
        'ē' to "e", 'é' to "e", 'ě' to "e", 'è' to "e",
        'ī' to "i", 'í' to "i", 'ǐ' to "i", 'ì' to "i",
        'ō' to "o", 'ó' to "o", 'ǒ' to "o", 'ò' to "o",
        'ū' to "u", 'ú' to "u", 'ǔ' to "u", 'ù' to "u",
        'ń' to "n", 'ň' to "n", 'ǹ' to "n",
        'ḿ' to "m"
    )

    private val DIACRITIC_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    /**
     * Normalizes tone-marked Mandarin pinyin into lowercase ASCII (e.g. "zhōnɡ" -> "zhong").
     * Also returns an "u" alias whenever "v" (ü) appears so both "lv" and "lu" queries match.
     */
    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw.lowercase()) {
            val mapped = EXTRA_MAP[ch]
            if (mapped != null) {
                sb.append(mapped)
            } else {
                sb.append(ch)
            }
        }
        val nfd = Normalizer.normalize(sb.toString(), Normalizer.Form.NFD)
        val stripped = DIACRITIC_REGEX.matcher(nfd).replaceAll("")
        val clean = NON_ALNUM_REGEX.matcher(stripped).replaceAll(" ")
        val primary = MULTI_SPACE_REGEX.matcher(clean).replaceAll(" ").trim()
        if (primary.isEmpty()) return ""
        return if ('v' in primary) {
            "$primary ${primary.replace('v', 'u')}".trim()
        } else {
            primary
        }
    }

    /**
     * Checks if the input query looks like ASCII pinyin (letters + optional spaces).
     */
    fun isAsciiPinyinQuery(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.all { it in 'a'..'z' || it in 'A'..'Z' || it == 'ü' || it == 'Ü' || it == ' ' }
    }

    /**
     * Builds space-tokenized search text suitable for SQLite FTS4 unicode61 tokenizer,
     * emitting individual CJK code points alongside intact headwords, normalized pinyin,
     * traditional forms, radicals, and gloss fragments.
     */
    fun buildFtsSearchText(
        headword: String,
        tradForms: List<String>,
        pinyins: List<String>,
        radical: String,
        glossParts: List<String>,
        sourceWorks: List<String> = emptyList()
    ): String {
        val tokens = LinkedHashSet<String>()
        fun addTextAndCjkChars(text: String) {
            val clean = UnicodeSpan.normalizeDisplayCjk(text).trim()
            if (clean.isEmpty()) return
            tokens.add(clean)
            var idx = 0
            while (idx < clean.length) {
                val cp = clean.codePointAt(idx)
                val count = Character.charCount(cp)
                if (Character.isIdeographic(cp)) {
                    tokens.add(String(Character.toChars(cp)))
                }
                idx += count
            }
        }

        addTextAndCjkChars(headword)
        tradForms.forEach { addTextAndCjkChars(it) }
        addTextAndCjkChars(radical)
        pinyins.forEach { py ->
            val norm = normalize(py)
            if (norm.isNotEmpty()) {
                norm.split(' ').filter { it.isNotBlank() }.forEach { tokens.add(it) }
            }
        }
        glossParts.take(8).forEach { addTextAndCjkChars(it) }
        sourceWorks.distinct().take(6).forEach { addTextAndCjkChars(it) }

        return tokens.joinToString(" ")
    }
}
