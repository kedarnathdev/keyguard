package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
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
 *   at all. Committing on down makes the emitted order the press order and
 *   makes a character impossible to drop.
 * - Every pointer is tracked by id, so two thumbs landing at once, or a second
 *   finger going down while the first is still held, each produce their own
 *   key press instead of overwriting one shared "current key".
 * - Movement only changes the highlight, and only once it exceeds the system
 *   touch slop, so a small jitter during a fast tap does not flicker the key.
 * - Key repeat belongs to the pointer that started it.
 */
class KeyGuardKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** One finger holding one key. */
    private class Press(
        val pointerId: Int,
        val key: KeyGuardKeyboard.Key,
        val downX: Float,
        val downY: Float
    ) {
        var highlight: KeyGuardKeyboard.Key? = key
        var repeat: Runnable? = null
    }

    private lateinit var keyboard: KeyGuardKeyboard
    private var keys: List<KeyGuardKeyboard.Key> = emptyList()
    private var suggestionEngine: SuggestionEngine? = null

    // Dimensions, in pixels, recomputed on measure.
    private var keyWidth: Float = 0f
    private var keyHeight: Float = 0f
    private var baseKeyHeight: Float = 0f
    private var keySpacing: Float = 0f
    private var rowSpacing: Float = 0f
    private var edgePadding: Float = 0f
    private var suggestionBarHeight: Float = 0f

    /** Width from the last measure pass; `width` is 0 until the view is laid out. */
    private var contentWidth: Float = 0f

    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop

    // Paints
    private val keyPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyTextPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyHintPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionBgPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyRect: RectF = RectF()

    // Theme colors
    private var keyboardBgColor: Int = 0
    private var keyBgColor: Int = 0
    private var keyPressedColor: Int = 0
    private var keyTextColor: Int = 0
    private var keyHintColor: Int = 0
    private var specialKeyBgColor: Int = 0
    private var activeKeyBgColor: Int = 0

    // State
    private val presses = LinkedHashMap<Int, Press>()
    private var currentSuggestions: List<String> = emptyList()
    private var selectedSuggestionIndex: Int = -1

    private val handler = Handler(Looper.getMainLooper())

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_REPEAT_DELAY = 50L
        private const val KEY_REPEAT_START_DELAY = 400L
        private const val SUGGESTION_BAR_HEIGHT_DP = 40f
        private const val KEY_HEIGHT_DP = 50f
        private const val MIN_KEY_HEIGHT_DP = 28f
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

    fun setKeyboard(keyboard: KeyGuardKeyboard) {
        this.keyboard = keyboard
        this.keys = keyboard.getKeys()
        requestLayout()
        invalidate()
    }

    fun setSuggestionEngine(engine: SuggestionEngine) {
        this.suggestionEngine = engine
    }

    /** Re-read the key list after the layout state changed, then redraw. */
    fun updateKeyboard() {
        if (::keyboard.isInitialized) {
            keys = keyboard.getKeys()
            requestLayout()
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

    /** Number of fingers currently holding a key. */
    fun getActivePressCount(): Int = presses.size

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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val availableHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            0
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }

        contentWidth = width.toFloat()
        keyWidth = computeKeyWidth(contentWidth - edgePadding * 2)
        val rows = rowCount().coerceAtLeast(1)
        val chrome = suggestionBarHeight + edgePadding * 2 + rowSpacing * rows

        val naturalHeight = baseKeyHeight * rows + chrome
        val height = if (availableHeight > 0 && naturalHeight > availableHeight) {
            keyHeight = ((availableHeight - chrome) / rows).coerceAtLeast(dp(MIN_KEY_HEIGHT_DP))
            keyHeight * rows + chrome
        } else {
            keyHeight = baseKeyHeight
            naturalHeight
        }

        setMeasuredDimension(width, height.toInt())
    }

    private fun firstRowTop(): Float = edgePadding + suggestionBarHeight + rowSpacing

    // ---- Drawing --------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (!::keyboard.isInitialized || keys.isEmpty()) {
            canvas.drawColor(keyboardBgColor)
            return
        }

        drawSuggestionsBar(canvas)

        var currentY = firstRowTop()
        for (rowKeys in keys.groupBy { it.row }.values) {
            drawKeyRow(canvas, rowKeys, currentY)
            currentY += keyHeight + rowSpacing
        }
    }

    private fun drawSuggestionsBar(canvas: Canvas) {
        suggestionBgPaint.color = keyboardBgColor
        canvas.drawRect(0f, edgePadding, contentWidth, edgePadding + suggestionBarHeight, suggestionBgPaint)

        if (currentSuggestions.isEmpty()) return

        val slotWidth = contentWidth / currentSuggestions.size
        currentSuggestions.forEachIndexed { index, suggestion ->
            val left = index * slotWidth
            val right = (index + 1) * slotWidth

            if (index == selectedSuggestionIndex) {
                suggestionBgPaint.color = keyPressedColor
                canvas.drawRect(left, edgePadding, right, edgePadding + suggestionBarHeight, suggestionBgPaint)
            }

            suggestionPaint.color = keyTextColor
            val textY = edgePadding + suggestionBarHeight / 2 -
                (suggestionPaint.descent() + suggestionPaint.ascent()) / 2
            canvas.drawText(suggestion, left + slotWidth / 2, textY, suggestionPaint)
        }
    }

    private fun drawKeyRow(canvas: Canvas, rowKeys: List<KeyGuardKeyboard.Key>, startY: Float) {
        val totalWidth = rowKeys.sumOf { it.width.toDouble() }.toFloat() * keyWidth
        val totalSpacing = (rowKeys.size - 1) * keySpacing
        var currentX = (contentWidth - totalWidth - totalSpacing) / 2

        for (key in rowKeys) {
            val actualWidth = keyWidth * key.width

            val bgColor = when {
                isHighlighted(key) -> keyPressedColor
                key.isActive -> activeKeyBgColor
                key.isModifier -> specialKeyBgColor
                else -> keyBgColor
            }

            keyRect.set(currentX, startY, currentX + actualWidth, startY + keyHeight)
            keyPaint.color = bgColor
            canvas.drawRoundRect(keyRect, dp(6f), dp(6f), keyPaint)

            keyTextPaint.color = keyTextColor
            val textY = startY + keyHeight / 2 - (keyTextPaint.descent() + keyTextPaint.ascent()) / 2
            canvas.drawText(key.label, keyRect.centerX(), textY, keyTextPaint)

            if (key.hintLabel.isNotEmpty()) {
                canvas.drawText(key.hintLabel, keyRect.centerX(), startY + keyHeight * 0.82f, keyHintPaint)
            }

            currentX += actualWidth + keySpacing
        }
    }

    private fun isHighlighted(key: KeyGuardKeyboard.Key): Boolean =
        presses.values.any { it.highlight?.code == key.code && it.highlight?.row == key.row }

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
                val index = event.actionIndex
                onPointerUp(event.getPointerId(index))
            }

            MotionEvent.ACTION_CANCEL -> cancelAllPresses()
        }
        return true
    }

    /**
     * A finger landed. Commit its key now: this is what keeps fast typing in
     * press order and stops a key from being lost when the finger lifts after
     * the next one has already gone down.
     */
    private fun onPointerDown(pointerId: Int, x: Float, y: Float) {
        if (y < edgePadding + suggestionBarHeight && currentSuggestions.isNotEmpty()) {
            val index = (x / (contentWidth / currentSuggestions.size)).toInt()
            if (index in currentSuggestions.indices) {
                selectedSuggestionIndex = index
                invalidate()
                handleSuggestionTap(currentSuggestions[index])
            }
            return
        }

        val key = findKeyAt(x, y) ?: return
        val press = Press(pointerId, key, x, y)
        presses[pointerId] = press

        handleKeyPress(key)

        if (key.isRepeatable) {
            val runnable = RepeatRunnable(pointerId)
            press.repeat = runnable
            handler.postDelayed(runnable, KEY_REPEAT_START_DELAY)
        }

        invalidate()
    }

    /**
     * Movement only moves the highlight, and only past the system touch slop,
     * so jitter during a fast tap does not flicker the key. Nothing is
     * committed here: the key already went down.
     */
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
        }
        invalidate()
    }

    private fun onPointerUp(pointerId: Int) {
        val press = presses.remove(pointerId) ?: return
        press.repeat?.let { handler.removeCallbacks(it) }
        press.repeat = null
        invalidate()
    }

    private fun cancelAllPresses() {
        for (press in presses.values) {
            press.repeat?.let { handler.removeCallbacks(it) }
            press.repeat = null
        }
        presses.clear()
        invalidate()
    }

    /** Key under (x, y), using the same geometry as [onDraw]. */
    fun findKeyAt(x: Float, y: Float): KeyGuardKeyboard.Key? {
        if (keys.isEmpty()) return null

        var currentY = firstRowTop()
        for (rowKeys in keys.groupBy { it.row }.values) {
            if (y >= currentY && y <= currentY + keyHeight) {
                val totalWidth = rowKeys.sumOf { it.width.toDouble() }.toFloat() * keyWidth
                val totalSpacing = (rowKeys.size - 1) * keySpacing
                var currentX = (contentWidth - totalWidth - totalSpacing) / 2

                for (key in rowKeys) {
                    val actualWidth = keyWidth * key.width
                    if (x >= currentX && x <= currentX + actualWidth) {
                        return key
                    }
                    currentX += actualWidth + keySpacing
                }
            }
            currentY += keyHeight + rowSpacing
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
    private fun shouldVibrate(): Boolean {
        val appSetting = prefs.getBoolean("key_vibration", true)
        val systemHaptic = try {
            Settings.System.getInt(context.contentResolver, "haptic_feedback_enabled", 1)
        } catch (e: Exception) {
            1
        }
        return InputPolicies.shouldVibrate(appSetting, systemHaptic)
    }

    private fun handleSuggestionTap(suggestion: String) {
        val service = context as? KeyGuardInputMethodService ?: return
        service.onSuggestionSelected(suggestion)
    }
}
