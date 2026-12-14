package com.sinodrill.app.core.unicode

import com.sinodrill.app.core.model.ContextPinyinItem
import com.sinodrill.app.core.model.PassageAnnotation

data class CodePointSliceResult(
    val codePointChars: List<String>,
    val prefix: String,
    val slice: String,
    val suffix: String,
    val utf16Start: Int,
    val utf16End: Int
)

data class RenderedCharToken(
    val index: Int,
    val char: String,
    val isHighlighted: Boolean,
    val pinyin: String? = null,
    val pinyinNote: String? = null
)

data class PassageTextSegment(
    val text: String,
    val annotation: PassageAnnotation? = null,
    val key: String
)

object UnicodeSpan {
    /**
     * Converts a 0-based Unicode code-point index into a safe UTF-16 char offset using
     * [Character.offsetByCodePoints] so CJK Extension B/C/D surrogate pairs never misalign.
     */
    fun codePointOffsetToUtf16(text: String, codePointIndex: Int): Int {
        val totalCodePoints = text.codePointCount(0, text.length)
        val clamped = codePointIndex.coerceIn(0, totalCodePoints)
        return Character.offsetByCodePoints(text, 0, clamped)
    }

    fun toCodePointChars(text: String): List<String> {
        val total = text.codePointCount(0, text.length)
        val out = ArrayList<String>(total)
        var utf16 = 0
        while (utf16 < text.length) {
            val cp = text.codePointAt(utf16)
            val charCount = Character.charCount(cp)
            out.add(text.substring(utf16, utf16 + charCount))
            utf16 += charCount
        }
        return out
    }

    /**
     * Slices [text] strictly by 0-based half-open Unicode code-point span `[start, end)`
     * using [Character.offsetByCodePoints].
     */
    fun sliceByCodePoints(text: String, startCp: Int, endCp: Int): CodePointSliceResult {
        val totalCp = text.codePointCount(0, text.length)
        val safeStartCp = startCp.coerceIn(0, totalCp)
        val safeEndCp = endCp.coerceIn(safeStartCp, totalCp)
        val utf16Start = Character.offsetByCodePoints(text, 0, safeStartCp)
        val utf16End = Character.offsetByCodePoints(text, 0, safeEndCp)
        return CodePointSliceResult(
            codePointChars = toCodePointChars(text),
            prefix = text.substring(0, utf16Start),
            slice = text.substring(utf16Start, utf16End),
            suffix = text.substring(utf16End),
            utf16Start = utf16Start,
            utf16End = utf16End
        )
    }

    fun sliceByCodePoints(text: String, span: List<Int>): CodePointSliceResult {
        val s = span.getOrElse(0) { 0 }
        val e = span.getOrElse(1) { s }
        return sliceByCodePoints(text, s, e)
    }

    fun tokenizeSentenceWithRuby(
        text: String,
        highlightSpan: List<Int>? = null,
        contextPinyin: List<ContextPinyinItem> = emptyList()
    ): List<RenderedCharToken> {
        val chars = toCodePointChars(text)
        val pinyinMap = HashMap<Int, ContextPinyinItem>()
        for (item in contextPinyin) {
            if (item.index in chars.indices && chars[item.index] == item.char) {
                pinyinMap[item.index] = item
            }
        }
        val start = highlightSpan?.getOrNull(0)?.coerceAtLeast(0) ?: -1
        val end = highlightSpan?.getOrNull(1)?.coerceAtMost(chars.size) ?: -1

        return chars.mapIndexed { idx, ch ->
            val py = pinyinMap[idx]
            RenderedCharToken(
                index = idx,
                char = ch,
                isHighlighted = highlightSpan != null && idx in start until end,
                pinyin = py?.pinyin,
                pinyinNote = py?.note
            )
        }
    }

    fun segmentParagraphAnnotations(
        paraIndex: Int,
        text: String,
        annotations: List<PassageAnnotation>
    ): List<PassageTextSegment> {
        val totalCp = text.codePointCount(0, text.length)
        val sorted = annotations.sortedBy { it.span.getOrElse(0) { 0 } }
        val segments = mutableListOf<PassageTextSegment>()
        var cursorCp = 0

        sorted.forEachIndexed { idx, ann ->
            val rawStart = ann.span.getOrElse(0) { 0 }
            val rawEnd = ann.span.getOrElse(1) { rawStart }
            val start = rawStart.coerceAtLeast(cursorCp).coerceAtMost(totalCp)
            val end = rawEnd.coerceAtLeast(start).coerceAtMost(totalCp)
            if (start > cursorCp) {
                val plain = sliceByCodePoints(text, cursorCp, start).slice
                segments.add(
                    PassageTextSegment(
                        text = plain,
                        annotation = null,
                        key = "plain_${paraIndex}_$cursorCp"
                    )
                )
            }
            if (end > start) {
                val annText = sliceByCodePoints(text, start, end).slice
                segments.add(
                    PassageTextSegment(
                        text = annText,
                        annotation = ann,
                        key = "ann_${paraIndex}_${start}_$idx"
                    )
                )
                cursorCp = end
            }
        }

        if (cursorCp < totalCp) {
            val tail = sliceByCodePoints(text, cursorCp, totalCp).slice
            segments.add(
                PassageTextSegment(
                    text = tail,
                    annotation = null,
                    key = "plain_${paraIndex}_$cursorCp"
                )
            )
        }
        return segments
    }

