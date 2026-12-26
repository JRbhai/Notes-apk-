package com.example.ui.editor

sealed interface NoteBodySegment {
    val start: Int
    val end: Int

    data class TextSegment(
        override val start: Int,
        override val end: Int,
        val text: String
    ) : NoteBodySegment

    data class TableSegment(
        override val start: Int,
        override val end: Int,
        val rows: List<List<String>>
    ) : NoteBodySegment
}

private val SEPARATOR_CELL_REGEX = Regex("^:?-{2,}:?$")

private fun isPipeTableRow(line: String): Boolean {
    val t = line.trim()
    return t.startsWith("|") && t.endsWith("|") && t.count { it == '|' } >= 2
}

private fun parsePipeCells(line: String): List<String> {
    val trimmed = line.trim()
    val inner = trimmed.removePrefix("|").removeSuffix("|")
    return inner.split("|").map { it.trim() }
}

private fun isSeparatorRow(cells: List<String>): Boolean {
    if (cells.isEmpty()) return false
    return cells.all { cell ->
        val c = cell.trim()
        c.isEmpty() || SEPARATOR_CELL_REGEX.matches(c)
    } && cells.any { SEPARATOR_CELL_REGEX.matches(it.trim()) }
}

fun formatMarkdownTable(rows: List<List<String>>): String {
    if (rows.isEmpty()) return ""
    val maxCols = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val normalized = rows.map { row ->
        (0 until maxCols).map { colIdx ->
            row.getOrNull(colIdx).orEmpty()
                .replace("|", "/")
                .replace("\n", " ")
                .trim()
        }
    }
    return buildString {
        normalized.forEachIndexed { idx, row ->
            append("| ")
            append(row.joinToString(" | "))
            append(" |")
            if (idx == 0) {
                append("\n| ")
                append((0 until maxCols).joinToString(" | ") { "---" })
                append(" |")
            }
            if (idx < normalized.lastIndex) {
                append("\n")
            }
        }
    }
}

fun parseNoteBodySegments(body: String): List<NoteBodySegment> {
    if (body.isEmpty()) return emptyList()

    data class LineSpan(val start: Int, val end: Int, val text: String)

    val lines = mutableListOf<LineSpan>()
    var idx = 0
    while (idx <= body.length) {
        val nextNl = body.indexOf('\n', idx)
        if (nextNl == -1) {
            lines.add(LineSpan(idx, body.length, body.substring(idx)))
            break
        } else {
            lines.add(LineSpan(idx, nextNl, body.substring(idx, nextNl)))
            idx = nextNl + 1
        }
    }

    val segments = mutableListOf<NoteBodySegment>()
    var textStart: Int? = null
    var textEnd = 0
    var i = 0

    while (i < lines.size) {
        val isTableStart = isPipeTableRow(lines[i].text) &&
            i + 1 < lines.size &&
            isPipeTableRow(lines[i + 1].text)

        if (isTableStart) {
            if (textStart != null) {
                segments.add(NoteBodySegment.TextSegment(textStart, textEnd, body.substring(textStart, textEnd)))
                textStart = null
            }

            val tblStart = lines[i].start
            var j = i
            val rawRows = mutableListOf<List<String>>()
            while (j < lines.size && isPipeTableRow(lines[j].text)) {
                val cells = parsePipeCells(lines[j].text)
                if (!(j == i + 1 && isSeparatorRow(cells))) {
                    rawRows.add(cells)
                }
                j++
            }
            val tblEnd = lines[j - 1].end
            val maxCols = rawRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val normalizedRows = rawRows.map { row ->
                (0 until maxCols).map { col -> row.getOrNull(col).orEmpty() }
            }
            segments.add(NoteBodySegment.TableSegment(tblStart, tblEnd, normalizedRows))
            i = j
        } else {
            if (textStart == null) {
                textStart = lines[i].start
            }
            textEnd = lines[i].end
            i++
        }
    }

    if (textStart != null) {
        segments.add(NoteBodySegment.TextSegment(textStart, textEnd, body.substring(textStart, textEnd)))
    }
    return segments
}
