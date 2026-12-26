package com.example.ui.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

data class RichTransformResult(
    val annotatedString: AnnotatedString,
    val origToTrans: IntArray,
    val transToOrig: IntArray
)

fun buildRichMarkdownDisplay(
    source: String,
    baseFontSizeSp: Int,
    headingColor: Color,
    bulletColor: Color,
    highlightBg: Color,
    codeBg: Color
): RichTransformResult {
    if (source.isEmpty()) {
        return RichTransformResult(
            annotatedString = AnnotatedString(""),
            origToTrans = intArrayOf(0),
            transToOrig = intArrayOf(0)
        )
    }

    val builder = AnnotatedString.Builder()
    val origToTrans = IntArray(source.length + 1)
    val transToOrigList = ArrayList<Int>(source.length + 1)

    fun emitChar(ch: Char, origIdx: Int, style: SpanStyle? = null) {
        val outPos = builder.length
        origToTrans[origIdx] = outPos
        transToOrigList.add(origIdx)
        if (style != null) {
            builder.pushStyle(style)
            builder.append(ch)
            builder.pop()
        } else {
            builder.append(ch)
        }
    }

    fun hideChar(origIdx: Int) {
        origToTrans[origIdx] = builder.length
    }

    var lineStart = 0
    while (lineStart <= source.length) {
        val nlIdx = source.indexOf('\n', lineStart)
        val lineEnd = if (nlIdx == -1) source.length else nlIdx
        val line = source.substring(lineStart, lineEnd)

        var cursor = lineStart
        var lineBaseStyle: SpanStyle? = null

        when {
            line.startsWith("### ") -> {
                hideChar(cursor); hideChar(cursor + 1); hideChar(cursor + 2); hideChar(cursor + 3)
                cursor += 4
                lineBaseStyle = SpanStyle(
                    fontSize = (baseFontSizeSp + 2).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = headingColor
                )
            }
            line.startsWith("## ") -> {
                hideChar(cursor); hideChar(cursor + 1); hideChar(cursor + 2)
                cursor += 3
                lineBaseStyle = SpanStyle(
                    fontSize = (baseFontSizeSp + 4).sp,
                    fontWeight = FontWeight.Bold,
                    color = headingColor
                )
            }
            line.startsWith("# ") -> {
                hideChar(cursor); hideChar(cursor + 1)
                cursor += 2
                lineBaseStyle = SpanStyle(
                    fontSize = (baseFontSizeSp + 6).sp,
                    fontWeight = FontWeight.Bold,
                    color = headingColor
                )
            }
            else -> {
                val trimmedStart = line.indexOfFirst { it != ' ' }
                if (trimmedStart >= 0 && line.startsWith("- ", startIndex = trimmedStart)) {
                    for (s in 0 until trimmedStart) {
                        emitChar(source[cursor], cursor)
                        cursor++
                    }
                    emitChar('•', cursor, SpanStyle(color = bulletColor, fontWeight = FontWeight.Bold))
                    cursor++
                    emitChar(' ', cursor)
                    cursor++
                }
            }
        }

        val lineOutStart = builder.length
        while (cursor < lineEnd) {
            when {
                // Bold **text**
                cursor + 1 < lineEnd && source[cursor] == '*' && source[cursor + 1] == '*' -> {
                    val close = source.indexOf("**", cursor + 2)
                    if (close in (cursor + 3)..(lineEnd - 2)) {
                        hideChar(cursor); hideChar(cursor + 1)
                        val boldStart = builder.length
                        for (k in (cursor + 2) until close) {
                            emitChar(source[k], k)
                        }
                        val boldEnd = builder.length
                        builder.addStyle(SpanStyle(fontWeight = FontWeight.Bold), boldStart, boldEnd)
                        hideChar(close); hideChar(close + 1)
                        cursor = close + 2
                    } else {
                        emitChar(source[cursor], cursor)
                        cursor++
                    }
                }
                // Highlight ==text==
                cursor + 1 < lineEnd && source[cursor] == '=' && source[cursor + 1] == '=' -> {
                    val close = source.indexOf("==", cursor + 2)
                    if (close in (cursor + 3)..(lineEnd - 2)) {
                        hideChar(cursor); hideChar(cursor + 1)
                        val hlStart = builder.length
                        for (k in (cursor + 2) until close) {
                            emitChar(source[k], k)
                        }
                        val hlEnd = builder.length
                        builder.addStyle(SpanStyle(background = highlightBg), hlStart, hlEnd)
                        hideChar(close); hideChar(close + 1)
                        cursor = close + 2
                    } else {
                        emitChar(source[cursor], cursor)
                        cursor++
                    }
                }
                // Strikethrough ~~text~~
                cursor + 1 < lineEnd && source[cursor] == '~' && source[cursor + 1] == '~' -> {
                    val close = source.indexOf("~~", cursor + 2)
                    if (close in (cursor + 3)..(lineEnd - 2)) {
                        hideChar(cursor); hideChar(cursor + 1)
                        val stStart = builder.length
                        for (k in (cursor + 2) until close) {
                            emitChar(source[k], k)
                        }
                        val stEnd = builder.length
                        builder.addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), stStart, stEnd)
                        hideChar(close); hideChar(close + 1)
                        cursor = close + 2
                    } else {
                        emitChar(source[cursor], cursor)
                        cursor++
                    }
                }
                // Italic *text*
                source[cursor] == '*' && (cursor + 1 >= lineEnd || source[cursor + 1] != '*') -> {
                    val close = findSingleClosingMarker(source, '*', cursor + 1, lineEnd)
                    if (close > cursor + 1) {
                        hideChar(cursor)
                        val itStart = builder.length
                        for (k in (cursor + 1) until close) {
                            emitChar(source[k], k)
                        }
                        val itEnd = builder.length
                        builder.addStyle(SpanStyle(fontStyle = FontStyle.Italic), itStart, itEnd)
                        hideChar(close)
                        cursor = close + 1
                    } else {
                        emitChar(source[cursor], cursor)
                        cursor++
                    }
                }
                // Inline code `text`
                source[cursor] == '`' -> {
                    val close = source.indexOf('`', cursor + 1)
                    if (close in (cursor + 2) until lineEnd) {
                        hideChar(cursor)
                        val cStart = builder.length
                        for (k in (cursor + 1) until close) {
                            emitChar(source[k], k)
                        }
                        val cEnd = builder.length
                        builder.addStyle(
                            SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg),
                            cStart,
                            cEnd
                        )
                        hideChar(close)
                        cursor = close + 1
                    } else {
                        emitChar(source[cursor], cursor)
                        cursor++
                    }
                }
                else -> {
                    emitChar(source[cursor], cursor)
                    cursor++
                }
            }
        }
        val lineOutEnd = builder.length
        if (lineBaseStyle != null && lineOutEnd > lineOutStart) {
            builder.addStyle(lineBaseStyle, lineOutStart, lineOutEnd)
        }

        if (nlIdx != -1) {
            emitChar('\n', nlIdx)
            lineStart = nlIdx + 1
        } else {
            break
        }
    }

    val outStr = builder.toAnnotatedString()
    origToTrans[source.length] = outStr.length
    transToOrigList.add(source.length)

    return RichTransformResult(
        annotatedString = outStr,
        origToTrans = origToTrans,
        transToOrig = transToOrigList.toIntArray()
    )
}

