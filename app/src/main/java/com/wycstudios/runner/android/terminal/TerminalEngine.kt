package com.wycstudios.runner.android.terminal

import com.wycstudios.runner.android.models.companion.Resized
import com.wycstudios.runner.android.models.companion.Snapshot
import com.wycstudios.runner.android.stores.TerminalCursorStyle
import com.wycstudios.runner.android.ui.theme.RunnerThemeSpec

private object Ghostty {
    init { System.loadLibrary("runner_vt") }

    external fun create(): Long
    external fun free(handle: Long)
    external fun resize(handle: Long, cols: Int, rows: Int, width: Int, height: Int): Boolean
    external fun write(handle: Long, bytes: ByteArray, suffix: Int, preceding: Int)
    external fun theme(handle: Long, colors: IntArray, shape: Int, blink: Boolean)
    external fun mode(handle: Long, number: Int): Boolean
    external fun alternate(handle: Long): Boolean
    external fun frame(handle: Long, force: Boolean): Array<IntArray?>?
    external fun scroll(handle: Long, lines: Int)
    external fun link(handle: Long, x: Int, y: Int): ByteArray?
    external fun key(handle: Long, code: Int, mods: Int, unshifted: Int): ByteArray
    external fun paste(handle: Long, text: ByteArray): ByteArray
    external fun mouse(handle: Long, button: Int, release: Boolean, col: Float, row: Float): ByteArray
}

internal data class Grid(val cols: Int, val rows: Int, val cellWidth: Int, val cellHeight: Int)

// Physical key IDs and modifiers from ghostty/vt/key/event.h.
internal enum class TerminalKey(val code: Int) {
    Backspace(53), Enter(58), Tab(64), Delete(68), End(69), Home(71), PageDown(73), PageUp(74),
    Down(75), Left(76), Right(77), Up(78), Escape(120),
}

internal const val SHIFT = 1
internal const val CTRL = 2
internal const val ALT = 4

internal class TerminalEngine : AutoCloseable {
    private var handle = Ghostty.create().also { check(it != 0L) }
    private var snapshotInProgress = false
    private var applyTheme: (() -> Unit)? = null

    @Synchronized
    override fun close() {
        if (handle != 0L) Ghostty.free(handle)
        handle = 0
    }

    @Synchronized
    fun snapshot(frame: Snapshot) {
        if (handle == 0L) return
        if (!snapshotInProgress) resize(frame.cols, frame.rows, frame.cellWidth, frame.cellHeight, true)
        // The host repeats continuation metadata on every chunk. A suffix spanning a
        // boundary is still unfinished, so seeding REP before the last fragment is safe.
        Ghostty.write(handle, frame.data.bytes, if (frame.more) -1 else frame.unfinishedLen,
            frame.precedingChar?.takeIf { it.isNotEmpty() }?.codePointAt(0) ?: -1)
        snapshotInProgress = frame.more
    }

    @Synchronized
    fun disconnected() {
        snapshotInProgress = false
    }

    @Synchronized
    fun output(bytes: ByteArray) {
        if (handle != 0L) Ghostty.write(handle, bytes, -1, -1)
    }

    @Synchronized
    fun resized(frame: Resized) {
        if (handle != 0L) resize(frame.cols, frame.rows, frame.cellWidth, frame.cellHeight, false)
    }

    private fun resize(cols: Int, rows: Int, width: Int, height: Int, reset: Boolean) {
        if (reset) {
            // RIS alone does not discard a partial escape sequence from the old transport.
            val fresh = Ghostty.create().also { check(it != 0L) }
            Ghostty.free(handle)
            handle = fresh
            applyTheme?.invoke()
        }
        check(Ghostty.resize(
            handle, cols.coerceIn(1, 65535), rows.coerceIn(1, 65535),
            width.coerceAtLeast(1), height.coerceAtLeast(1),
        ))
    }

    @Synchronized
    fun theme(spec: RunnerThemeSpec, cursor: TerminalCursorStyle, blink: Boolean) {
        if (handle == 0L) return
        val t = spec.terminal
        val colors = longArrayOf(
            t.foreground, t.background, t.cursor,
            if (spec.isLight) t.selection else t.background, t.red, t.green, t.yellow,
            t.blue, spec.avatar.fixed[1], spec.avatar.fixed[3], t.foreground,
            t.dim, t.red, t.green, t.yellow, t.blue, spec.avatar.fixed[1], spec.avatar.fixed[3], t.foreground,
        )
        val shape = when (cursor) {
            TerminalCursorStyle.Bar -> 0
            TerminalCursorStyle.Block -> 1
            TerminalCursorStyle.Line -> 2
        }
        val palette = IntArray(colors.size) { colors[it].toInt() }
        applyTheme = { Ghostty.theme(handle, palette, shape, blink) }
        applyTheme?.invoke()
    }

    @Synchronized
    fun frame(force: Boolean = false) =
        if (handle == 0L || snapshotInProgress) null else Ghostty.frame(handle, force)

    @Synchronized
    fun link(x: Int, y: Int) = if (handle == 0L) null else Ghostty.link(handle, x, y)?.decodeToString()

    @Synchronized
    fun mode(number: Int) = handle != 0L && Ghostty.mode(handle, number)

    @Synchronized
    fun capturesMouse() = mode(9) || mode(1000) || mode(1002) || mode(1003)

    @Synchronized
    fun scroll(lines: Int) {
        if (handle != 0L) Ghostty.scroll(handle, lines)
    }

    @Synchronized
    fun key(key: TerminalKey, mods: Int = 0) = if (handle == 0L) byteArrayOf() else Ghostty.key(handle, key.code, mods, 0)

    @Synchronized
    fun text(text: String, mods: Int = 0): ByteArray {
        if (handle == 0L) return byteArrayOf()
        if (text.isEmpty() || mods and (CTRL or ALT) == 0) return text.encodeToByteArray()
        val first = text.first().lowercaseChar()
        if (first in 'a'..'z') {
            val encoded = Ghostty.key(handle, 20 + (first - 'a'), mods, first.code)
            if (encoded.isNotEmpty()) return encoded + text.drop(1).encodeToByteArray()
        }
        val prefix = if (mods and ALT != 0) "\u001b" else ""
        val modified = if (mods and CTRL != 0 && first in ' '..'_') {
            (first.code and 31).toChar() + text.drop(1)
        } else text
        return (prefix + modified).encodeToByteArray()
    }

    @Synchronized
    fun paste(text: String) = if (handle == 0L || text.isEmpty()) byteArrayOf() else Ghostty.paste(handle, text.encodeToByteArray())

    @Synchronized
    fun click(col: Float, row: Float) = if (handle == 0L) byteArrayOf() else
        Ghostty.mouse(handle, 1, false, col, row) + Ghostty.mouse(handle, 1, true, col, row)

    @Synchronized
    fun wheel(up: Boolean, col: Float, row: Float): ByteArray? = when {
        capturesMouse() -> Ghostty.mouse(handle, if (up) 4 else 5, false, col, row)
        handle != 0L && Ghostty.alternate(handle) && mode(1007) -> key(if (up) TerminalKey.Up else TerminalKey.Down)
        else -> null
    }
}
