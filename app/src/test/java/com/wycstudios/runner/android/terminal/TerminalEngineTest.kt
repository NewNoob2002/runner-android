package com.wycstudios.runner.android.terminal

import com.wycstudios.runner.android.models.companion.Controller
import com.wycstudios.runner.android.models.companion.Resized
import com.wycstudios.runner.android.models.companion.Snapshot
import com.wycstudios.runner.android.models.companion.TerminalBytes
import com.wycstudios.runner.android.stores.TerminalCursorStyle
import com.wycstudios.runner.android.terminal.view.TerminalRow
import com.wycstudios.runner.android.terminal.view.linkAt
import com.wycstudios.runner.android.terminal.view.selectedText
import com.wycstudios.runner.android.terminal.view.visibleTerminalRows
import com.wycstudios.runner.android.ui.terminal.encodeKeyBarToken
import com.wycstudios.runner.android.ui.terminal.terminalMoreKeys
import com.wycstudios.runner.android.ui.theme.RunnerThemes
import org.junit.Assert.*
import org.junit.Test

class TerminalEngineTest {
    private fun TerminalEngine.write(text: String) = output(text.encodeToByteArray())

    @Test
    fun shortLandscapeViewportFollowsCursorWithoutChangingHostGrid() {
        assertEquals(7..7, visibleTerminalRows(rows = 8, cursor = 7, capacity = 0))
        assertEquals(2..4, visibleTerminalRows(rows = 8, cursor = 4, capacity = 3))
        assertEquals(0..2, visibleTerminalRows(rows = 8, cursor = 0, capacity = 3))
        assertEquals(0..7, visibleTerminalRows(rows = 8, cursor = -1, capacity = 3))
        assertEquals(0..7, visibleTerminalRows(rows = 8, cursor = 7, capacity = 8))
    }

    @Test
    fun terminalModesDriveKeysAndPaste() = TerminalEngine().use { vt ->
        assertEquals("\u001b[A", vt.key(TerminalKey.Up).decodeToString())
        assertEquals("\r", vt.key(TerminalKey.Enter).decodeToString())
        assertEquals("\t", vt.key(TerminalKey.Tab).decodeToString())
        assertEquals("\u007f", vt.key(TerminalKey.Backspace).decodeToString())
        assertEquals("\u0003", vt.text("c", CTRL).decodeToString())
        assertEquals("\u001bx", vt.text("x", ALT).decodeToString())
        assertEquals("中文", vt.text("中文").decodeToString())
        assertEquals("hello", vt.paste("hello").decodeToString())
        vt.write("\u001b[?1;2004h")
        assertTrue(vt.mode(1))
        assertEquals("\u001bOA", vt.key(TerminalKey.Up).decodeToString())
        assertEquals("\u001b[200~你好\nworld\u001b[201~", vt.paste("你好\nworld").decodeToString())
        vt.write("\u001b[?1;2004l")
        assertFalse(vt.mode(2004))
    }

    @Test
    fun moreKeysMatchAgentAndShellNavigationOrder() = TerminalEngine().use { vt ->
        val navigation = listOf("\u001b[Z", "\u001b[D", "\u001b[A", "\u001b[B", "\u001b[C")
        fun encoded(shell: Boolean) = terminalMoreKeys(shell).map { encodeKeyBarToken(vt, it).decodeToString() }

        assertEquals(listOf("/", "@") + navigation, encoded(shell = false))
        assertEquals(listOf("\u0012", "~") + navigation, encoded(shell = true))
    }

