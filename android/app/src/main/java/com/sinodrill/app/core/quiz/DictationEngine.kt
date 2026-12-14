package com.sinodrill.app.core.quiz

import com.sinodrill.app.core.model.ErrorProneBlank

sealed interface DictationDiffOp {
    val op: String

    data class Equal(
        val char: String,
        val quoteIndex: Int
    ) : DictationDiffOp {
        override val op: String = "equal"
    }

    data class Substitute(
        val expected: String,
        val actual: String,
        val quoteIndex: Int
    ) : DictationDiffOp {
        override val op: String = "substitute"
    }

    data class Delete(
        val expected: String,
        val quoteIndex: Int
    ) : DictationDiffOp {
        override val op: String = "delete"
    }

    data class Insert(
        val actual: String
    ) : DictationDiffOp {
        override val op: String = "insert"
    }
}

data class NormalizedDictationText(
    val text: String,
    val codePoints: List<String>,
    val origIndices: IntArray
)

data class BlankTileGradeResult(
    val wrongBlankCount: Int,
    val isCorrect: Boolean,
    val recommendedRating: Int
)

data class BlindWriteGradeResult(
    val normalizedQuote: String,
    val normalizedInput: String,
    val editDistance: Int,
    val diffOps: List<DictationDiffOp>,
    val nonEqualOps: List<DictationDiffOp>,
    val missedErrorProneBlanks: List<String>,
    val isCorrect: Boolean,
    val recommendedRating: Int
)

/**
 * Pure Kotlin dual-mode contextual dictation ("情境式名篇名句默写") grading and character-level
 * Unicode diff engine matching `docs/QUIZ_ENGINE_SPEC.md` §6.2.
 */
object DictationEngine {

