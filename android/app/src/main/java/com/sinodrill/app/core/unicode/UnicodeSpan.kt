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
}
