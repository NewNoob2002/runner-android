package com.wycstudios.runner.android.ui.missions

enum class TableAlignment {
    Left,
    Center,
    Right,
}

sealed class MarkdownInline {
    data class Text(val text: String) : MarkdownInline()
    data class Bold(val children: List<MarkdownInline>) : MarkdownInline()
    data class Italic(val children: List<MarkdownInline>) : MarkdownInline()
    data class Strikethrough(val children: List<MarkdownInline>) : MarkdownInline()
    data class Code(val code: String) : MarkdownInline()
    data class Link(val label: String, val url: String) : MarkdownInline()
}

sealed class MarkdownBlock {
    data class Heading(val level: Int, val inlines: List<MarkdownInline>) : MarkdownBlock()
    data class Paragraph(val inlines: List<MarkdownInline>) : MarkdownBlock()
    data class BulletList(val items: List<List<MarkdownInline>>) : MarkdownBlock()
    data class OrderedList(val start: Int, val items: List<List<MarkdownInline>>) : MarkdownBlock()
    data class BlockQuote(val blocks: List<MarkdownBlock>) : MarkdownBlock()
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock()
    data class Table(
        val headers: List<List<MarkdownInline>>,
        val alignments: List<TableAlignment>,
        val rows: List<List<List<MarkdownInline>>>,
    ) : MarkdownBlock()

    data object ThematicBreak : MarkdownBlock()
}

/**
 * Lightweight pure-Kotlin Markdown parser (no WebView) tailored for Runner mission feeds and asks.
 * Supports headings, paragraphs, bold/italic/strikethrough, inline code, safe http(s) links,
 * bullet & ordered lists, blockquotes, GFM pipe tables, thematic breaks, and fenced code blocks.
 */
object MarkdownParser {