    @Test
    fun keyBarTokensEncodeShiftTabPunctuationAndCtrlR() = TerminalEngine().use { vt ->
        assertEquals("\t", encodeKeyBarToken(vt, "tab").decodeToString())
        assertEquals("\t", encodeKeyBarToken(vt, "^I").decodeToString())
        assertEquals("\u001b[Z", encodeKeyBarToken(vt, "shiftTab").decodeToString())
        assertArrayEquals(
            vt.key(TerminalKey.Tab, ALT or SHIFT),
            encodeKeyBarToken(vt, "shiftTab", ALT),
        )
        assertEquals("|", encodeKeyBarToken(vt, "|").decodeToString())
        assertEquals("/", encodeKeyBarToken(vt, "/").decodeToString())
        assertEquals("@", encodeKeyBarToken(vt, "@").decodeToString())
        assertEquals("~", encodeKeyBarToken(vt, "~").decodeToString())
        assertEquals("\u001b/", encodeKeyBarToken(vt, "/", ALT).decodeToString())
        assertEquals("\u001b~", encodeKeyBarToken(vt, "~", ALT).decodeToString())
        assertEquals("\u0012", encodeKeyBarToken(vt, "^R").decodeToString())
        assertEquals("\u0003", encodeKeyBarToken(vt, "^C").decodeToString())
        assertEquals("\u0004", encodeKeyBarToken(vt, "^D").decodeToString())
        assertEquals("\u001a", encodeKeyBarToken(vt, "^Z").decodeToString())
        assertEquals("\u000c", encodeKeyBarToken(vt, "^L").decodeToString())
        assertEquals("hello", encodeKeyBarToken(vt, "paste") { "hello" }.decodeToString())
        assertTrue(encodeKeyBarToken(vt, "ctrl").isEmpty())
        assertTrue(encodeKeyBarToken(vt, "alt").isEmpty())
        assertTrue(encodeKeyBarToken(vt, "unknown").isEmpty())
    }

    @Test
    fun scrollRoutesByActiveScreenAndMouseProtocol() = TerminalEngine().use { vt ->
        vt.resized(Resized("s", 1, 40, 20, 10, 16, Controller.You))
        assertNull(vt.wheel(true, 2f, 3f))
        for (screen in listOf(47, 1047, 1049)) {
            vt.write("\u001b[?${screen}h\u001b[?1007h")
            assertEquals("\u001b[B", vt.wheel(false, 2f, 3f)!!.decodeToString())
            vt.write("\u001b[?${screen}l")
            assertNull(vt.wheel(true, 2f, 3f))
        }
        for (mode in listOf(9, 1000, 1002, 1003)) {
            vt.write("\u001b[?${mode}h")
            assertTrue(vt.capturesMouse())
            vt.write("\u001b[?${mode}l")
        }
        vt.write("\u001b[?1002;1006h")
        assertEquals("\u001b[<64;3;4M", vt.wheel(true, 2f, 3f)!!.decodeToString())
        assertEquals("\u001b[<0;3;4M\u001b[<0;3;4m", vt.click(2f, 3f).decodeToString())
        vt.write("\u001b[?1016h")
        assertEquals("\u001b[<65;20;48M", vt.wheel(false, 2f, 3f)!!.decodeToString())
    }

    @Test
    fun chunkedSnapshotRestoresRepAndUnfinishedCsiBeforeOutput() = TerminalEngine().use { vt ->
        fun chunk(text: String, more: Boolean) =
            Snapshot("s", 5, 30, 4, 9, 16, TerminalBytes(text.encodeToByteArray()), more, "Z", 3)
        vt.snapshot(chunk("abc\u001b[", true))
        assertNull(vt.frame())
        vt.snapshot(chunk("2", false))
        vt.write("b")
        val frame = vt.frame(true)!!
        assertEquals(5, frame.size)
        assertEquals(5, frame[0]!![2])
        assertEquals('Z'.code, frame[1]!![20])
        vt.write("\u001b[4;1H\u001b]8;;https://example.org\u0007中\u001b]8;;\u0007")
        val changes = vt.frame()!!
        assertNull(changes[2])
        assertEquals(1, changes[4]!![1] ushr 16)
        assertEquals("https://example.org", vt.link(0, 3))
    }
    @Test
    fun lightThemesKeepAnsiWhiteVisibleWithDefaultOrAnsiBlackBackground() = TerminalEngine().use { vt ->
        for (theme in RunnerThemes.LIGHT_THEMES) {
            vt.theme(theme, TerminalCursorStyle.Block, false)
            val text = "\u001b[37mW\u001b[40mW"
            vt.snapshot(Snapshot("s", 1, 32, 4, data = TerminalBytes(text.encodeToByteArray()), more = false))
            val row = TerminalRow(vt.frame(true)!![1]!!, 32)
            for (x in 0..1) {
                assertEquals(theme.id, theme.terminal.foreground.toInt(), row.foreground(x))
                assertNotEquals(theme.id, row.background(x), row.foreground(x))
            }
        }
    }

