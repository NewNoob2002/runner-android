package com.wycstudios.runner.android.terminal.view

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderNode
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.view.ActionMode
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import androidx.core.content.getSystemService
import androidx.core.graphics.withTranslation
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.terminal.Grid
import com.wycstudios.runner.android.terminal.TerminalController
import com.wycstudios.runner.android.terminal.TerminalKey
import com.wycstudios.runner.android.ui.theme.RunnerThemeSpec
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// Constructed by AndroidView with its retained session, never inflated from XML.
@SuppressLint("ViewConstructor")
internal class TerminalView(context: Context, private val controller: TerminalController) : View(context) {
    private val engine = controller.engine
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val margin = 8 * resources.displayMetrics.density
    private var cellWidth = 1f
    private var cellHeight = 1f
    private var baseline = 0f
    private var scale = 1f
    private var visibleRows = IntRange.EMPTY
    private var cols = 0
    private var rows = arrayOfNulls<TerminalRow>(0)
    private var nodes = emptyArray<RenderNode>()
    private var header = intArrayOf()
    private var force = true
    private var pending = true
    private var prefs: AppPreferences? = null
    private lateinit var theme: RunnerThemeSpec
    private val bundled by lazy {
        listOf("Regular", "Bold", "Italic", "BoldItalic").map {
            Typeface.createFromAsset(context.assets, "fonts/JetBrainsMonoNerdFontMono-$it.ttf")
        }
    }
    private lateinit var faces: List<Typeface>
    private var selection: IntRange? = null
        set(value) {
            field = value
            invalidate()
        }
    private var anchor = 0
    private var actions: ActionMode? = null
    private val scroller = OverScroller(context)
    private var lastY = 0
    private var remainder = 0f
    private var activeInput: TerminalInput? = null
    var live = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) activeInput = null
            if (isAttachedToWindow && hasFocus()) context.getSystemService<InputMethodManager>()?.restartInput(this)
        }
    var canAttach = false
    var onText: (String, Int) -> Unit = { _, _ -> }
    var onKey: (TerminalKey, Int) -> Unit = { _, _ -> }
    var onTap: () -> Unit = {}

    init {
        isFocusableInTouchMode = true
        contentDescription = "Terminal"
    }

    fun configure(next: AppPreferences, spec: RunnerThemeSpec) {
        if (prefs == next && theme == spec) return
        prefs = next
        theme = spec
        keepScreenOn = next.terminalKeepAwake
        faces = if (next.terminalFontName == AppPreferences.DEFAULT_TERMINAL_FONT) bundled
            else List(4) { Typeface.create(Typeface.MONOSPACE, it) }
        paint.typeface = faces.first()
        paint.textSize = next.terminalFontSizeSp * resources.displayMetrics.density * resources.configuration.fontScale
        cellWidth = paint.measureText("M")
        cellHeight = (paint.textSize * next.terminalLineHeight).roundToInt().toFloat()
        baseline = (cellHeight - paint.ascent() - paint.descent()) / 2f
        engine.theme(spec, next.terminalCursorStyle, next.terminalCursorBlink)
        viewport()
        force = true
        refresh()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = viewport()

    fun viewport() {
        if (width <= margin * 2 || height <= 0 || prefs == null) return
        controller.viewport(Grid(
            cols = ((width - margin * 2) / cellWidth).toInt().coerceIn(20, 512),
            rows = (height / cellHeight).toInt().coerceIn(8, 256),
            cellWidth = cellWidth.roundToInt(),
            cellHeight = cellHeight.roundToInt(),
        ))
        if (canAttach) controller.attach()
    }

    fun refresh() {
        pending = true
        postInvalidateOnAnimation()
    }

    private fun updateRows() {
        if (!pending) return
        pending = false
        val frame = engine.frame(force) ?: return
        header = frame[0]!!
        if (cols != header[0] || rows.size != frame.size - 1) {
            actions?.finish()
            selection = null
            cols = header[0]
            rows = arrayOfNulls(frame.size - 1)
            nodes = Array(rows.size) { RenderNode("Terminal row") }
        }
        for (y in rows.indices) {
            val data = frame[y + 1] ?: continue
            val row = TerminalRow(data, cols)
            rows[y] = row
            val node = nodes[y]
            node.setPosition(0, 0, (cols * cellWidth).toInt() + 1, cellHeight.toInt())
            drawRow(node.beginRecording(), row)
            node.endRecording()
        }
        force = false
    }

    private fun drawRow(canvas: Canvas, row: TerminalRow) {
        for (x in 0 until cols) {
            val bg = row.background(x)
            if (bg != header[1]) {
                paint.color = bg
                canvas.drawRect(x * cellWidth, 0f, (x + 1) * cellWidth, cellHeight, paint)
            }
        }
        for (x in 0 until cols) drawGlyph(canvas, row, x, row.foreground(x))
    }

    private fun drawGlyph(canvas: Canvas, row: TerminalRow, x: Int, color: Int) {
        val flags = row.flags(x)
        if (flags and 32 != 0 || row.width(x) >= 2) return
        val text = row.glyphs[x]
        if (text == " " && flags and 0x740 == 0) return
        paint.typeface = faces[flags and 3]
        paint.isStrikeThruText = flags and 64 != 0
        paint.isUnderlineText = flags and 0x700 != 0
        paint.color = color
        if (flags and 4 != 0) paint.alpha = 145
        val span = if (row.width(x) == 1) 2 else 1
        val left = x * cellWidth
        val available = cellWidth * span
        paint.textScaleX = min(1f, available / paint.measureText(text).coerceAtLeast(1f))
        canvas.drawText(text, left, baseline, paint)
        paint.textScaleX = 1f
    }

    override fun onDraw(canvas: Canvas) {
        updateRows()
        if (rows.isEmpty()) return
        // AndroidView can share its Canvas clip with the Compose header.
        paint.color = header[1]
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        visibleRows = visibleTerminalRows(rows.size, header[3], (height / cellHeight).toInt())
        val rowCount = visibleRows.last - visibleRows.first + 1
        scale = min(1f, min((width - margin * 2) / (cols * cellWidth), height / (rowCount * cellHeight)))
        if (scale <= 0f) return
        canvas.withTranslation(x = margin) {
            canvas.scale(scale, scale)
            for (y in visibleRows) {
                val row = rows[y] ?: continue
                canvas.withTranslation(y = (y - visibleRows.first) * cellHeight) {
                    if (canvas.isHardwareAccelerated && nodes[y].hasDisplayList()) canvas.drawRenderNode(nodes[y])
                    else drawRow(canvas, row)
                    selection?.let { range ->
                        val start = (range.first - y * cols).coerceAtLeast(0)
                        val end = (range.last - y * cols + 1).coerceAtMost(cols)
                        if (end > start) {
                            paint.color = theme.terminal.selection.toInt()
                            paint.alpha = 190
                            canvas.drawRect(start * cellWidth, 0f, end * cellWidth, cellHeight, paint)
                            for (x in start until end) drawGlyph(canvas, row, x, theme.terminal.foreground.toInt())
                        }
                    }
                    if (header[3] == y && header[2] in 0 until cols) drawCursor(canvas, row, header[2])
                }
            }
        }
    }

    private fun drawCursor(canvas: Canvas, row: TerminalRow, x: Int) {
        if (header[5] != 0) {
            val now = SystemClock.uptimeMillis()
            postInvalidateDelayed(550 - now % 550)
            if (now / 550 % 2 == 1L) return
        }
        val left = x * cellWidth
        val right = left + cellWidth * if (row.width(x) == 1) 2 else 1
        val edge = resources.displayMetrics.density * 1.5f
        paint.color = header[6]
        when (header[4]) {
            0 -> canvas.drawRect(left, 0f, left + edge, cellHeight, paint)
            2 -> canvas.drawRect(left, cellHeight - edge, right, cellHeight, paint)
            3 -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRect(left, 0f, right, cellHeight, paint)
                paint.style = Paint.Style.FILL
            }
            else -> {
                canvas.drawRect(left, 0f, right, cellHeight, paint)
                drawGlyph(canvas, row, x, theme.terminal.cursorAccent.toInt())
            }
        }
    }

    fun keyboard(show: Boolean) {
        val ime = context.getSystemService<InputMethodManager>() ?: return
        if (show && live) {
            if (!hasFocus()) requestFocus()
            if (!ime.isActive(this)) ime.restartInput(this)
            ime.showSoftInput(this, 0)
        } else {
            ime.hideSoftInputFromWindow(windowToken, 0)
        }
    }

    fun flushComposing() {
        activeInput?.flushComposing()
    }

    override fun onCheckIsTextEditor() = live

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!live) {
            activeInput = null
            return null
        }
        return TerminalInput(this, outAttrs, onText, onKey).also { activeInput = it }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (live) {
            if (keyCode == KeyEvent.KEYCODE_DEL && activeInput?.hasComposingText == true) {
                activeInput?.deleteSurroundingTextInCodePoints(1, 0)
                return true
            }
            val key = event.terminalKey()
            if (key != null) {
                activeInput?.flushComposing()
                onKey(key, event.terminalMods())
                return true
            }
            val cp = event.getUnicodeChar(event.metaState and (KeyEvent.META_SHIFT_ON or KeyEvent.META_CAPS_LOCK_ON))
            if (cp >= 32) {
                activeInput?.flushComposing()
                onText(String(Character.toChars(cp)), event.terminalMods())
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun MotionEvent.col() = ((x - margin) / scale / cellWidth).coerceIn(0f, cols - .01f)
    private fun MotionEvent.row() = (visibleRows.first + y / scale / cellHeight)
        .coerceIn(visibleRows.first.toFloat(), visibleRows.last + .99f)
    private fun MotionEvent.cell() = row().toInt() * cols + col().toInt()

    private fun scrollByPixels(distance: Float, col: Float, row: Float, fling: Boolean = false) {
        remainder += distance / (scale * cellHeight)
        val delta = remainder.toInt()
        if (delta == 0) return
        remainder -= delta
        val wheel = if (controller.interactive) engine.wheel(delta < 0, col, row) else null
        if (wheel == null) {
            engine.scroll(delta)
            refresh()
        } else if (fling) {
            scroller.forceFinished(true)
        } else if (wheel.isNotEmpty()) {
            controller.send(ByteArray(wheel.size * abs(delta).coerceAtMost(24)) { wheel[it % wheel.size] })
        }
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            remainder = 0f
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (actions != null) {
                actions?.finish()
                return true
            }
            val x = e.col().toInt()
            val y = e.row().toInt()
            val uri = (engine.link(x, y) ?: rows.linkAt(x, y))?.let(Uri::parse)
            if (uri != null && uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrEmpty()) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                return true
            }
            if (controller.interactive && engine.capturesMouse()) controller.send(engine.click(e.col(), e.row()))
            return this@TerminalView.performClick()
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            scrollByPixels(distanceY, e2.col(), e2.row())
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (controller.interactive && engine.wheel(true, e2.col(), e2.row()) != null) return false
            lastY = 0
            scroller.fling(0, 0, 0, -velocityY.toInt(), 0, 0, Int.MIN_VALUE, Int.MAX_VALUE)
            postInvalidateOnAnimation()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val y = e.row().toInt()
            val row = rows[y] ?: return
            val x = e.col().toInt()
            var first = x
            var last = x
            while (first > 0 && row.glyphs[first - 1] != " ") first--
            while (last + 1 < cols && row.glyphs[last + 1] != " ") last++
            anchor = y * cols + first
            selection = anchor..(y * cols + last)
        }
    })

    override fun performClick(): Boolean {
        super.performClick()
        if (live) onTap()
        return true
    }

    // GestureDetector calls performClick only for taps, after link and selection handling.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cols == 0 || rows.isEmpty() || scale <= 0f) return false
        if (selection != null && actions == null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val end = event.cell()
                    selection = minOf(anchor, end)..maxOf(anchor, end)
                }
                MotionEvent.ACTION_UP -> {
                    actions = startActionMode(selectionActions, ActionMode.TYPE_FLOATING)
                    if (actions == null) selection = null
                }
                MotionEvent.ACTION_CANCEL -> selection = null
            }
            return true
        }
        return gestures.onTouchEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && rows.isNotEmpty()) {
            scrollByPixels(-event.getAxisValue(MotionEvent.AXIS_VSCROLL) * cellHeight * scale, event.col(), event.row())
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onDetachedFromWindow() {
        actions?.finish()
        scroller.forceFinished(true)
        super.onDetachedFromWindow()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollByPixels((scroller.currY - lastY).toFloat(), 0f, 0f, fling = true)
            lastY = scroller.currY
            postInvalidateOnAnimation()
        }
    }

    private val selectionActions = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.add(0, 1, 0, android.R.string.copy)
            if (controller.interactive) menu.add(0, 2, 1, android.R.string.paste)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val clipboard = context.getSystemService<ClipboardManager>() ?: return false
            if (item.itemId == 1) {
                selection?.let { range ->
                    clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", rows.selectedText(cols, range)))
                }
            } else {
                clipboard.readText(context)?.let { controller.send(engine.paste(it)) }
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            selection = null
            actions = null
        }
    }
}
