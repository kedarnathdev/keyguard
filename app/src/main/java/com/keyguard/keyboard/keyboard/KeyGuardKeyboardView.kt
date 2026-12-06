package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.keyguard.keyboard.R

/**
 * Custom view for rendering the keyboard.
 * Handles drawing, touch events, and visual feedback.
 */
class KeyGuardKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    
    private lateinit var keyboard: KeyGuardKeyboard
    private var keys: List<KeyGuardKeyboard.Key> = emptyList()
    private var suggestionEngine: SuggestionEngine? = null
    
    // Dimensions
    private var keyWidth: Float = 0f
    private var keyHeight: Float = 0f
    private var keySpacing: Float = 4f
    private var rowSpacing: Float = 6f
    private var horizontalPadding: Float = 8f
    
    // Paints
    private val keyPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyTextPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyHintPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionBgPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    
    // Theme colors
    private var keyboardBgColor: Int = 0
    private var keyBgColor: Int = 0
    private var keyPressedColor: Int = 0
    private var keyTextColor: Int = 0
    private var keyHintColor: Int = 0
    private var specialKeyBgColor: Int = 0
    
    // State
    private var pressedKey: KeyGuardKeyboard.Key? = null
    private var currentSuggestions: List<String> = emptyList()
    private var selectedSuggestionIndex: Int = -1
    
    // Key repeat handling
    private val handler = Handler(Looper.getMainLooper())
    private var isRepeating: Boolean = false
    private val keyRepeatRunnable = object : Runnable {
        override fun run() {
            pressedKey?.let { key ->
                if (key.isRepeatable && isRepeating) {
                    handleKeyPress(key)
                    handler.postDelayed(this, KEY_REPEAT_DELAY)
                }
            }
        }
    }
    
    // Preferences
    private val prefs: SharedPreferences = context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
    
    companion object {
        private const val KEY_REPEAT_DELAY = 50L // milliseconds
        private const val KEY_REPEAT_START_DELAY = 500L
        private const val SUGGESTION_BAR_HEIGHT = 44f
    }
    
    init {
        setupPaints()
        setupDimensions()
        applyTheme()
    }
    
    private fun setupPaints() {
        keyPaint.style = Paint.Style.FILL
        keyTextPaint.textAlign = Paint.Align.CENTER
        keyHintPaint.textAlign = Paint.Align.CENTER
        suggestionPaint.textAlign = Paint.Align.CENTER
        suggestionBgPaint.style = Paint.Style.FILL
        
        val textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 22f, resources.displayMetrics
        )
        keyTextPaint.textSize = textSize
        keyTextPaint.isFakeBoldText = true
        
        val hintTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics
        )
        keyHintPaint.textSize = hintTextSize
        
        val suggestionTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics
        )
        suggestionPaint.textSize = suggestionTextSize
    }
    
    private fun setupDimensions() {
        val displayMetrics = resources.displayMetrics
        val screenWidth = displayMetrics.widthPixels.toFloat()
        
        // Base key width (standard key is 1 unit wide)
        keyWidth = (screenWidth - (horizontalPadding * 2)) / 10.5f
        keyHeight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 52f, displayMetrics
        )
        
        keySpacing = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 4f, displayMetrics
        )
        
        rowSpacing = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 6f, displayMetrics
        )
    }
    
    private fun applyTheme() {
        val isDark = when (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) {
            android.content.res.Configuration.UI_MODE_NIGHT_YES -> true
            else -> false
        }
        
        if (isDark) {
            keyboardBgColor = ContextCompat.getColor(context, R.color.keyboard_bg_dark)
            keyBgColor = ContextCompat.getColor(context, R.color.key_bg_dark)
            keyPressedColor = ContextCompat.getColor(context, R.color.key_pressed_dark)
            keyTextColor = ContextCompat.getColor(context, R.color.key_text_dark)
            keyHintColor = ContextCompat.getColor(context, R.color.key_hint_text_dark)
            specialKeyBgColor = ContextCompat.getColor(context, R.color.key_action_bg)
        } else {
            keyboardBgColor = ContextCompat.getColor(context, R.color.keyboard_bg_light)
            keyBgColor = ContextCompat.getColor(context, R.color.key_bg_light)
            keyPressedColor = ContextCompat.getColor(context, R.color.key_pressed_light)
            keyTextColor = ContextCompat.getColor(context, R.color.key_text_light)
            keyHintColor = ContextCompat.getColor(context, R.color.key_hint_text_light)
            specialKeyBgColor = ContextCompat.getColor(context, R.color.key_action_bg)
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
        currentSuggestions = emptyList()
        selectedSuggestionIndex = -1
        invalidate()
    }
    
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        
        val suggestionsHeight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, SUGGESTION_BAR_HEIGHT, resources.displayMetrics
        )
        
        // 4 rows for standard keyboard
        val totalHeight = (keyHeight * 4) + (rowSpacing * 3) + suggestionsHeight + (horizontalPadding * 2)
        
        setMeasuredDimension(width, totalHeight.toInt())
    }
    
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        // Safety check - ensure keyboard is initialized
        if (!::keyboard.isInitialized || keys.isEmpty()) {
            // Draw a placeholder background
            canvas.drawColor(keyboardBgColor)
            return
        }
        
        // Draw suggestions bar
        drawSuggestionsBar(canvas)
        
        // Draw keys by row
        var currentY = horizontalPadding + TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, SUGGESTION_BAR_HEIGHT, resources.displayMetrics
        ) + rowSpacing
        
        val keysByRow = keys.groupBy { it.row }
        
        for ((rowNum, rowKeys) in keysByRow) {
            drawKeyRow(canvas, rowKeys, currentY)
            currentY += keyHeight + rowSpacing
        }
    }
    
    private fun drawSuggestionsBar(canvas: Canvas) {
        val suggestionsHeight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, SUGGESTION_BAR_HEIGHT, resources.displayMetrics
        )
        
        // Draw background
        suggestionBgPaint.color = keyboardBgColor
        canvas.drawRect(0f, horizontalPadding, width.toFloat(), horizontalPadding + suggestionsHeight, suggestionBgPaint)
        
        if (currentSuggestions.isEmpty()) {
            // Draw placeholder text
            suggestionPaint.color = keyHintColor
            suggestionPaint.textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics
            )
            val textY = horizontalPadding + suggestionsHeight / 2 - (suggestionPaint.descent() + suggestionPaint.ascent()) / 2
            canvas.drawText(context.getString(R.string.key_space), horizontalPadding + 16f, textY, suggestionPaint)
        } else {
            // Draw suggestions
            val suggestionWidth = width.toFloat() / currentSuggestions.size
            
            currentSuggestions.forEachIndexed { index, suggestion ->
                val left = index * suggestionWidth
                val right = (index + 1) * suggestionWidth
                
                // Highlight if selected
                if (index == selectedSuggestionIndex) {
                    suggestionBgPaint.color = keyPressedColor
                    canvas.drawRect(left, horizontalPadding, right, horizontalPadding + suggestionsHeight, suggestionBgPaint)
                }
                
                // Draw suggestion text
                suggestionPaint.color = keyTextColor
                suggestionPaint.textSize = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics
                )
                val textY = horizontalPadding + suggestionsHeight / 2 - (suggestionPaint.descent() + suggestionPaint.ascent()) / 2
                canvas.drawText(suggestion, left + suggestionWidth / 2, textY, suggestionPaint)
            }
        }
    }
    
    private fun drawKeyRow(canvas: Canvas, rowKeys: List<KeyGuardKeyboard.Key>, startY: Float) {
        // Calculate total width of row
        val totalWidth = rowKeys.sumOf { it.width.toDouble() }.toFloat() * keyWidth
        val totalSpacing = (rowKeys.size - 1) * keySpacing
        val startX = (width - totalWidth - totalSpacing) / 2
        
        var currentX = startX
        
        for (key in rowKeys) {
            val keyWidthActual = keyWidth * key.width
            
            // Determine key background color
            val bgColor = when {
                pressedKey == key -> keyPressedColor
                key.isModifier -> specialKeyBgColor
                else -> keyBgColor
            }
            
            // Draw key background
            val rect = RectF(currentX, startY, currentX + keyWidthActual, startY + keyHeight)
            keyPaint.color = bgColor
            canvas.drawRoundRect(rect, 8f, 8f, keyPaint)
            
            // Draw key text
            val textY = startY + keyHeight / 2 - (keyTextPaint.descent() + keyTextPaint.ascent()) / 2
            canvas.drawText(key.label, rect.centerX(), textY, keyTextPaint)
            
            // Draw hint text if present
            if (key.hintLabel.isNotEmpty()) {
                val hintY = startY + keyHeight * 0.8f
                canvas.drawText(key.hintLabel, rect.centerX(), hintY, keyHintPaint)
            }
            
            currentX += keyWidthActual + keySpacing
        }
    }
    
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // Check if touching suggestion
                val suggestionsHeight = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, SUGGESTION_BAR_HEIGHT, resources.displayMetrics
                )
                
                if (y < horizontalPadding + suggestionsHeight && currentSuggestions.isNotEmpty()) {
                    // Handle suggestion tap
                    val suggestionIndex = (x / (width.toFloat() / currentSuggestions.size)).toInt()
                    if (suggestionIndex in currentSuggestions.indices) {
                        handleSuggestionTap(currentSuggestions[suggestionIndex])
                    }
                    return true
                }
                
                // Find pressed key
                pressedKey = findKeyAt(x, y)
                pressedKey?.let {
                    invalidate()
                    
                    // Start key repeat for repeatable keys
                    if (it.isRepeatable) {
                        isRepeating = true
                        handler.postDelayed(keyRepeatRunnable, KEY_REPEAT_START_DELAY)
                    }
                }
                return true
            }
            
            MotionEvent.ACTION_MOVE -> {
                // Could implement swipe gestures here
            }
            
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(keyRepeatRunnable)
                isRepeating = false
                
                pressedKey?.let { key ->
                    handleKeyPress(key)
                }
                pressedKey = null
                invalidate()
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
    
    private fun findKeyAt(x: Float, y: Float): KeyGuardKeyboard.Key? {
        val suggestionsHeight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, SUGGESTION_BAR_HEIGHT, resources.displayMetrics
        )
        
        var currentY = horizontalPadding + suggestionsHeight + rowSpacing
        
        val keysByRow = keys.groupBy { it.row }
        
        for ((_, rowKeys) in keysByRow) {
            if (y >= currentY && y <= currentY + keyHeight) {
                // Calculate row start X
                val totalWidth = rowKeys.sumOf { it.width.toDouble() }.toFloat() * keyWidth
                val totalSpacing = (rowKeys.size - 1) * keySpacing
                val startX = (width - totalWidth - totalSpacing) / 2
                var currentX = startX
                
                for (key in rowKeys) {
                    val keyWidthActual = keyWidth * key.width
                    
                    if (x >= currentX && x <= currentX + keyWidthActual) {
                        return key
                    }
                    
                    currentX += keyWidthActual + keySpacing
                }
            }
            
            currentY += keyHeight + rowSpacing
        }
        
        return null
    }
    
    private fun handleKeyPress(key: KeyGuardKeyboard.Key) {
        val service = context as? KeyGuardInputMethodService ?: return
        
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