    private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.*)$""")
    private val CLOSING_HEADING_HASHES = Regex("""\s+#+\s*$""")
    private val BULLET_REGEX = Regex("""^\s*[-*+]\s+(.*)$""")
    private val ORDERED_REGEX = Regex("""^\s*(\d{1,9})[.)]\s+(.*)$""")
    private val FENCE_REGEX = Regex("""^\s*(`{3,}|~{3,})(.*)$""")
    private val THEMATIC_BREAK_REGEX = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
    private val TABLE_DELIMITER_CELL = Regex("""^:?-{1,}:?$""")
    private val BARE_URL_REGEX = Regex("""https?://[^\s<>()\[\]"']+""")

    fun parse(input: String): List<MarkdownBlock> {
        val normalized = input.replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isBlank()) return emptyList()
        return parseBlocks(normalized.split('\n'))
    }

    private fun parseBlocks(lines: List<String>): List<MarkdownBlock> {
        val blocks = ArrayList<MarkdownBlock>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            if (line.isBlank()) {
                index++
                continue
            }

            val fenceMatch = FENCE_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val fence = fenceMatch.groupValues[1]
                val fenceChar = fence[0]
                val fenceLen = fence.length
                val info = fenceMatch.groupValues[2].trim().takeWhile { !it.isWhitespace() }.ifEmpty { null }
                val codeLines = ArrayList<String>()
                index++
                while (index < lines.size) {
                    val candidate = lines[index]
                    val trimmed = candidate.trim()
                    if (trimmed.length >= fenceLen && trimmed.all { it == fenceChar }) {
                        index++
                        break
                    }
                    codeLines.add(candidate)
                    index++
                }
                blocks.add(MarkdownBlock.CodeBlock(language = info, code = codeLines.joinToString("\n")))
                continue
            }

            val headingMatch = HEADING_REGEX.matchEntire(line.trimStart())
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val text = headingMatch.groupValues[2].trim().replace(CLOSING_HEADING_HASHES, "").trimEnd()
                blocks.add(MarkdownBlock.Heading(level = level, inlines = parseInlines(text)))
                index++
                continue
            }

            if (THEMATIC_BREAK_REGEX.matches(line)) {
                blocks.add(MarkdownBlock.ThematicBreak)
                index++
                continue
            }

            if (line.trimStart().startsWith(">")) {
                val quoteLines = ArrayList<String>()
                while (index < lines.size && lines[index].trimStart().startsWith(">")) {
                    val stripped = lines[index].trimStart().removePrefix(">").removePrefix(" ")
                    quoteLines.add(stripped)
                    index++
                }
                blocks.add(MarkdownBlock.BlockQuote(parseBlocks(quoteLines)))
                continue
            }

            val tableParsed = tryParseTable(lines, index)
            if (tableParsed != null) {
                blocks.add(tableParsed.first)
                index = tableParsed.second
                continue
            }

            val bulletMatch = BULLET_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                val items = ArrayList<List<MarkdownInline>>()
                while (index < lines.size) {
                    val m = BULLET_REGEX.matchEntire(lines[index]) ?: break
                    val buf = StringBuilder(m.groupValues[1].trim())
                    index++
                    while (index < lines.size && isListContinuation(lines[index])) {
                        buf.append(' ').append(lines[index].trim())
                        index++
                    }
                    items.add(parseInlines(buf.toString()))
                }
                blocks.add(MarkdownBlock.BulletList(items))
                continue
            }

            val orderedMatch = ORDERED_REGEX.matchEntire(line)
            if (orderedMatch != null) {
                val start = orderedMatch.groupValues[1].toIntOrNull() ?: 1
                val items = ArrayList<List<MarkdownInline>>()
                while (index < lines.size) {
                    val m = ORDERED_REGEX.matchEntire(lines[index]) ?: break
                    val buf = StringBuilder(m.groupValues[1 + 1].trim())
                    index++
                    while (index < lines.size && isListContinuation(lines[index])) {
                        buf.append(' ').append(lines[index].trim())
                        index++
                    }
                    items.add(parseInlines(buf.toString()))
                }
                blocks.add(MarkdownBlock.OrderedList(start = start, items = items))
                continue
            }

            val paragraphLines = ArrayList<String>()
            while (index < lines.size) {
                val cur = lines[index]
                if (cur.isBlank()) break
                if (paragraphLines.isNotEmpty() && isBlockStart(lines, index)) break
                paragraphLines.add(cur.trim())
                index++
            }
            blocks.add(MarkdownBlock.Paragraph(parseInlines(paragraphLines.joinToString("\n"))))
        }
        return blocks
    }

    private fun isListContinuation(line: String): Boolean {
        if (line.isBlank()) return false
        if (!line.startsWith("  ") && !line.startsWith("\t")) return false
        val trimmed = line.trimStart()
        return !BULLET_REGEX.matches(line) &&
            !ORDERED_REGEX.matches(line) &&
            !FENCE_REGEX.matches(line) &&
            !trimmed.startsWith(">") &&
            !HEADING_REGEX.matches(trimmed)
    }

    private fun isBlockStart(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        val trimmed = line.trimStart()
        return FENCE_REGEX.matches(line) ||
            HEADING_REGEX.matches(trimmed) ||
            THEMATIC_BREAK_REGEX.matches(line) ||
            trimmed.startsWith(">") ||
            BULLET_REGEX.matches(line) ||
            ORDERED_REGEX.matches(line) ||
            tryParseTable(lines, index) != null
    }

    private fun tryParseTable(lines: List<String>, startIndex: Int): Pair<MarkdownBlock.Table, Int>? {
        if (startIndex + 1 >= lines.size) return null
        val headerLine = lines[startIndex]
        val delimLine = lines[startIndex + 1]
        if (!headerLine.contains('|') || !delimLine.contains('|')) return null

        val headerCells = splitTableRow(headerLine)
        val delimCells = splitTableRow(delimLine)
        if (headerCells.isEmpty() || delimCells.size != headerCells.size) return null

        val alignments = ArrayList<TableAlignment>(delimCells.size)
        for (cell in delimCells) {
            val cleaned = cell.replace(" ", "")
            if (!TABLE_DELIMITER_CELL.matches(cleaned)) return null
            val startsColon = cleaned.startsWith(':')
            val endsColon = cleaned.endsWith(':')
            alignments.add(
                when {
                    startsColon && endsColon -> TableAlignment.Center
                    endsColon -> TableAlignment.Right
                    else -> TableAlignment.Left
                },
            )
        }

        val rows = ArrayList<List<List<MarkdownInline>>>()
        var index = startIndex + 2
        while (index < lines.size) {
            val rowLine = lines[index]
            if (rowLine.isBlank() || !rowLine.contains('|')) break
            val rawCells = splitTableRow(rowLine)
            val normalizedCells = List(headerCells.size) { col ->
                parseInlines(rawCells.getOrNull(col).orEmpty())
            }
            rows.add(normalizedCells)
            index++
        }

        return MarkdownBlock.Table(
            headers = headerCells.map { parseInlines(it) },
            alignments = alignments,
            rows = rows,
        ) to index
    }

    private fun splitTableRow(line: String): List<String> {
        var trimmed = line.trim()
        if (trimmed.startsWith('|')) trimmed = trimmed.substring(1)
        if (trimmed.endsWith('|') && !trimmed.endsWith("\\|")) {
            trimmed = trimmed.substring(0, trimmed.length - 1)
        }
        val cells = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            if (c == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
                cur.append('|')
                i += 2
            } else if (c == '|') {
                cells.add(cur.toString().trim())
                cur.setLength(0)
                i++
            } else {
                cur.append(c)
                i++
            }
        }
        cells.add(cur.toString().trim())
        return cells
    }

    fun parseInlines(input: String): List<MarkdownInline> {
        if (input.isEmpty()) return emptyList()
        val out = ArrayList<MarkdownInline>()
        val textBuf = StringBuilder()

        fun flushText() {
            if (textBuf.isNotEmpty()) {
                appendTextWithBareLinks(textBuf.toString(), out)
                textBuf.setLength(0)
            }
        }

        var i = 0
        val n = input.length
        while (i < n) {
            val c = input[i]

            // Backslash escape for ASCII punctuation
            if (c == '\\' && i + 1 < n && input[i + 1] in "\\`*_{}[]()#+-.!~|") {
                textBuf.append(input[i + 1])
                i += 2
                continue
            }

            // Inline code span (`...` or ``...``)
            if (c == '`') {
                var tickCount = 0
                while (i + tickCount < n && input[i + tickCount] == '`') tickCount++
                val delimiter = "`".repeat(tickCount)
                val closeIdx = input.indexOf(delimiter, startIndex = i + tickCount)
                if (closeIdx != -1) {
                    flushText()
                    var content = input.substring(i + tickCount, closeIdx)
                    if (content.length >= 2 && content.startsWith(' ') && content.endsWith(' ') && content.any { it != ' ' }) {
                        content = content.substring(1, content.length - 1)
                    }
                    out.add(MarkdownInline.Code(content))
                    i = closeIdx + tickCount
                    continue
                }
            }

            // Markdown link: [label](url)
            if (c == '[') {
                val parsedLink = tryParseMarkdownLink(input, i)
                if (parsedLink != null) {
                    val (label, url, nextIndex) = parsedLink
                    flushText()
                    if (isSafeHttpUrl(url)) {
                        out.add(MarkdownInline.Link(label = label, url = url))
                    } else {
                        out.add(MarkdownInline.Text(label))
                    }
                    i = nextIndex
                    continue
                }
            }

            // Autolink: <https://...>
            if (c == '<') {
                val closeAngle = input.indexOf('>', startIndex = i + 1)
                if (closeAngle != -1) {
                    val candidate = input.substring(i + 1, closeAngle).trim()
                    if (isSafeHttpUrl(candidate) && !candidate.any { it.isWhitespace() }) {
                        flushText()
                        out.add(MarkdownInline.Link(label = candidate, url = candidate))
                        i = closeAngle + 1
                        continue
                    }
                }
            }

            // Strikethrough: ~~...~~
            if (c == '~' && i + 1 < n && input[i + 1] == '~') {
                val closeIdx = input.indexOf("~~", startIndex = i + 2)
                if (closeIdx > i + 2) {
                    flushText()
                    out.add(MarkdownInline.Strikethrough(parseInlines(input.substring(i + 2, closeIdx))))
                    i = closeIdx + 2
                    continue
                }
            }

            // Bold + Italic: ***...*** or ___...___
            if ((c == '*' || c == '_') && i + 2 < n && input[i + 1] == c && input[i + 2] == c) {
                val delim = if (c == '*') "***" else "___"
                val boundaryOk = c == '*' || isWordBoundaryBefore(input, i)
                if (boundaryOk) {
                    val closeIdx = findClosingDelimiter(input, i + 3, delim, requireWordBoundaryAfter = c == '_')
                    if (closeIdx > i + 3) {
                        flushText()
                        out.add(
                            MarkdownInline.Bold(
                                listOf(MarkdownInline.Italic(parseInlines(input.substring(i + 3, closeIdx)))),
                            ),
                        )
                        i = closeIdx + 3
                        continue
                    }
                }
            }

            // Bold: **...** or __...__
            if ((c == '*' || c == '_') && i + 1 < n && input[i + 1] == c) {
                val delim = if (c == '*') "**" else "__"
                val boundaryOk = c == '*' || isWordBoundaryBefore(input, i)
                if (boundaryOk) {
                    val closeIdx = findClosingDelimiter(input, i + 2, delim, requireWordBoundaryAfter = c == '_')
                    if (closeIdx > i + 2) {
                        flushText()
                        out.add(MarkdownInline.Bold(parseInlines(input.substring(i + 2, closeIdx))))
                        i = closeIdx + 2
                        continue
                    }
                }
            }

            // Italic: *...* or _..._
            if (c == '*' || c == '_') {
                val boundaryOk = c == '*' || isWordBoundaryBefore(input, i)
                if (boundaryOk && i + 1 < n && !input[i + 1].isWhitespace()) {
                    val delim = c.toString()
                    val closeIdx = findClosingSingleDelimiter(input, i + 1, c, requireWordBoundaryAfter = c == '_')
                    if (closeIdx > i + 1) {
                        flushText()
                        out.add(MarkdownInline.Italic(parseInlines(input.substring(i + 1, closeIdx))))
                        i = closeIdx + 1
                        continue
                    }
                }
            }

            textBuf.append(c)
            i++
        }
        flushText()
        return mergeAdjacentText(out)
    }

    private fun tryParseMarkdownLink(input: String, start: Int): Triple<String, String, Int>? {
        val closeBracket = findMatchingBracket(input, start) ?: return null
        if (closeBracket + 1 >= input.length || input[closeBracket + 1] != '(') return null
        var depth = 1
        var j = closeBracket + 2
        while (j < input.length && depth > 0) {
            when (input[j]) {
                '(' -> depth++
                ')' -> depth--
                '\n' -> return null
            }
            if (depth > 0) j++
        }
        if (depth != 0) return null
        val label = input.substring(start + 1, closeBracket)
        val rawTarget = input.substring(closeBracket + 2, j).trim()
        val url = rawTarget.removePrefix("<").removeSuffix(">").takeWhile { !it.isWhitespace() }
        if (label.isEmpty() || url.isEmpty()) return null
        return Triple(label, url, j + 1)
    }

    private fun findMatchingBracket(input: String, openIdx: Int): Int? {
        var depth = 0
        var i = openIdx
        while (i < input.length) {
            when (input[i]) {
                '\\' -> i += 2
                '[' -> {
                    depth++
                    i++
                }
                ']' -> {
                    depth--
                    if (depth == 0) return i
                    i++
                }
                '\n' -> return null
                else -> i++
            }
        }
        return null
    }

    private fun findClosingDelimiter(
        input: String,
        from: Int,
        delim: String,
        requireWordBoundaryAfter: Boolean,
    ): Int {
        var idx = from
        while (idx < input.length) {
            val found = input.indexOf(delim, startIndex = idx)
            if (found == -1) return -1
            if (found > from && !input[found - 1].isWhitespace() &&
                (!requireWordBoundaryAfter || isWordBoundaryAfter(input, found + delim.length))
            ) {
                return found
            }
            idx = found + 1
        }
        return -1
    }

    private fun findClosingSingleDelimiter(
        input: String,
        from: Int,
        marker: Char,
        requireWordBoundaryAfter: Boolean,
    ): Int {
        var i = from
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == '`') {
                val closeTick = input.indexOf('`', startIndex = i + 1)
                if (closeTick != -1) {
                    i = closeTick + 1
                    continue
                }
            }
            if (ch == marker) {
                // Skip doubled markers (belong to bold).
                if (i + 1 < input.length && input[i + 1] == marker) {
                    i += 2
                    continue
                }
                if (i > from && !input[i - 1].isWhitespace() &&
                    (!requireWordBoundaryAfter || isWordBoundaryAfter(input, i + 1))
                ) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun isWordBoundaryBefore(input: String, index: Int): Boolean {
        if (index <= 0) return true
        return !input[index - 1].isLetterOrDigit()
    }

    private fun isWordBoundaryAfter(input: String, indexAfter: Int): Boolean {
        if (indexAfter >= input.length) return true
        return !input[indexAfter].isLetterOrDigit()
    }

    private fun appendTextWithBareLinks(text: String, out: MutableList<MarkdownInline>) {
        var lastEnd = 0
        for (match in BARE_URL_REGEX.findAll(text)) {
            val start = match.range.first
            var rawUrl = match.value
            while (rawUrl.isNotEmpty() && rawUrl.last() in ".,;:!?") {
                rawUrl = rawUrl.dropLast(1)
            }
            val end = start + rawUrl.length
            if (start > lastEnd) {
                out.add(MarkdownInline.Text(text.substring(lastEnd, start)))
            }
            if (isSafeHttpUrl(rawUrl)) {
                out.add(MarkdownInline.Link(label = rawUrl, url = rawUrl))
            } else {
                out.add(MarkdownInline.Text(rawUrl))
            }
            lastEnd = end
        }
        if (lastEnd < text.length) {
            out.add(MarkdownInline.Text(text.substring(lastEnd)))
        }
    }

    private fun mergeAdjacentText(inlines: List<MarkdownInline>): List<MarkdownInline> {
        if (inlines.size <= 1) return inlines
        val merged = ArrayList<MarkdownInline>(inlines.size)
        for (item in inlines) {
            val prev = merged.lastOrNull()
            if (prev is MarkdownInline.Text && item is MarkdownInline.Text) {
                merged[merged.lastIndex] = MarkdownInline.Text(prev.text + item.text)
            } else {
                merged.add(item)
            }
        }
        return merged
    }

    fun isSafeHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        val afterScheme = url.substringAfter("://")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.isNotBlank() && !authority.any { it.isWhitespace() }
    }
}
