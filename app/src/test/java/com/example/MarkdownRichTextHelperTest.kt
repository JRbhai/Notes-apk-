package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.ui.editor.MarkdownVisualTransformation
import com.example.ui.editor.buildRichMarkdownDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownRichTextHelperTest {

    private fun transform(source: String) = buildRichMarkdownDisplay(
        source = source,
        baseFontSizeSp = 16,
        headingColor = Color.White,
        bulletColor = Color.Cyan,
        highlightBg = Color.Yellow,
        codeBg = Color.DarkGray
    )

    private fun assertValidOffsetMappings(source: String) {
        val result = transform(source)
        val outLen = result.annotatedString.text.length
        assertEquals(source.length + 1, result.origToTrans.size)
        assertEquals(outLen + 1, result.transToOrig.size)

        for (i in 0 until result.origToTrans.size - 1) {
            assertTrue(
                "origToTrans must be monotonic at $i for '$source'",
                result.origToTrans[i] <= result.origToTrans[i + 1]
            )
            assertTrue(result.origToTrans[i] in 0..outLen)
        }
        assertTrue(result.origToTrans[source.length] in 0..outLen)

        for (j in 0 until result.transToOrig.size - 1) {
            assertTrue(
                "transToOrig must be monotonic at $j for '$source'",
                result.transToOrig[j] <= result.transToOrig[j + 1]
            )
            assertTrue(result.transToOrig[j] in 0..source.length)
        }
        assertTrue(result.transToOrig[outLen] in 0..source.length)

        val vt = MarkdownVisualTransformation(
            baseFontSizeSp = 16,
            headingColor = Color.White,
            bulletColor = Color.Cyan,
            highlightBg = Color.Yellow,
            codeBg = Color.DarkGray
        )
        val transformed = vt.filter(AnnotatedString(source))
        assertEquals(outLen, transformed.text.length)
        // Check extreme and midpoint offsets through OffsetMapping without exceptions
        listOf(0, source.length / 2, source.length, source.length + 5).forEach { o ->
            val t = transformed.offsetMapping.originalToTransformed(o)
            assertTrue(t in 0..outLen)
        }
        listOf(0, outLen / 2, outLen, outLen + 5).forEach { t ->
            val o = transformed.offsetMapping.transformedToOriginal(t)
            assertTrue(o in 0..source.length)
        }
    }

    @Test
    fun emptyStringReturnsEmptyAnnotatedTextAndZeroMappings() {
        val res = transform("")
        assertEquals("", res.annotatedString.text)
        assertValidOffsetMappings("")
    }

    @Test
    fun headingsHideMarkdownHashesAndPreserveContent() {
        val src = "# Title\n## Subtitle\n### Section"
        val res = transform(src)
        assertEquals("Title\nSubtitle\nSection", res.annotatedString.text)
        assertTrue(res.annotatedString.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(res.annotatedString.spanStyles.any { it.item.fontWeight == FontWeight.SemiBold })
        assertValidOffsetMappings(src)
    }

    @Test
    fun bulletLinesRenderBulletDotAndPreserveIndentation() {
        val src = "- First item\n  - Nested item"
        val res = transform(src)
        assertEquals("• First item\n  • Nested item", res.annotatedString.text)
        assertValidOffsetMappings(src)
    }

    @Test
    fun inlineFormattingMarkersHideCleanlyAndApplySpans() {
        val src = "Hello **bold**, *italic*, ==glow==, ~~old~~, `code`!"
        val res = transform(src)
        assertEquals("Hello bold, italic, glow, old, code!", res.annotatedString.text)
        assertTrue(res.annotatedString.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(res.annotatedString.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(res.annotatedString.spanStyles.any { it.item.background == Color.Yellow })
        assertTrue(res.annotatedString.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
        assertTrue(res.annotatedString.spanStyles.any { it.item.background == Color.DarkGray })
        assertValidOffsetMappings(src)
    }

    @Test
    fun unclosedMarkersRemainLiteralAndKeepMappingsValid() {
        val samples = listOf(
            "**incomplete bold",
            "5 * 3 + 2",
            "==unclosed highlight",
            "~~unclosed strike",
            "`unclosed code",
            "trailing newline\n",
            "### "
        )
        samples.forEach { sample ->
            assertValidOffsetMappings(sample)
        }
        assertEquals("5 * 3 + 2", transform("5 * 3 + 2").annotatedString.text)
        assertEquals("**incomplete bold", transform("**incomplete bold").annotatedString.text)
    }
}