private fun findSingleClosingMarker(src: String, marker: Char, start: Int, limit: Int): Int {
    var i = start
    while (i < limit) {
        if (src[i] == marker) {
            val prevSame = i > start && src[i - 1] == marker
            val nextSame = i + 1 < limit && src[i + 1] == marker
            if (!prevSame && !nextSame) return i
        }
        i++
    }
    return -1
}

class MarkdownVisualTransformation(
    private val baseFontSizeSp: Int,
    private val headingColor: Color,
    private val bulletColor: Color,
    private val highlightBg: Color,
    private val codeBg: Color
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val result = buildRichMarkdownDisplay(
            source = text.text,
            baseFontSizeSp = baseFontSizeSp,
            headingColor = headingColor,
            bulletColor = bulletColor,
            highlightBg = highlightBg,
            codeBg = codeBg
        )
        val outLen = result.annotatedString.length
        val srcLen = text.text.length
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val clamped = offset.coerceIn(0, srcLen)
                return result.origToTrans[clamped].coerceIn(0, outLen)
            }

            override fun transformedToOriginal(offset: Int): Int {
                val clamped = offset.coerceIn(0, outLen)
                return result.transToOrig[clamped].coerceIn(0, srcLen)
            }
        }
        return TransformedText(result.annotatedString, mapping)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MarkdownVisualTransformation) return false
        return baseFontSizeSp == other.baseFontSizeSp &&
            headingColor == other.headingColor &&
            bulletColor == other.bulletColor &&
            highlightBg == other.highlightBg &&
            codeBg == other.codeBg
    }

    override fun hashCode(): Int {
        var r = baseFontSizeSp
        r = 31 * r + headingColor.hashCode()
        r = 31 * r + bulletColor.hashCode()
        r = 31 * r + highlightBg.hashCode()
        r = 31 * r + codeBg.hashCode()
        return r
    }
}