    private val STRIPPED_PUNCTUATION: HashSet<Int> = hashSetOf<Int>().apply {
        val raw = "，。！？、；：“”‘’（）《》〈〉【】—…·,.!?;:\"'()[]<>-_/\\~～"
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            add(cp)
            i += Character.charCount(cp)
        }
    }

    fun normalizeForDictation(input: String): NormalizedDictationText {
        val cps = ArrayList<String>(input.length)
        val orig = ArrayList<Int>(input.length)
        val sb = StringBuilder(input.length)
        var utf16Idx = 0
        var cpIdx = 0
        while (utf16Idx < input.length) {
            val cp = input.codePointAt(utf16Idx)
            val count = Character.charCount(cp)
            val isWs = Character.isWhitespace(cp) || cp == 0x3000
            if (!isWs && cp !in STRIPPED_PUNCTUATION) {
                val ch = input.substring(utf16Idx, utf16Idx + count)
                cps.add(ch)
                orig.add(cpIdx)
                sb.append(ch)
            }
            utf16Idx += count
            cpIdx += 1
        }
        return NormalizedDictationText(
            text = sb.toString(),
            codePoints = cps,
            origIndices = orig.toIntArray()
        )
    }

    fun gradeBlankTiles(
        totalBlanks: Int,
        wrongBlankCount: Int,
        usedHint: Boolean,
        elapsedMs: Long
    ): BlankTileGradeResult {
        val isCorrect = wrongBlankCount == 0
        val rating = when {
            wrongBlankCount == 0 && !usedHint && elapsedMs <= 6_000L -> 4
            wrongBlankCount == 0 && !usedHint -> 3
            wrongBlankCount == 0 && usedHint -> 2
            wrongBlankCount == 1 && totalBlanks >= 3 && !usedHint -> 2
            else -> 1
        }
        return BlankTileGradeResult(
            wrongBlankCount = wrongBlankCount,
            isCorrect = isCorrect,
            recommendedRating = rating
        )
    }

    fun gradeBlindWrite(
        quoteText: String,
        errorProneBlanks: List<ErrorProneBlank>,
        userInput: String,
        usedHint: Boolean,
        elapsedMs: Long
    ): BlindWriteGradeResult {
        val normExpected = normalizeForDictation(quoteText)
        val normActual = normalizeForDictation(userInput)
        val e = normExpected.codePoints
        val a = normActual.codePoints
        val n = e.size
        val m = a.size

        // Standard Levenshtein DP on Unicode code points (match=0, sub=1, del=1, ins=1)
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) dp[i][0] = i
        for (j in 0..m) dp[0][j] = j

        for (i in 1..n) {
            for (j in 1..m) {
                val subCost = dp[i - 1][j - 1] + if (e[i - 1] == a[j - 1]) 0 else 1
                val delCost = dp[i - 1][j] + 1
                val insCost = dp[i][j - 1] + 1
                dp[i][j] = minOf(subCost, delCost, insCost)
            }
        }

        val aligned = ArrayList<DictationDiffOp>(maxOf(n, m) + 4)
        var i = n
        var j = m
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && e[i - 1] == a[j - 1] && dp[i][j] == dp[i - 1][j - 1]) {
                aligned.add(DictationDiffOp.Equal(e[i - 1], normExpected.origIndices[i - 1]))
                i -= 1
                j -= 1
            } else if (i > 0 && j > 0 && dp[i][j] == dp[i - 1][j - 1] + 1) {
                aligned.add(
                    DictationDiffOp.Substitute(
                        expected = e[i - 1],
                        actual = a[j - 1],
                        quoteIndex = normExpected.origIndices[i - 1]
                    )
                )
                i -= 1
                j -= 1
            } else if (i > 0 && dp[i][j] == dp[i - 1][j] + 1) {
                aligned.add(
                    DictationDiffOp.Delete(
                        expected = e[i - 1],
                        quoteIndex = normExpected.origIndices[i - 1]
                    )
                )
                i -= 1
            } else {
                aligned.add(DictationDiffOp.Insert(actual = a[j - 1]))
                j -= 1
            }
        }
        aligned.reverse()

        val equalQuoteIndices = HashSet<Int>(n)
        for (op in aligned) {
            if (op is DictationDiffOp.Equal) {
                equalQuoteIndices.add(op.quoteIndex)
            }
        }
        val nonEqualOps = aligned.filter { it !is DictationDiffOp.Equal }
        val editDistance = nonEqualOps.size

        val missedBlanks = ArrayList<String>(errorProneBlanks.size)
        for (blank in errorProneBlanks) {
            val start = blank.span.getOrElse(0) { 0 }
            val end = blank.span.getOrElse(1) { start }
            var matchedCount = 0
            var anyMissed = false
            for (quoteCpIdx in normExpected.origIndices) {
                if (quoteCpIdx in start until end) {
                    matchedCount += 1
                    if (quoteCpIdx !in equalQuoteIndices) {
                        anyMissed = true
                        break
                    }
                }
            }
            if (matchedCount == 0 || anyMissed) {
                missedBlanks.add(blank.char)
            }
        }

        val isCorrect = editDistance == 0
        val rating = when {
            editDistance == 0 && !usedHint && elapsedMs <= 15_000L -> 4
            editDistance == 0 && !usedHint -> 3
            editDistance == 0 && usedHint -> 2
            editDistance == 1 && missedBlanks.isEmpty() && !usedHint -> 2
            else -> 1
        }

        return BlindWriteGradeResult(
            normalizedQuote = normExpected.text,
            normalizedInput = normActual.text,
            editDistance = editDistance,
            diffOps = aligned,
            nonEqualOps = nonEqualOps,
            missedErrorProneBlanks = missedBlanks,
            isCorrect = isCorrect,
            recommendedRating = rating
        )
    }

    private val CLAUSE_BREAK_PUNCTUATION = setOf(
        "，", "。", "！", "？", "；", "：", ",", ".", "!", "?", ";", ":"
    )
    private val QUOTE_OR_PAUSE_PUNCTUATION = setOf(
        "“", "”", "‘", "’", "《", "》", "〈", "〉", "（", "）", "(", ")", "、"
    )

    /**
     * Mode 5B non-spoiler blind-write clue (`QUIZ_ENGINE_SPEC §7.3`):
     * Reveals only the first character of each clause + blank slots (`出 _ _ _ _ _ ， 濯 _ _ _ _ _ 。`),
     * never exposing non-initial `error_prone_blanks[].char` characters.
     */
    fun buildFirstCharClue(quoteText: String): String {
        val tokens = ArrayList<String>(quoteText.length)
        var isClauseStart = true
        var i = 0
        while (i < quoteText.length) {
            val cp = quoteText.codePointAt(i)
            val count = Character.charCount(cp)
            val ch = quoteText.substring(i, i + count)
            i += count
            if (Character.isWhitespace(cp) || cp == 0x3000) continue
            when {
                ch in CLAUSE_BREAK_PUNCTUATION -> {
                    tokens.add(ch)
                    isClauseStart = true
                }
                ch in QUOTE_OR_PAUSE_PUNCTUATION -> {
                    tokens.add(ch)
                }
                isClauseStart -> {
                    tokens.add(ch)
                    isClauseStart = false
                }
                else -> {
                    tokens.add("_")
                }
            }
        }
        return tokens.joinToString(" ")
    }
}
