package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.keyguard.keyboard.R

/**
 * Custom view for rendering the keyboard.
 * Handles drawing, touch events, and visual feedback.
 *
 * Layout is derived from the key list every measure pass, so a layout with a
 * different number of rows (the five-row phone keypad) is always fully visible
 * and every row is scaled to fit the view width.
 */
class KeyGuardKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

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
    private var pressedKey: KeyGuardKeyboard.Key? = null
    private var currentSuggestions: List<String> = emptyList()
    private var selectedSuggestionIndex: Int = -1

    // Key repeat handling
    private val handler = Handler(Looper.getMainLooper())
    private var isRepeating: Boolean = false
    private val keyRepeatRunnable = object : Runnable {
        override fun run() {
            val key = pressedKey ?: return
            if (key.isRepeatable && isRepeating) {
                handleKeyPress(key)
                handler.postDelayed(this, KEY_REPEAT_DELAY)
            }
        }
    }

    // Preferences
    private val prefs: SharedPreferences =
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_REPEAT_DELAY = 50L // milliseconds
        private const val KEY_REPEAT_START_DELAY = 500L
        private const val SUGGESTION_BAR_HEIGHT_DP = 40f
        private const val KEY_HEIGHT_DP = 50f
        private const val MIN_KEY_HEIGHT_DP = 28f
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

    private fun rowCount(): Int =
        if (keys.isEmpty()) 4 else keys.maxOf { it.row } + 1

    /**
     * Width of a 1-unit key that lets the widest row fit inside [available].
     */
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
        // Top padding, suggestion bar, the gap before the first row, the rows
        // themselves with a gap between each, and the bottom padding.
        val chrome = suggestionBarHeight + edgePadding * 2 + rowSpacing * rows

        val naturalHeight = baseKeyHeight * rows + chrome
        val height = if (availableHeight > 0 && naturalHeight > availableHeight) {
            // Shrink keys so every row stays on screen instead of clipping the last one.
            keyHeight = ((availableHeight - chrome) / rows).coerceAtLeast(dp(MIN_KEY_HEIGHT_DP))
            keyHeight * rows + chrome
        } else {
            keyHeight = baseKeyHeight
            naturalHeight
        }

        setMeasuredDimension(width, height.toInt())
    }

    private fun firstRowTop(): Float = edgePadding + suggestionBarHeight + rowSpacing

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
                pressedKey == key -> keyPressedColor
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (y < edgePadding + suggestionBarHeight && currentSuggestions.isNotEmpty()) {
                    val index = (x / (contentWidth / currentSuggestions.size)).toInt()
                    if (index in currentSuggestions.indices) {
                        selectedSuggestionIndex = index
                        invalidate()
                        handleSuggestionTap(currentSuggestions[index])
                    }
                    return true
                }

                pressedKey = findKeyAt(x, y)
                pressedKey?.let { key ->
                    invalidate()
                    if (key.isRepeatable) {
                        isRepeating = true
                        handler.postDelayed(keyRepeatRunnable, KEY_REPEAT_START_DELAY)
                    }
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val key = findKeyAt(x, y)
                if (key != pressedKey) {
                    pressedKey = key
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(keyRepeatRunnable)
                isRepeating = false

                val key = pressedKey
                pressedKey = null
                invalidate()
                key?.let { handleKeyPress(it) }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(keyRepeatRunnable)
                isRepeating = false
                pressedKey = null
                invalidate()
                return true
            }
        }

        return super.onTouchEvent(event)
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

        if (prefs.getBoolean("key_vibration", true)) {
            performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            )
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

    private fun handleSuggestionTap(suggestion: String) {
        val service = context as? KeyGuardInputMethodService ?: return
        service.onSuggestionSelected(suggestion)
    }
}
