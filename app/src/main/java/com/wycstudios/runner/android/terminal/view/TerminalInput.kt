package com.wycstudios.runner.android.terminal.view

import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import com.wycstudios.runner.android.terminal.ALT
import com.wycstudios.runner.android.terminal.CTRL
import com.wycstudios.runner.android.terminal.SHIFT
import com.wycstudios.runner.android.terminal.TerminalKey

internal fun ClipboardManager.readText(context: Context): String? =
    primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()

internal class TerminalInput(
    view: View,
    info: EditorInfo,
    private val text: (String, Int) -> Unit,
    private val key: (TerminalKey, Int) -> Unit,
) : BaseInputConnection(view, true) {
    init {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        info.initialSelStart = 0
        info.initialSelEnd = 0
    }

    override fun commitText(value: CharSequence?, newCursorPosition: Int): Boolean {
        editable?.clear()
        if (!value.isNullOrEmpty()) text(value.toString().replace("\r\n", "\r").replace('\n', '\r'), 0)
        return true
    }

    override fun finishComposingText(): Boolean {
        val pending = editable?.toString().orEmpty()
        super.finishComposingText()
        if (pending.isNotEmpty()) commitText(pending, 1)
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        if (!editable.isNullOrEmpty()) return super.deleteSurroundingText(beforeLength, afterLength)
        repeat(beforeLength.coerceIn(0, 128)) { key(TerminalKey.Backspace, 0) }
        repeat(afterLength.coerceIn(0, 128)) { key(TerminalKey.Delete, 0) }
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
        deleteSurroundingText(beforeLength, afterLength)

    override fun performEditorAction(actionCode: Int): Boolean {
        finishComposingText()
        key(TerminalKey.Enter, 0)
        return true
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