    private val RARE_RADICAL_FALLBACKS = mapOf(
        0x20B1E to "廾", // 𠬞
        0x28E0F to "阜", // 𨸏
        0x26951 to "臼", // 𦥑
        0x2A7B6 to "白"  // 𪞶
    )

    private const val KANGXI_TO_CJK =
        "一丨丶丿乙亅二亠人儿入八冂冖氷几凵刀力勹匕匚匸十卜卩厂厶又" +
            "口囗土士夂夊夕大女子宀寸小尢尸屮山巛工己巾干幺广廴廾弋弓彐彡彳" +
            "心戈戶手支攴文斗斤方无日曰月木欠止歹殳毋比毛氏气水火爪父爻爿片牙牛犬" +
            "玄玉瓜瓦甘生用田疋疒癶白皮皿目矛矢石示禸禾穴立" +
            "竹米糸缶网羊羽老而耒耳聿肉臣自至臼舌舛舟艮色艸虍虫血行衣襾" +
            "見角言谷豆豕豸貝赤走足身車辛辰辵邑酉釆里" +
            "金長門阜隶隹雨靑非面革韋韭音頁風飛食首香" +
            "馬骨高髟鬥鬯鬲鬼魚鳥鹵鹿麥麻黃黍黑黹黽鼎鼓鼠鼻齊齒龍龜龠"

    private val IDC_DESCRIPTORS: Map<Int, Pair<String, Int>> = mapOf(
        0x2FF0 to ("左右结构" to 2), // ⿰
        0x2FF1 to ("上下结构" to 2), // ⿱
        0x2FF2 to ("左中右结构" to 3), // ⿲
        0x2FF3 to ("上中下结构" to 3), // ⿳
        0x2FF4 to ("全包围结构" to 2), // ⿴
        0x2FF5 to ("上三包围" to 2), // ⿵
        0x2FF6 to ("下三包围" to 2), // ⿶
        0x2FF7 to ("左三包围" to 2), // ⿷
        0x2FF8 to ("左上包围" to 2), // ⿸
        0x2FF9 to ("右上包围" to 2), // ⿹
        0x2FFA to ("左下包围" to 2), // ⿺
        0x2FFB to ("镶嵌结构" to 2)  // ⿻
    )

    private data class IdsParseNode(val text: String, val next: Int, val isComposite: Boolean)

    /**
     * Formats Ideographic Description Sequences (e.g. `⿰亻爱`) into human-readable Chinese
     * structural descriptions (e.g. `左右结构：亻 + 爱`), falling back cleanly for plain components.
     */
    fun formatIdsStructure(rawIds: String): String {
        val clean = rawIds.trim()
        if (clean.isEmpty()) return ""
        val chars = toCodePointChars(clean)

        fun parseNode(pos: Int): IdsParseNode {
            if (pos >= chars.size) return IdsParseNode("", pos, false)
            val ch = chars[pos]
            val cp = ch.codePointAt(0)
            val desc = IDC_DESCRIPTORS[cp]
            if (desc == null) {
                val norm = normalizeDisplayCjk(ch).trim().ifEmpty { ch }
                return IdsParseNode(norm, pos + 1, false)
            }
            val (label, arity) = desc
            val children = ArrayList<String>(arity)
            var cursor = pos + 1
            for (k in 0 until arity) {
                if (cursor >= chars.size) break
                val child = parseNode(cursor)
                if (child.text.isNotEmpty()) {
                    children.add(if (child.isComposite) "(${child.text})" else child.text)
                }
                cursor = child.next
            }
            return if (pos == 0) {
                val txt = if (children.isNotEmpty()) "$label：${children.joinToString(" + ")}" else label
                IdsParseNode(txt, cursor, true)
            } else {
                val txt = if (children.isNotEmpty()) children.joinToString("+") else label
                IdsParseNode(txt, cursor, false)
            }
        }

        val firstCp = chars.first().codePointAt(0)
        if (firstCp !in IDC_DESCRIPTORS) {
            return normalizeDisplayCjk(clean)
        }
        return parseNode(0).text
    }

    /**
     * Normalizes Ext-B Shuowen radicals, Kangxi radicals (`U+2F00..U+2FD5`), and IDS operators
     * (`U+2FF0..U+2FFB`) for display so Android fonts never render missing-glyph boxes (`▯`).
     */
    fun normalizeDisplayCjk(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        var offset = 0
        while (offset < raw.length) {
            val cp = raw.codePointAt(offset)
            val charCount = Character.charCount(cp)
            when {
                cp in RARE_RADICAL_FALLBACKS -> sb.append(RARE_RADICAL_FALLBACKS.getValue(cp))
                cp in 0x2F00..0x2FD5 -> {
                    val idx = cp - 0x2F00
                    sb.append(if (idx in KANGXI_TO_CJK.indices) KANGXI_TO_CJK[idx] else " ")
                }
                cp in 0x2FF0..0x2FFB -> Unit // omit IDS structural operators like ⿱/⿰ from display
                else -> sb.appendCodePoint(cp)
            }
            offset += charCount
        }
        return sb.toString()
    }
}
