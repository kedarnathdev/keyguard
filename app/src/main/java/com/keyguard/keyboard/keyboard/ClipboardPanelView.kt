package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The clipboard panel that replaces the keys while it is open.
 *
 * It is built in code rather than inflated from XML so it can be themed with
 * whatever palette the keyboard is wearing, and it rebuilds its rows only when
 * the history changes - the keyboard's own draw path is untouched.
 *
 * What it offers, which is what a phone keyboard's clipboard is expected to do:
 * tap a clip to paste it, pin a clip so it survives clearing and eviction,
 * delete one clip, clear every unpinned clip, and see how many clips are held.
 */
class ClipboardPanelView(
    context: Context,
    private val listener: Listener
) : LinearLayout(context) {

    interface Listener {
        fun onPaste(text: String)
        fun onDelete(id: Long)
        fun onTogglePin(id: Long)
        fun onClearUnpinned()
        fun onClose()

        /** Open KeyGuard's own settings, where Diagnostics lives. */
        fun onOpenDiagnostics()
    }

    /**
     * A fixed-size icon button.
     *
     * The row's controls used to be TextViews holding "★" and "✕". Their size
     * came from text measurement and from whatever glyph the device's font
     * supplied, which on a real phone rendered the star as a dot and the cross
     * as two short strokes a few dp tall - and the wrap-content width left
     * nothing to hit. A drawn path at a fixed dp size inside a fixed touch
     * target cannot shrink, whatever font the device ships.
     */
    private class IconButton(
        context: Context,
        private val kind: Kind,
        private val iconSizeDp: Float,
        private val touchSizeDp: Float
    ) : View(context) {

        enum class Kind { STAR_FILLED, STAR_OUTLINE, CLOSE }

        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private var iconSize = 0f
        private var filled = false

        init {
            isClickable = true
            isFocusable = true
        }

        fun configure(color: Int, filled: Boolean) {
            this.filled = filled
            iconPaint.color = color
            iconPaint.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
            invalidate()
        }

        private fun buildPath() {
            val size = iconSizeDp * resources.displayMetrics.density
            if (size == iconSize && path.isEmpty.not()) return
            iconSize = size
            val scale = size / 24f
            val source = when (kind) {
                Kind.CLOSE -> Path().apply {
                    moveTo(6.5f, 6.5f)
                    lineTo(17.5f, 17.5f)
                    moveTo(17.5f, 6.5f)
                    lineTo(6.5f, 17.5f)
                }
                else -> starPath()
            }
            path.set(source)
            path.transform(Matrix().apply { setScale(scale, scale) })
            iconPaint.strokeWidth = 2.2f * scale
            iconPaint.strokeCap = Paint.Cap.ROUND
        }

        private fun starPath(): Path = Path().apply {
            val points = 5
            val outer = 10.2f
            val inner = 4.4f
            for (index in 0 until points * 2) {
                val radius = if (index % 2 == 0) outer else inner
                val angle = -Math.PI / 2 + index * Math.PI / points
                val x = 12f + (radius * Math.cos(angle)).toFloat()
                val y = 12f + (radius * Math.sin(angle)).toFloat()
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val side = (touchSizeDp * resources.displayMetrics.density).toInt()
            setMeasuredDimension(side, side)
        }

        override fun onDraw(canvas: Canvas) {
            buildPath()
            if (iconSize <= 0f) return
            canvas.save()
            canvas.translate(
                (width - iconSize) / 2f,
                (height - iconSize) / 2f
            )
            canvas.drawPath(path, iconPaint)
            canvas.restore()
        }
    }

    private val header: LinearLayout = LinearLayout(context)
    private val title: TextView = TextView(context)
    private val countLabel: TextView = TextView(context)
    private val clearButton: TextView = TextView(context)
    private val closeButton: TextView = TextView(context)
    private val scroll: ScrollView = ScrollView(context)
    private val rows: LinearLayout = LinearLayout(context)
    private val empty: TextView = TextView(context)

    /**
     * One quiet line at the bottom saying what the code reader can see, so a
     * missing chip explains itself without anyone opening Settings.
     */
    private val status: TextView = TextView(context)

    private var theme: KeyboardTheme = KeyboardThemes.gboardDark

    init {
        orientation = VERTICAL
        setPadding(dp(8f), dp(6f), dp(8f), dp(4f))

        buildHeader()
        buildBody()
    }

    private fun buildHeader() {
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8f), 0, dp(4f), 0)

        title.text = "Clipboard"
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.gravity = Gravity.CENTER_VERTICAL

        countLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        countLabel.setPadding(dp(8f), 0, 0, 0)
        countLabel.gravity = Gravity.CENTER_VERTICAL

        clearButton.text = "Clear"
        clearButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        clearButton.gravity = Gravity.CENTER
        clearButton.setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        clearButton.contentDescription = "Clear copied items that are not pinned"
        clearButton.setOnClickListener { listener.onClearUnpinned() }

        closeButton.text = "\u2715"
        closeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        closeButton.gravity = Gravity.CENTER
        closeButton.setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        closeButton.contentDescription = "Close the clipboard and go back to the keys"
        closeButton.setOnClickListener { listener.onClose() }

        header.addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        header.addView(countLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        header.addView(View(context), LayoutParams(0, 1, 1f))
        header.addView(clearButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        header.addView(closeButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(44f)))
    }

    private fun buildBody() {
        rows.orientation = VERTICAL
        scroll.isFillViewport = true
        scroll.addView(rows, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        empty.gravity = Gravity.CENTER
        empty.text = "Nothing copied yet.\nCopy something and it will appear here."

        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        status.setPadding(dp(4f), dp(4f), dp(4f), dp(6f))
        status.visibility = GONE
        status.setOnClickListener { listener.onOpenDiagnostics() }
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** Show, or hide with null, the line that explains a missing code chip. */
    fun setStatus(text: String?) {
        status.text = text ?: ""
        status.visibility = if (text.isNullOrBlank()) GONE else VISIBLE
    }

    fun getStatusText(): String? =
        if (status.visibility == VISIBLE) status.text?.toString() else null

    /** Paint the panel in the keyboard's current theme. */
    fun setTheme(theme: KeyboardTheme) {
        this.theme = theme
        setBackgroundColor(theme.keyboardBackground)
        title.setTextColor(theme.keyText)
        countLabel.setTextColor(theme.keyHintText)
        clearButton.setTextColor(theme.keyText)
        closeButton.setTextColor(theme.keyText)
        empty.setTextColor(theme.keyHintText)
        status.setTextColor(theme.keyHintText)
        for (index in 0 until rows.childCount) {
            styleRow(rows.getChildAt(index) as LinearLayout)
        }
    }

    /** Show these clips, newest pinned first. */
    fun bind(entries: List<ClipboardHistory.Entry>) {
        rows.removeAllViews()
        empty.visibility = if (entries.isEmpty()) VISIBLE else GONE
        scroll.visibility = if (entries.isEmpty()) GONE else VISIBLE

        val pinned = entries.count { it.pinned }
        countLabel.text = when {
            entries.isEmpty() -> ""
            pinned > 0 -> "${entries.size} \u00b7 $pinned pinned"
            else -> "${entries.size}"
        }

        for (entry in entries) {
            rows.addView(buildRow(entry), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun buildRow(entry: ClipboardHistory.Entry): LinearLayout {
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(10f), dp(8f), dp(4f), dp(8f))
        row.tag = entry.id

        val text = TextView(context)
        text.text = entry.text.replace('\n', ' ')
        text.maxLines = 2
        text.ellipsize = TextUtils.TruncateAt.END
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        text.setTextColor(theme.keyText)
        text.setPadding(0, 0, dp(8f), 0)

        val pin = IconButton(
            context,
            if (entry.pinned) IconButton.Kind.STAR_FILLED else IconButton.Kind.STAR_OUTLINE,
            ICON_SIZE_DP,
            TOUCH_SIZE_DP
        ).apply {
            contentDescription = if (entry.pinned) "Unpin this clip" else "Pin this clip"
            configure(
                if (entry.pinned) theme.activeKeyBackground else theme.keyHintText,
                entry.pinned
            )
            setOnClickListener { listener.onTogglePin(entry.id) }
        }

        val delete = IconButton(context, IconButton.Kind.CLOSE, ICON_SIZE_DP, TOUCH_SIZE_DP).apply {
            contentDescription = "Delete this clip"
            configure(theme.keyHintText, false)
            setOnClickListener { listener.onDelete(entry.id) }
        }

        row.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(pin, LayoutParams(dp(TOUCH_SIZE_DP), dp(TOUCH_SIZE_DP)))
        row.addView(delete, LayoutParams(dp(TOUCH_SIZE_DP), dp(TOUCH_SIZE_DP)))
        row.setOnClickListener { listener.onPaste(entry.text) }
        row.setOnLongClickListener {
            listener.onTogglePin(entry.id)
            true
        }

        styleRow(row)
        return row
    }

    private fun styleRow(row: LinearLayout) {
        val background = GradientDrawable().apply {
            setColor(theme.keyBackground)
            cornerRadius = dp(8f).toFloat()
        }
        row.background = background
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(4f)
        row.layoutParams = params
    }

    /** How many clip rows are on screen, for tests. */
    fun getRowCount(): Int = rows.childCount

    /** The clip text of a row, for tests. */
    fun getRowText(index: Int): String? =
        (rows.getChildAt(index) as? LinearLayout)?.getChildAt(0)?.let { (it as TextView).text?.toString() }

    companion object {
        /** The drawn icon's size, fixed in dp so it cannot be squeezed by the row. */
        const val ICON_SIZE_DP = 20f

        /** The tappable box around each icon: a 44dp minimum touch target. */
        const val TOUCH_SIZE_DP = 44f
    }

    private fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics
    ).toInt()
}
