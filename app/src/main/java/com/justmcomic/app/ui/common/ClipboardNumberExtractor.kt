package com.justmcomic.app.ui.common

/**
 * Single recognized digit character extracted from clipboard text.
 */
data class ClipboardDigitToken(
    val id: Int,
    val rawChar: Char,
    val digit: Char,
    val textIndex: Int,
) {
    val isNormalized: Boolean get() = rawChar != digit
}

/**
 * Mixed text/digit segment used to render a Smartisan Big Bang-style selection dialog.
 */
sealed interface ClipboardExplosionSegment {
    data class Text(val value: String) : ClipboardExplosionSegment
    data class Digit(val token: ClipboardDigitToken) : ClipboardExplosionSegment
}

/**
 * Parsed result for clipboard comic-ID extraction.
 */
data class ClipboardExplosionResult(
    val sourceText: String,
    val digits: List<ClipboardDigitToken>,
    val segments: List<ClipboardExplosionSegment>,
    val defaultSelectedIds: Set<Int>,
) {
    val hasDigits: Boolean get() = digits.isNotEmpty()

    fun assembleDigits(selectedIds: Set<Int>): String = buildString {
        for (token in digits) {
            if (token.id in selectedIds) {
                append(token.digit)
            }
        }
    }
}

/**
 * Recognizes ASCII digits (0-9), full-width digits (０-９), lower/upper-case Chinese numerals
 * (〇/零/一/二/两/兩/三/四/五/六/七/八/九/壹/贰/貳/叁/參/肆/伍/陆/陸/柒/捌/玖),
 * and circled numerals (①-⑨, ⓪).
 */
object ClipboardNumberExtractor {
    const val DEFAULT_SELECTION_LIMIT = 6

    private val chineseDigitMap: Map<Char, Char> = mapOf(
        '〇' to '0',
        '零' to '0',
        '一' to '1',
        '壹' to '1',
        '二' to '2',
        '两' to '2',
        '兩' to '2',
        '贰' to '2',
        '貳' to '2',
        '三' to '3',
        '叁' to '3',
        '參' to '3',
        '四' to '4',
        '肆' to '4',
        '五' to '5',
        '伍' to '5',
        '六' to '6',
        '陆' to '6',
        '陸' to '6',
        '七' to '7',
        '柒' to '7',
        '八' to '8',
        '捌' to '8',
        '九' to '9',
        '玖' to '9',
    )

    fun normalizeDigit(ch: Char): Char? = when {
        ch in '0'..'9' -> ch
        ch in '０'..'９' -> ('0' + (ch - '０'))
        ch in '①'..'⑨' -> ('1' + (ch - '①'))
        ch == '⓪' -> '0'
        else -> chineseDigitMap[ch]
    }

    fun hasAnyDigit(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        return text.any { normalizeDigit(it) != null }
    }

    fun extract(text: String): ClipboardExplosionResult {
        val digits = ArrayList<ClipboardDigitToken>()
        val segments = ArrayList<ClipboardExplosionSegment>()
        val textBuffer = StringBuilder()

        fun flushText() {
            if (textBuffer.isNotEmpty()) {
                val cleaned = textBuffer.toString()
                    .replace(Regex("\\s+"), " ")
                if (cleaned.isNotEmpty()) {
                    segments += ClipboardExplosionSegment.Text(cleaned)
                }
                textBuffer.setLength(0)
            }
        }

        text.forEachIndexed { index, ch ->
            val normalized = normalizeDigit(ch)
            if (normalized != null) {
                flushText()
                val token = ClipboardDigitToken(
                    id = digits.size,
                    rawChar = ch,
                    digit = normalized,
                    textIndex = index,
                )
                digits += token
                segments += ClipboardExplosionSegment.Digit(token)
            } else {
                textBuffer.append(ch)
            }
        }
        flushText()

        val defaultSelected = digits
            .filter { it.rawChar in '0'..'9' }
            .take(DEFAULT_SELECTION_LIMIT)
            .mapTo(LinkedHashSet()) { it.id }

        return ClipboardExplosionResult(
            sourceText = text,
            digits = digits,
            segments = segments,
            defaultSelectedIds = defaultSelected,
        )
    }
}
