package com.example

import com.example.ui.editor.NoteBodySegment
import com.example.ui.editor.formatMarkdownTable
import com.example.ui.editor.parseNoteBodySegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTableHelperTest {

    @Test
    fun plainTextReturnsSingleTextSegment() {
        val body = "Meeting notes\nAction items ready"
        val segs = parseNoteBodySegments(body)
        assertEquals(1, segs.size)
        val seg = segs.first() as NoteBodySegment.TextSegment
        assertEquals(body, seg.text)
    }

    @Test
    fun formatMarkdownTableProducesNormalizedPipeGrid() {
        val md = formatMarkdownTable(
            listOf(
                listOf("r1", "Column 2 | Extra"),
                listOf("row2", "")
            )
        )
        assertEquals(
            "| r1 | Column 2 / Extra |\n| --- | --- |\n| row2 |  |",
            md
        )
    }

    @Test
    fun parsesMixedTextAndMultipleTablesCleanly() {
        val body = """
            Intro line
            | Name | Score |
            | --- | --- |
            | Aman | 95 |
            | Riya | 98 |
            Middle note
            | A | B |
            | --- | --- |
            | 1 | 2 |
        """.trimIndent()

        val segs = parseNoteBodySegments(body)
        assertEquals(4, segs.size)
        assertTrue(segs[0] is NoteBodySegment.TextSegment)
        val t1 = segs[1] as NoteBodySegment.TableSegment
        assertEquals(3, t1.rows.size)
        assertEquals(listOf("Name", "Score"), t1.rows[0])
        assertEquals(listOf("Aman", "95"), t1.rows[1])
        assertEquals(listOf("Riya", "98"), t1.rows[2])

        val mid = segs[2] as NoteBodySegment.TextSegment
        assertEquals("Middle note", mid.text.trim())

        val t2 = segs[3] as NoteBodySegment.TableSegment
        assertEquals(2, t2.rows.size)
        assertEquals(listOf("1", "2"), t2.rows[1])
    }

    @Test
    fun parsesRaggedTableWithoutSeparatorRowGracefully() {
        val body = "| Col 1 | Col 2 |\n| val1 |"
        val segs = parseNoteBodySegments(body)
        assertEquals(1, segs.size)
        val tbl = segs.first() as NoteBodySegment.TableSegment
        assertEquals(2, tbl.rows.size)
        assertEquals(listOf("val1", ""), tbl.rows[1])
    }
}
