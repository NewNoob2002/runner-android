package com.wycstudios.runner.android.terminal.view

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalInputTest {
    @Test
    fun liveTerminalInputTypeAllowsCjkCompositionWithoutPasswordVariation() {
        val textClass = LIVE_TERMINAL_INPUT_TYPE and InputType.TYPE_MASK_CLASS
        val variation = LIVE_TERMINAL_INPUT_TYPE and InputType.TYPE_MASK_VARIATION
        val flags = LIVE_TERMINAL_INPUT_TYPE and InputType.TYPE_MASK_FLAGS

        assertEquals(InputType.TYPE_CLASS_TEXT, textClass)
        assertEquals(InputType.TYPE_TEXT_VARIATION_NORMAL, variation)
        assertNotEquals(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, variation)
        assertNotEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, variation)
        assertTrue(flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        assertTrue(flags and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
    }

    @Test
    fun planImeDrainHoldsActiveComposingAndEmitsCommittedText() {
        assertEquals(ImeDrainPlan("", 0, false), planImeDrain("", -1, -1))
        assertEquals(ImeDrainPlan("", 0, false), planImeDrain("ni'hao", 0, 6))
        assertEquals(ImeDrainPlan("你好", 2, true), planImeDrain("你好", -1, -1))
        assertEquals(ImeDrainPlan("你好", 2, true), planImeDrain("你好", 2, 2))
        assertEquals(ImeDrainPlan("第一行\r第二行\r", 9, true), planImeDrain("第一行\r\n第二行\n", -1, -1))
    }

    @Test
    fun planImeDrainSplitsCommittedPrefixBeforeRemainingComposing() {
        assertEquals(
            ImeDrainPlan(emitText = "你好", deletePrefixLength = 2, clearAll = false),
            planImeDrain("你好shijie", composingStart = 2, composingEnd = 8),
        )
        assertEquals(
            ImeDrainPlan(emitText = "你好", deletePrefixLength = 2, clearAll = false),
            planImeDrain("你好shijie", composingStart = 8, composingEnd = 2),
        )
    }

    @Test
    fun planImeDeleteRoutesComposingDeletesToBufferAndRemainderToTerminal() {
        assertEquals(
            ImeDeleteSplit(
                bufferBefore = 0,
                bufferAfter = 0,
                hasBufferSelection = false,
                terminalBackspaces = 1,
                terminalDeletes = 0,
            ),
            planImeDelete(
                beforeAvailable = 0,
                afterAvailable = 0,
                hasSelection = false,
                beforeLength = 1,
                afterLength = 0,
            ),
        )

        assertEquals(
            ImeDeleteSplit(
                bufferBefore = 1,
                bufferAfter = 0,
                hasBufferSelection = false,
                terminalBackspaces = 0,
                terminalDeletes = 0,
            ),
            planImeDelete(
                beforeAvailable = 6,
                afterAvailable = 0,
                hasSelection = false,
                beforeLength = 1,
                afterLength = 0,
            ),
        )

        assertEquals(
            ImeDeleteSplit(
                bufferBefore = 1,
                bufferAfter = 1,
                hasBufferSelection = false,
                terminalBackspaces = 2,
                terminalDeletes = 1,
            ),
            planImeDelete(
                beforeAvailable = 1,
                afterAvailable = 1,
                hasSelection = false,
                beforeLength = 3,
                afterLength = 2,
            ),
        )

        val selectionSplit = planImeDelete(
            beforeAvailable = 2,
            afterAvailable = 2,
            hasSelection = true,
            beforeLength = 1,
            afterLength = 0,
        )
        assertTrue(selectionSplit.hasBufferSelection)
        assertEquals(0, selectionSplit.terminalBackspaces)
        assertEquals(0, selectionSplit.terminalDeletes)

        val clamped = planImeDelete(
            beforeAvailable = 0,
            afterAvailable = 0,
            hasSelection = false,
            beforeLength = 500,
            afterLength = -4,
        )
        assertEquals(128, clamped.terminalBackspaces)
        assertEquals(0, clamped.terminalDeletes)
        assertFalse(clamped.hasBufferSelection)
    }
}
