package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.keyguard.keyboard.R

/**
 * Custom view for rendering the keyboard.
 *
 * Touch handling follows what production Android keyboards do:
 *
 * - A key is committed the moment its pointer goes down, not when it lifts.
 *   Committing on lift loses characters and reverses order during rollover
 *   typing: with "w" down and "o" pressed next, releasing "o" before "w"
 *   emitted "ow", and a press that never produced a clean lift emitted nothing
 *   at all. Committing on down makes the emitted order the press order.
 * - Every pointer is tracked by id, so two thumbs landing at once each produce
 *   their own key press.
 * - Movement only changes the highlight, and only past the system touch slop.
 * - Key repeat belongs to the pointer that started it.
 *
 * The draw and touch paths are allocation-free per frame: row geometry is
 * computed once per layout pass, the pressed-key lookup is a set membership
 * test, and the system haptic setting is read once instead of once per key.
 */
class KeyGuardKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private class Press(
        val pointerId: Int,
        val key: KeyGuardKeyboard.Key,
        val downX: Float,
        val downY: Float
    ) {
        var highlight: KeyGuardKeyboard.Key? = key
        var repeat: Runnable? = null
        var previewShown = false
    }

    /** Geometry for one row, computed once per layout pass. */
    private class RowLayout(
        val top: Float,
        val keys: List<KeyGuardKeyboard.Key>,
        val startX: Float,
        val widths: FloatArray
    )

    private lateinit var keyboard: KeyGuardKeyboard
    private var keys: List<KeyGuardKeyboard.Key> = emptyList()
    private var rows: List<RowLayout> = emptyList()
    private var suggestionEngine: SuggestionEngine? = null

    private var keyWidth: Float = 0f
    private var keyHeight: Float = 0f
    private var baseKeyHeight: Float = 0f
    private var keySpacing: Float = 0f
    private var rowSpacing: Float = 0f
    private var edgePadding: Float = 0f
    private var suggestionBarHeight: Float = 0f
    private var keyCornerRadius: Float = 0f

    /** Width from the last measure pass; `width` is 0 until the view is laid out. */
    private var contentWidth: Float = 0f

    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop

    private val keyPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyTextPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyHintPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionBgPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyRect: RectF = RectF()

    private var keyboardBgColor: Int = 0
    private var keyBgColor: Int = 0
    private var keyPressedColor: Int = 0
    private var keyTextColor: Int = 0
    private var keyHintColor: Int = 0
    private var specialKeyBgColor: Int = 0
    private var activeKeyBgColor: Int = 0

    private val presses = LinkedHashMap<Int, Press>()
    private val highlightedCodes = HashSet<Int>(4)
    private var currentSuggestions: List<String> = emptyList()
    private var selectedSuggestionIndex: Int = -1

    private var preview: KeyPreviewPopup? = null
    private var previewEnabled: Boolean = true

    private val handler = Handler(Looper.getMainLooper())

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)

    /**
     * Settings.System.getInt crosses a Binder to the settings provider, so it is
     * cached and refreshed by an observer instead of read on every key press.
     */
    private var systemHapticEnabled: Int = 1
    private val hapticObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            systemHapticEnabled = readSystemHaptic()
        }
    }
    private var hapticObserverRegistered = false

    companion object {
        private const val KEY_REPEAT_DELAY = 50L
        private const val KEY_REPEAT_START_DELAY = 400L
        private const val SUGGESTION_BAR_HEIGHT_DP = 40f
        private const val KEY_HEIGHT_DP = 50f
        private const val MIN_KEY_HEIGHT_DP = 28f
        private const val HAPTIC_SETTING = "haptic_feedback_enabled"
    }

    private inner class RepeatRunnable(private val pointerId: Int) : Runnable {
        override fun run() {
            val press = presses[pointerId] ?: return
            if (!press.key.isRepeatable) return
            if (press.highlight?.code != press.key.code) return
            handleKeyPress(press.key)
            handler.postDelayed(this, KEY_REPEAT_DELAY)
        }
    }

    init {
        setupPaints()
        setupDimensions()
        applyTheme()
        previewEnabled = prefs.getBoolean("key_popup", true)
        systemHapticEnabled = readSystemHaptic()
        registerHapticObserver()
    }

    private fun dp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics
    )

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics
    )

    private fun setupPaints() {
        keyPaint.style = Paint.Style.FILL
        keyTextPaint.textAlign = Paint.Align.CENTER
        keyHintPaint.textAlign = Paint.Align.CENTER
        suggestionPaint.textAlign = Paint.Align.CENTER
        suggestionBgPaint.style = Paint.Style.FILL

        keyTextPaint.textSize = sp(20f)
        keyHintPaint.textSize = sp(9f)
        suggestionPaint.textSize = sp(16f)
    }

    private fun setupDimensions() {
        baseKeyHeight = dp(KEY_HEIGHT_DP)
        keyHeight = baseKeyHeight
        keySpacing = dp(3f)
        rowSpacing = dp(5f)
        edgePadding = dp(4f)
        suggestionBarHeight = dp(SUGGESTION_BAR_HEIGHT_DP)
        keyCornerRadius = dp(6f)
    }

    private fun applyTheme() {
        val isDark =
            resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        if (isDark) {
            keyboardBgColor = ContextCompat.getColor(context, R.color.keyboard_bg_dark)
            keyBgColor = ContextCompat.getColor(context, R.color.key_bg_dark)
            keyPressedColor = ContextCompat.getColor(context, R.color.key_pressed_dark)
            keyTextColor = ContextCompat.getColor(context, R.color.key_text_dark)
            keyHintColor = ContextCompat.getColor(context, R.color.key_hint_text_dark)
            specialKeyBgColor = ContextCompat.getColor(context, R.color.key_action_bg)
            activeKeyBgColor = ContextCompat.getColor(context, R.color.accent)
        } else {
            keyboardBgColor = ContextCompat.getColor(context, R.color.keyboard_bg_light)
            keyBgColor = ContextCompat.getColor(context, R.color.key_bg_light)
            keyPressedColor = ContextCompat.getColor(context, R.color.key_pressed_light)
            keyTextColor = ContextCompat.getColor(context, R.color.key_text_light)
            keyHintColor = ContextCompat.getColor(context, R.color.key_hint_text_light)
            specialKeyBgColor = ContextCompat.getColor(context, R.color.key_action_bg)
            activeKeyBgColor = ContextCompat.getColor(context, R.color.accent)
        }

        setBackgroundColor(keyboardBgColor)
        keyTextPaint.color = keyTextColor
        keyHintPaint.color = keyHintColor
        suggestionPaint.color = keyTextColor
    }

    private fun readSystemHaptic(): Int = try {
        Settings.System.getInt(context.contentResolver, HAPTIC_SETTING, 1)
    } catch (e: Exception) {
        1
    }

    private fun registerHapticObserver() {
        if (hapticObserverRegistered) return
        try {
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(HAPTIC_SETTING), false, hapticObserver
            )
            hapticObserverRegistered = true
        } catch (e: Exception) {
            // Observer is an optimisation; the cached value still works.
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerHapticObserver()
    }

    override fun onDetachedFromWindow() {
        preview?.dismiss()
        handler.removeCallbacksAndMessages(null)
        if (hapticObserverRegistered) {
            try {
                context.contentResolver.unregisterContentObserver(hapticObserver)
            } catch (e: Exception) {
                // ignore
            }
            hapticObserverRegistered = false
        }
        super.onDetachedFromWindow()
    }

    fun setKeyboard(keyboard: KeyGuardKeyboard) {
        this.keyboard = keyboard
        // Snapshot: the keyboard rebuilds its list in place, so holding its live
        // list would make every "did the layout change?" check read the new
        // state and never see a change.
        this.keys = keyboard.getKeys().toList()
        rebuildLayout()
        requestLayout()
        invalidate()
    }

    fun setSuggestionEngine(engine: SuggestionEngine) {
        this.suggestionEngine = engine
    }

    /**
     * Re-read the key list after the layout state changed.
     *
     * A label-only change (shift, caps lock) must not trigger a measure pass:
     * that used to run on every typed letter. Only a change in row count needs
     * new geometry.
     */
    fun updateKeyboard() {
        if (!::keyboard.isInitialized) return
        val previousRowCount = if (keys.isEmpty()) 0 else keys.maxOf { it.row } + 1
        keys = keyboard.getKeys().toList()
        val newRowCount = if (keys.isEmpty()) 0 else keys.maxOf { it.row } + 1

        if (newRowCount != previousRowCount || contentWidth <= 0f) {
            requestLayout()
        } else {
            rebuildLayout()
            invalidate()
        }
    }

    fun updateSuggestions(suggestions: List<String>) {
        if (currentSuggestions == suggestions) return
        currentSuggestions = suggestions
        selectedSuggestionIndex = -1
        invalidate()
    }

    fun clearSuggestions() {
        if (currentSuggestions.isEmpty()) return
        currentSuggestions = emptyList()
        selectedSuggestionIndex = -1
        invalidate()
    }

    fun getVisibleSuggestions(): List<String> = currentSuggestions

    fun getActivePressCount(): Int = presses.size

    /** The preview window, for tests and for the IME to dismiss. */
    fun getPreview(): KeyPreviewPopup? = preview

    fun dismissPreview() {
        presses.values.forEach { it.previewShown = false }
        preview?.dismiss()
    }

    // ---- Layout ---------------------------------------------------------

    private fun rowCount(): Int =
        if (keys.isEmpty()) 4 else keys.maxOf { it.row } + 1

    private fun computeKeyWidth(available: Float): Float {
        if (keys.isEmpty() || available <= 0f) return available / 10f
        var widest = Float.MAX_VALUE
        for (row in keys.groupBy { it.row }.values) {
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            if (units <= 0f) continue
            val gaps = keySpacing * (row.size - 1)
            val candidate = (available - gaps) / units
            if (candidate < widest) widest = candidate
        }
        return if (widest == Float.MAX_VALUE || widest <= 0f) available / 10f else widest
    }

    private fun firstRowTop(): Float = edgePadding + suggestionBarHeight + rowSpacing

    /** Compute row positions and key widths once, so drawing and hit testing just read them. */
    private fun rebuildLayout() {
        if (keys.isEmpty() || keyWidth <= 0f) {
            rows = emptyList()
            return
        }
        val grouped = keys.groupBy { it.row }
        val out = ArrayList<RowLayout>(grouped.size)
        var top = firstRowTop()
        for (rowKeys in grouped.values) {
            val totalWidth = rowKeys.sumOf { it.width.toDouble() }.toFloat() * keyWidth
            val totalSpacing = (rowKeys.size - 1) * keySpacing
            val startX = (contentWidth - totalWidth - totalSpacing) / 2f
            val widths = FloatArray(rowKeys.size) { keyWidth * rowKeys[it].width }
            out.add(RowLayout(top, rowKeys, startX, widths))
            top += keyHeight + rowSpacing
        }
        rows = out
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val availableHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            0
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }

        contentWidth = width.toFloat()
        keyWidth = computeKeyWidth(contentWidth - edgePadding * 2)
        val rowCount = rowCount().coerceAtLeast(1)
        val chrome = suggestionBarHeight + edgePadding * 2 + rowSpacing * rowCount

        val naturalHeight = baseKeyHeight * rowCount + chrome
        val height = if (availableHeight > 0 && naturalHeight > availableHeight) {
            keyHeight = ((availableHeight - chrome) / rowCount).coerceAtLeast(dp(MIN_KEY_HEIGHT_DP))
            keyHeight * rowCount + chrome
        } else {
            keyHeight = baseKeyHeight
            naturalHeight
        }

        setMeasuredDimension(width, height.toInt())
        rebuildLayout()
    }

    // ---- Drawing --------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (rows.isEmpty()) {
            canvas.drawColor(keyboardBgColor)
            return
        }

        drawSuggestionsBar(canvas)

        // One pass to collect what is pressed; drawing then does a set lookup
        // per key instead of scanning every pointer.
        highlightedCodes.clear()
        for (press in presses.values) {
            press.highlight?.let { highlightedCodes.add(it.code) }
        }

        val textOffset = -(keyTextPaint.descent() + keyTextPaint.ascent()) / 2
        for (row in rows) {
            drawKeyRow(canvas, row, textOffset)
        }
    }

    private fun drawSuggestionsBar(canvas: Canvas) {
        suggestionBgPaint.color = keyboardBgColor
        canvas.drawRect(0f, edgePadding, contentWidth, edgePadding + suggestionBarHeight, suggestionBgPaint)

        if (currentSuggestions.isEmpty()) return

        val slotWidth = contentWidth / currentSuggestions.size
        val textOffset = -(suggestionPaint.descent() + suggestionPaint.ascent()) / 2
        val textY = edgePadding + suggestionBarHeight / 2 + textOffset

        currentSuggestions.forEachIndexed { index, suggestion ->
            val left = index * slotWidth
            if (index == selectedSuggestionIndex) {
                suggestionBgPaint.color = keyPressedColor
                canvas.drawRect(left, edgePadding, left + slotWidth, edgePadding + suggestionBarHeight, suggestionBgPaint)
            }
            suggestionPaint.color = keyTextColor
            canvas.drawText(suggestion, left + slotWidth / 2, textY, suggestionPaint)
        }
    }

    private fun drawKeyRow(canvas: Canvas, row: RowLayout, textOffset: Float) {
        var currentX = row.startX
        val centerY = row.top + keyHeight / 2 + textOffset
        val hintY = row.top + keyHeight * 0.82f

        for (i in row.keys.indices) {
            val key = row.keys[i]
            val actualWidth = row.widths[i]

            val bgColor = when {
                key.code in highlightedCodes -> keyPressedColor
                key.isActive -> activeKeyBgColor
                key.isModifier -> specialKeyBgColor
                else -> keyBgColor
            }

            keyRect.set(currentX, row.top, currentX + actualWidth, row.top + keyHeight)
            keyPaint.color = bgColor
            canvas.drawRoundRect(keyRect, keyCornerRadius, keyCornerRadius, keyPaint)

            keyTextPaint.color = keyTextColor
            canvas.drawText(key.label, keyRect.centerX(), centerY, keyTextPaint)

            if (key.hintLabel.isNotEmpty()) {
                canvas.drawText(key.hintLabel, keyRect.centerX(), hintY, keyHintPaint)
            }

            currentX += actualWidth + keySpacing
        }
    }

    // ---- Touch ----------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                onPointerDown(event.getPointerId(index), event.getX(index), event.getY(index))
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    onPointerMove(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                onPointerUp(event.getPointerId(event.actionIndex))
            }

            MotionEvent.ACTION_CANCEL -> cancelAllPresses()
        }
        return true
    }

    private fun onPointerDown(pointerId: Int, x: Float, y: Float) {
        if (y < edgePadding + suggestionBarHeight && currentSuggestions.isNotEmpty()) {
            val index = (x / (contentWidth / currentSuggestions.size)).toInt()
            if (index in currentSuggestions.indices) {
                selectedSuggestionIndex = index
                invalidate()
                handleSuggestionTap(currentSuggestions[index])
                return
            }
            // A tap that misses every suggestion slot used to be swallowed
            // here; fall through so it can still resolve to a key.
        }

        val key = resolveKeyAt(x, y) ?: return
        val press = Press(pointerId, key, x, y)
        presses[pointerId] = press

        // Commit first. The preview is feedback, so it must never sit between
        // the press and the character reaching the editor.
        handleKeyPress(key)
        showPreview(press, key)

        if (key.isRepeatable) {
            val runnable = RepeatRunnable(pointerId)
            press.repeat = runnable
            handler.postDelayed(runnable, KEY_REPEAT_START_DELAY)
        }

        invalidate()
    }

    /**
     * Show the shared preview for this press. Only text keys get one, and only
     * while the finger is still on the key.
     */
    private fun showPreview(press: Press, key: KeyGuardKeyboard.Key) {
        if (!previewEnabled) return
        // Space is the one key that gets no preview.
        if (key.code == KeyGuardKeyboard.KEYCODE_SPACE) return
        if (InputPolicies.textToCommit(key.code, false) == null) return

        val bounds = keyBounds(key) ?: return
        val popup = preview ?: KeyPreviewPopup(context).also { preview = it }
        popup.show(this, key.label, bounds.centerX(), bounds.top)
        press.previewShown = true
    }

    private fun hidePreview(press: Press) {
        if (!press.previewShown) return
        press.previewShown = false
        // Keep the window up while another finger is still previewing a key:
        // showing and dismissing it once per finger is window-manager work on
        // the main thread in the middle of a fast burst.
        if (presses.values.none { it.previewShown }) {
            preview?.dismiss()
        }
    }

    private fun onPointerMove(pointerId: Int, x: Float, y: Float) {
        val press = presses[pointerId] ?: return

        val dx = x - press.downX
        val dy = y - press.downY
        if (dx * dx + dy * dy <= (touchSlop * touchSlop).toFloat()) return

        val key = findKeyAt(x, y)
        if (key?.code == press.highlight?.code && key?.row == press.highlight?.row) return

        press.highlight = key
        if (key?.code != press.key.code) {
            press.repeat?.let { handler.removeCallbacks(it) }
            press.repeat = null
            hidePreview(press)
        }
        invalidate()
    }

    private fun onPointerUp(pointerId: Int) {
        val press = presses.remove(pointerId) ?: return
        press.repeat?.let { handler.removeCallbacks(it) }
        press.repeat = null
        hidePreview(press)
        invalidate()
    }

    private fun cancelAllPresses() {
        for (press in presses.values) {
            press.repeat?.let { handler.removeCallbacks(it) }
            press.repeat = null
            press.previewShown = false
        }
        presses.clear()
        preview?.dismiss()
        invalidate()
    }

    /**
     * The key a touch at (x, y) means.
     *
     * Exact hit first. If the point falls in the few pixels between two keys,
     * or in the gap above the top row, the nearest key centre wins, because a
     * fast thumb does not land dead centre and a tap in a dead gap used to
     * produce no character at all. Bounded to the key area so a tap in the
     * suggestion bar can never resolve to a letter.
     */
    fun resolveKeyAt(x: Float, y: Float): KeyGuardKeyboard.Key? {
        findKeyAt(x, y)?.let { return it }
        if (rows.isEmpty()) return null

        val firstTop = rows.first().top
        val lastBottom = rows.last().top + keyHeight
        if (y < firstTop - rowSpacing || y > lastBottom + rowSpacing) return null

        var best: KeyGuardKeyboard.Key? = null
        var bestDistance = Float.MAX_VALUE
        val limit = keyWidth * 0.75f
        val limitSquared = limit * limit

        for (row in rows) {
            var currentX = row.startX
            val centreY = row.top + keyHeight / 2f
            for (i in row.keys.indices) {
                val width = row.widths[i]
                val dx = x - (currentX + width / 2f)
                val dy = y - centreY
                val distance = dx * dx + dy * dy
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = row.keys[i]
                }
                currentX += width + keySpacing
            }
        }

        return if (best != null && bestDistance <= limitSquared) best else null
    }

    /** Key under (x, y), reading the precomputed row geometry. */
    fun findKeyAt(x: Float, y: Float): KeyGuardKeyboard.Key? {
        for (row in rows) {
            if (y < row.top || y > row.top + keyHeight) continue
            var currentX = row.startX
            for (i in row.keys.indices) {
                val width = row.widths[i]
                if (x >= currentX && x <= currentX + width) return row.keys[i]
                currentX += width + keySpacing
            }
            return null
        }
        return null
    }

    /** Bounds of a key in view coordinates, or null when it is not on screen. */
    fun keyBounds(key: KeyGuardKeyboard.Key): RectF? {
        for (row in rows) {
            var currentX = row.startX
            for (i in row.keys.indices) {
                val width = row.widths[i]
                if (row.keys[i].code == key.code && row.keys[i].row == key.row) {
                    return RectF(currentX, row.top, currentX + width, row.top + keyHeight)
                }
                currentX += width + keySpacing
            }
        }
        return null
    }

    private fun handleKeyPress(key: KeyGuardKeyboard.Key) {
        val service = context as? KeyGuardInputMethodService ?: return

        if (shouldVibrate()) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }

        when (key.code) {
            KeyGuardKeyboard.KEYCODE_SHIFT -> service.onKey(KeyGuardKeyboard.KEYCODE_SHIFT)
            KeyGuardKeyboard.KEYCODE_DELETE -> service.handleBackspace()
            KeyGuardKeyboard.KEYCODE_ENTER -> service.handleEnter()
            KeyGuardKeyboard.KEYCODE_MODE_CHANGE -> service.onKey(KeyGuardKeyboard.KEYCODE_MODE_CHANGE)
            KeyGuardKeyboard.KEYCODE_SPACE -> service.handleSpace()
            else -> service.onKey(key.code)
        }
    }

    /** Haptics need both the keyboard switch and the system touch-feedback setting. */
    private fun shouldVibrate(): Boolean =
        InputPolicies.shouldVibrate(prefs.getBoolean("key_vibration", true), systemHapticEnabled)

    private fun handleSuggestionTap(suggestion: String) {
        val service = context as? KeyGuardInputMethodService ?: return
        service.onSuggestionSelected(suggestion)
    }
}
