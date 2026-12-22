package com.wycstudios.runner.android.terminal.view

import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.getSystemService
import com.wycstudios.runner.android.terminal.ALT
import com.wycstudios.runner.android.terminal.CTRL
import com.wycstudios.runner.android.terminal.SHIFT
import com.wycstudios.runner.android.terminal.TerminalKey

// Avoid TYPE_TEXT_VARIATION_VISIBLE_PASSWORD because Gboard treats password fields as ASCII-only
// and blocks Chinese/CJK IME composition.
internal const val LIVE_TERMINAL_INPUT_TYPE: Int =
    InputType.TYPE_CLASS_TEXT or
        InputType.TYPE_TEXT_VARIATION_NORMAL or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
        InputType.TYPE_TEXT_FLAG_MULTI_LINE

internal data class ImeDrainPlan(
    val emitText: String,
    val deletePrefixLength: Int,
    val clearAll: Boolean,
)

internal data class ImeDeleteSplit(
    val bufferBefore: Int,
    val bufferAfter: Int,
    val hasBufferSelection: Boolean,
    val terminalBackspaces: Int,
    val terminalDeletes: Int,
)

internal fun normalizeTerminalImeText(raw: CharSequence): String =
    raw.toString().replace("\r\n", "\r").replace('\n', '\r')

internal fun planImeDrain(
    bufferText: CharSequence,
    composingStart: Int,
    composingEnd: Int,
): ImeDrainPlan {
    if (bufferText.isEmpty()) return ImeDrainPlan("", 0, false)
    val length = bufferText.length
    val hasComposing = composingStart >= 0 && composingEnd >= 0 && composingStart != composingEnd
    if (!hasComposing) {
        return ImeDrainPlan(
            emitText = normalizeTerminalImeText(bufferText),
            deletePrefixLength = length,
            clearAll = true,
        )
    }
    val start = minOf(composingStart, composingEnd).coerceIn(0, length)
    val end = maxOf(composingStart, composingEnd).coerceIn(0, length)
    if (start == end) {
        return ImeDrainPlan(
            emitText = normalizeTerminalImeText(bufferText),
            deletePrefixLength = length,
            clearAll = true,
        )
    }
    if (start > 0) {
        return ImeDrainPlan(
            emitText = normalizeTerminalImeText(bufferText.subSequence(0, start)),
            deletePrefixLength = start,
            clearAll = false,
        )
    }
    return ImeDrainPlan("", 0, false)
}

internal fun planImeDelete(
    beforeAvailable: Int,
    afterAvailable: Int,
    hasSelection: Boolean,
    beforeLength: Int,
    afterLength: Int,
): ImeDeleteSplit {
    val before = beforeLength.coerceIn(0, 128)
    val after = afterLength.coerceIn(0, 128)
    if (hasSelection) {
        return ImeDeleteSplit(
            bufferBefore = before,
            bufferAfter = after,
            hasBufferSelection = true,
            terminalBackspaces = 0,
            terminalDeletes = 0,
        )
    }
    val availBefore = beforeAvailable.coerceAtLeast(0)
    val availAfter = afterAvailable.coerceAtLeast(0)
    val bufBefore = minOf(before, availBefore)
    val bufAfter = minOf(after, availAfter)
    return ImeDeleteSplit(
        bufferBefore = bufBefore,
        bufferAfter = bufAfter,
        hasBufferSelection = false,
        terminalBackspaces = before - bufBefore,
        terminalDeletes = after - bufAfter,
    )
}

internal fun ClipboardManager.readText(context: Context): String? =
    primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()