    @Test
    fun snapshotPaletteDoesNotReplaceLocalAnsiColorsOrBreakLiveOsc() = TerminalEngine().use { vt ->
        val theme = RunnerThemes.RunnerLight
        vt.theme(theme, TerminalCursorStyle.Block, false)
        val host = "\u001b]4;7;rgb:dc/dc/e0\u001b\\\u001b]4;0;rgb:1c/1d/23\u001b\\"
        val snapshot = host + "\u001b[37mW\u001b[40mB\u001b[0;37"
        vt.snapshot(Snapshot("s", 1, 32, 4, data = TerminalBytes(snapshot.encodeToByteArray()),
            more = false, unfinishedLen = 6))
        vt.write("mL")
        val row = TerminalRow(vt.frame(true)!![1]!!, 32)
        assertEquals("WBL", row.glyphs.take(3).joinToString(""))
        for (x in 0..2) assertEquals(theme.terminal.foreground.toInt(), row.foreground(x))
        assertEquals(theme.terminal.selection.toInt(), row.background(1))
        vt.write("\u001b]4;7;rgb:01/02/03\u0007X")
        assertEquals(0xff010203.toInt(), TerminalRow(vt.frame()!![1]!!, 32).foreground(3))
    }

    @Test
    fun malformedGridAndLateFramesLeaveEngineUsableUntilClosed() {
        val vt = TerminalEngine()
        val snapshot = Snapshot("s", 1, 0, 0, data = TerminalBytes(), more = false, precedingChar = "")
        val resize = Resized("s", 2, 0, 0, 0, 0, Controller.You)
        vt.use {
            it.snapshot(snapshot)
            it.resized(resize)
            val frame = it.frame(true)!!
            assertEquals(1, frame[0]!![0])
            assertEquals(2, frame.size)
            it.resized(resize.copy(cols = 40, rows = 20))
            it.write("ok")
            assertEquals(2, it.frame(true)!![0]!![2])
        }
        vt.snapshot(snapshot)
        vt.resized(resize)
        vt.write("ignored")
        assertNull(vt.frame(true))
    }

    @Test
    fun themeColorsStylesAndWideGraphemesSurviveSnapshot() = TerminalEngine().use { vt ->
        for (theme in RunnerThemes.ALL) {
            vt.theme(theme, TerminalCursorStyle.Bar, true)
            val text = "\u001b[31;1;3;4;9mR\u001b[0;38;2;1;2;3;48;5;196;7mB\u001b[0m你好😀"
            vt.snapshot(Snapshot("s", 1, 32, 4, data = TerminalBytes(text.encodeToByteArray()), more = false))
            val frame = vt.frame(true)!!
            val row = TerminalRow(frame[1]!!, 32)
            assertEquals(theme.terminal.background.toInt(), frame[0]!![1])
            assertEquals(0, frame[0]!![4])
            assertEquals(1, frame[0]!![5])
            assertEquals(theme.terminal.red.toInt(), row.foreground(0))
            assertEquals(0x143, row.flags(0))
            assertEquals(0xff010203.toInt(), row.background(1))
            assertEquals(0xffff0000.toInt(), row.foreground(1))
            assertEquals("RB你好😀", row.glyphs.joinToString("").trim())
        }
    }

    @Test
    fun scrollbackAndSelectionPreserveWrappedUrlsAndHardLineBreaks() = TerminalEngine().use { vt ->
        vt.resized(Resized("s", 1, 20, 3, 9, 15, Controller.Desktop))
        vt.write("https://example.com/a\r\nnext\r\nlast")
        fun rows(): Array<TerminalRow?> {
            val frame = vt.frame(true)!!
            return Array(3) { TerminalRow(frame[it + 1]!!, 20) }
        }
        assertEquals("last", rows().selectedText(20, 40..59))
        vt.scroll(-1)
        val prior = rows()
        assertEquals("https://example.com/a", prior.linkAt(0, 1))
        assertEquals("https://example.com/a\nnext", prior.selectedText(20, 0..59))
        vt.scroll(0)
        assertEquals("last", rows().selectedText(20, 40..59))
    }
}
