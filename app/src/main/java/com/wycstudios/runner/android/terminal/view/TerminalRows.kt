package com.wycstudios.runner.android.terminal.view

// In landscape the IME can leave less than one line for the host's eight-row minimum.
internal fun visibleTerminalRows(rows: Int, cursor: Int, capacity: Int): IntRange {
    if (cursor !in 0 until rows || capacity * 2 >= rows) return 0 until rows
    val count = capacity.coerceAtLeast(1)
    val first = (cursor - count + 1).coerceAtLeast(0)
    return first until first + count
}

internal class TerminalRow(private val data: IntArray, cols: Int) {
    val wrapped = data[0] != 0
    private val offsets = IntArray(cols)
    val glyphs: Array<String>

    init {
        var index = 1
        glyphs = Array(cols) { x ->
            offsets[x] = index
            val len = data[index + 3]
            index += 4 + len
            if (len == 0) {
                if (width(x) >= 2) "" else " "
            } else String(data, index - len, len)
        }
    }

    fun flags(x: Int) = data[offsets[x]] and 0xffff
    fun width(x: Int) = data[offsets[x]] ushr 16
    fun foreground(x: Int) = data[offsets[x] + if (flags(x) and 16 != 0) 2 else 1]
    fun background(x: Int) = data[offsets[x] + if (flags(x) and 16 != 0) 1 else 2]
}

private val url = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

internal fun Array<TerminalRow?>.linkAt(x: Int, y: Int): String? {
    var first = y
    while (first > 0 && this[first - 1]?.wrapped == true) first--
    val line = StringBuilder()
    var offset = 0
    for (i in first..lastIndex) {
        val row = this[i] ?: break
        row.glyphs.forEachIndexed { col, glyph ->
            if (i == y && col == x) offset = line.length
            line.append(glyph)
        }
        if (!row.wrapped) break
    }
    return url.findAll(line).firstOrNull { offset in it.range }?.value?.trimEnd('.', ',', ')', ']', ';')
}

internal fun Array<TerminalRow?>.selectedText(cols: Int, range: IntRange): String = buildString {
    val end = range.last / cols
    for (y in range.first / cols..end) {
        val row = this@selectedText.getOrNull(y) ?: continue
        val start = (range.first - y * cols).coerceAtLeast(0)
        val last = (range.last - y * cols).coerceAtMost(cols - 1)
        val part = row.glyphs.sliceArray(start..last).joinToString("")
        append(if (row.wrapped) part else part.trimEnd())
        if (!row.wrapped && y < end) append('\n')
    }
}