internal class TerminalInput(
    private val view: View,
    info: EditorInfo,
    private val text: (String, Int) -> Unit,
    private val key: (TerminalKey, Int) -> Unit,
) : BaseInputConnection(view, true) {
    private var batchDepth = 0
    private var swallowedDelDown = false

    val hasComposingText: Boolean
        get() = !editable.isNullOrEmpty()

    init {
        info.inputType = LIVE_TERMINAL_INPUT_TYPE
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        info.initialSelStart = 0
        info.initialSelEnd = 0
    }

    override fun beginBatchEdit(): Boolean {
        batchDepth++
        return super.beginBatchEdit()
    }

    override fun endBatchEdit(): Boolean {
        val result = super.endBatchEdit()
        if (batchDepth > 0) batchDepth--
        if (batchDepth == 0) drainAndSync()
        return result
    }

    override fun setComposingText(value: CharSequence?, newCursorPosition: Int): Boolean {
        val result = super.setComposingText(value, newCursorPosition)
        if (batchDepth == 0) drainAndSync()
        return result
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        val result = super.setComposingRegion(start, end)
        if (batchDepth == 0) drainAndSync()
        return result
    }

    override fun commitText(value: CharSequence?, newCursorPosition: Int): Boolean {
        val result = super.commitText(value, newCursorPosition)
        if (batchDepth == 0) drainAndSync()
        return result
    }

    override fun finishComposingText(): Boolean {
        val result = super.finishComposingText()
        if (batchDepth == 0) drainAndSync()
        return result
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        val result = super.setSelection(start, end)
        if (batchDepth == 0) syncSelection()
        return result
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val buf = editable
        val s = buf?.let { Selection.getSelectionStart(it).coerceIn(0, it.length) } ?: 0
        val e = buf?.let { Selection.getSelectionEnd(it).coerceIn(0, it.length) } ?: 0
        val start = minOf(s, e)
        val end = maxOf(s, e)
        val split = planImeDelete(
            beforeAvailable = start,
            afterAvailable = if (buf != null) buf.length - end else 0,
            hasSelection = start != end,
            beforeLength = beforeLength,
            afterLength = afterLength,
        )
        if (split.bufferBefore > 0 || split.bufferAfter > 0 || split.hasBufferSelection) {
            super.deleteSurroundingText(split.bufferBefore, split.bufferAfter)
        }
        repeat(split.terminalBackspaces) { key(TerminalKey.Backspace, 0) }
        repeat(split.terminalDeletes) { key(TerminalKey.Delete, 0) }
        if (batchDepth == 0) drainAndSync()
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        val buf = editable
        val s = buf?.let { Selection.getSelectionStart(it).coerceIn(0, it.length) } ?: 0
        val e = buf?.let { Selection.getSelectionEnd(it).coerceIn(0, it.length) } ?: 0
        val start = minOf(s, e)
        val end = maxOf(s, e)
        val beforeCp = if (buf != null && start > 0) Character.codePointCount(buf, 0, start) else 0
        val afterCp = if (buf != null && end < buf.length) Character.codePointCount(buf, end, buf.length) else 0
        val split = planImeDelete(
            beforeAvailable = beforeCp,
            afterAvailable = afterCp,
            hasSelection = start != end,
            beforeLength = beforeLength,
            afterLength = afterLength,
        )
        if (split.bufferBefore > 0 || split.bufferAfter > 0 || split.hasBufferSelection) {
            super.deleteSurroundingTextInCodePoints(split.bufferBefore, split.bufferAfter)
        }
        repeat(split.terminalBackspaces) { key(TerminalKey.Backspace, 0) }
        repeat(split.terminalDeletes) { key(TerminalKey.Delete, 0) }
        if (batchDepth == 0) drainAndSync()
        return true
    }

    override fun performEditorAction(actionCode: Int): Boolean {
        flushComposing()
        key(TerminalKey.Enter, 0)
        return true
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_DEL) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (hasComposingText) {
                    swallowedDelDown = true
                    deleteSurroundingTextInCodePoints(1, 0)
                    return true
                }
                swallowedDelDown = false
            } else if (event.action == KeyEvent.ACTION_UP && swallowedDelDown) {
                swallowedDelDown = false
                return true
            }
        } else if (event.action == KeyEvent.ACTION_DOWN && hasComposingText && event.terminalKey() != null) {
            flushComposing()
        }
        return super.sendKeyEvent(event)
    }

    override fun closeConnection() {
        val buf = editable
        if (buf != null) {
            removeComposingSpans(buf)
            buf.clear()
            Selection.setSelection(buf, 0)
        }
        batchDepth = 0
        swallowedDelDown = false
        super.closeConnection()
    }

    fun flushComposing() {
        val buf = editable ?: return
        if (buf.isEmpty()) return
        batchDepth = 0
        removeComposingSpans(buf)
        drainAndSync()
    }

    private fun drainAndSync() {
        val buf = editable ?: return
        val plan = planImeDrain(
            bufferText = buf,
            composingStart = getComposingSpanStart(buf),
            composingEnd = getComposingSpanEnd(buf),
        )
        if (plan.clearAll) {
            removeComposingSpans(buf)
            buf.clear()
            Selection.setSelection(buf, 0)
        } else if (plan.deletePrefixLength > 0) {
            buf.delete(0, plan.deletePrefixLength.coerceAtMost(buf.length))
            if (Selection.getSelectionStart(buf) < 0 || Selection.getSelectionEnd(buf) < 0) {
                Selection.setSelection(buf, buf.length)
            }
        } else if (buf.isEmpty()) {
            removeComposingSpans(buf)
            Selection.setSelection(buf, 0)
        }
        syncSelection()
        if (plan.emitText.isNotEmpty()) text(plan.emitText, 0)
    }

    private fun syncSelection() {
        val buf = editable ?: return
        val imm = view.context.getSystemService<InputMethodManager>() ?: return
        val selStart = Selection.getSelectionStart(buf).coerceIn(0, buf.length)
        val selEnd = Selection.getSelectionEnd(buf).coerceIn(0, buf.length)
        val compStart = getComposingSpanStart(buf)
        val compEnd = getComposingSpanEnd(buf)
        if (compStart >= 0 && compEnd > compStart && compEnd <= buf.length) {
            imm.updateSelection(view, selStart, selEnd, compStart, compEnd)
        } else {
            imm.updateSelection(view, selStart, selEnd, -1, -1)
        }
    }
}

internal fun KeyEvent.terminalKey(): TerminalKey? = when (keyCode) {
    KeyEvent.KEYCODE_DEL -> TerminalKey.Backspace
    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> TerminalKey.Enter
    KeyEvent.KEYCODE_ESCAPE -> TerminalKey.Escape
    KeyEvent.KEYCODE_TAB -> TerminalKey.Tab
    KeyEvent.KEYCODE_DPAD_UP -> TerminalKey.Up
    KeyEvent.KEYCODE_DPAD_DOWN -> TerminalKey.Down
    KeyEvent.KEYCODE_DPAD_LEFT -> TerminalKey.Left
    KeyEvent.KEYCODE_DPAD_RIGHT -> TerminalKey.Right
    KeyEvent.KEYCODE_MOVE_HOME -> TerminalKey.Home
    KeyEvent.KEYCODE_MOVE_END -> TerminalKey.End
    KeyEvent.KEYCODE_FORWARD_DEL -> TerminalKey.Delete
    KeyEvent.KEYCODE_PAGE_UP -> TerminalKey.PageUp
    KeyEvent.KEYCODE_PAGE_DOWN -> TerminalKey.PageDown
    else -> null
}

internal fun KeyEvent.terminalMods() =
    (if (isCtrlPressed) CTRL else 0) or (if (isAltPressed) ALT else 0) or (if (isShiftPressed) SHIFT else 0)
