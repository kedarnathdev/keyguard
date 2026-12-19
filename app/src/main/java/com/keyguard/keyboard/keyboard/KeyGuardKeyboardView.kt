package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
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
 * Geometry follows the Gboard reference measured off the two screenshots:
 * a 10-unit grid with a 4.6dp gap and 4.3dp edge padding, a 52dp suggestion
 * and toolbar strip above the keys, a 36dp digit row, 38dp letter rows and a
 * 41dp bottom row, with 7dp / 8dp between them. Row heights shrink together
 * when the input area is shorter, so the rows keep their proportions.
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
 * test, the icon paths are built once, and the system haptic setting is read
 * once instead of once per key.
 */
/**
 * Open so a test can subclass it and watch the order of the haptic and the
 * commit without a device.
 */
open class KeyGuardKeyboardView @JvmOverloads constructor(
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
        val height: Float,
        val keys: List<KeyGuardKeyboard.Key>,
        val startX: Float,
        val widths: FloatArray,
        /** Paint for a text key, null when the key draws an icon instead. */
        val textPaints: Array<Paint?>,
        /** Text baseline for each key, in view coordinates. */
        val baselines: FloatArray,
        /** Icon for a key that draws one, null for text keys. */
        val icons: Array<Bitmap?>
    )

    private lateinit var keyboard: KeyGuardKeyboard
    private var keys: List<KeyGuardKeyboard.Key> = emptyList()
    private var rows: List<RowLayout> = emptyList()
    private var suggestionEngine: SuggestionEngine? = null

    private var keyWidth: Float = 0f
    private var keySpacing: Float = 0f
    private var edgePadding: Float = 0f
    private var stripHeight: Float = 0f
    private var stripCenterY: Float = 0f
    private var bottomPadding: Float = 0f
    private var keyCornerRadius: Float = 0f
    private var pressInset: Float = 0f
    private var iconSize: Float = 0f

    private var rowHeights: FloatArray = FloatArray(0)
    private var rowGaps: FloatArray = FloatArray(0)

    /** Width from the last measure pass; `width` is 0 until the view is laid out. */
    private var contentWidth: Float = 0f

    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop

    private val keyPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letterPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val digitPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specialPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spacePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyHintPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val suggestionBgPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconStrokePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipStrokePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyRect: RectF = RectF()
    private val chipRect: RectF = RectF()

    private var keyboardBgColor: Int = 0
    private var keyBgColor: Int = 0
    private var keyPressedColor: Int = 0
    private var keyTextColor: Int = 0
    private var keyHintColor: Int = 0
    private var specialKeyBgColor: Int = 0
    private var activeKeyBgColor: Int = 0
    private var enterKeyBgColor: Int = 0
    private var enterIconColor: Int = 0
    private var activeKeyTextColor: Int = 0
    private var chipOtpBgColor: Int = 0
    private var chipCopyBgColor: Int = 0
    private var chipLabelColor: Int = 0

    private val presses = LinkedHashMap<Int, Press>()
    private val highlightedCodes = HashSet<Int>(4)
    private var currentSuggestions: List<String> = emptyList()

    /**
     * The one-time code chip, if a code is being offered. It takes the strip
     * ahead of everything else: it is what the person is waiting for.
     */
    private var otpChipCode: String? = null
    private var otpChipSource: String? = null

    /** The most recently copied text, shown once until it is dismissed. */
    private var recentClipChip: String? = null

    var onOtpChipTapped: ((String) -> Unit)? = null
    var onOtpChipDismissed: (() -> Unit)? = null
    var onClipChipTapped: ((String) -> Unit)? = null
    var onClipChipDismissed: (() -> Unit)? = null
    private var selectedSuggestionIndex: Int = -1
    private var pressedToolbarCode: Int = 0

    private var previewEnabled: Boolean = true

    /**
     * The key preview, drawn by this view on its own canvas.
     *
     * It used to be a PopupWindow. Every press either added or moved that
     * window and every release removed it, so a single character cost two
     * window-manager transactions on the same thread that has to deliver the
     * next one, plus a 60 ms enter animation and a 45 ms exit animation on a
     * window of its own. AOSP's keyboard keeps its preview inside the keyboard
     * window for exactly this reason: KeyPreviewChoreographer adds the preview
     * as a child view of a placer view and then only moves it, and showing it
     * is `setVisibility(VISIBLE)`. Drawing it here costs one more draw call in
     * a frame the keyboard is painting anyway.
     */
    private var previewLabel: CharSequence = ""
    private val previewRect: RectF = RectF()
    private val previewFillPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewStrokePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewTextPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var previewSizePx: Float = 0f
    private var previewTextSizePx: Float = 0f
    private var previewCornerRadius: Float = 0f
    private var previewStrokeWidth: Float = 0f
    private var previewGap: Float = 0f

    private val handler = Handler(Looper.getMainLooper())

    /**
     * Icons, rendered once at icon size. Drawing a small bitmap is the cheapest
     * thing a frame can do: no path tessellation, no canvas transform, no paint
     * state per key.
     */
    private val iconBitmaps = HashMap<Int, Bitmap>(8)
    private var enterIconBitmap: Bitmap? = null

    /** False while the field must not offer clipboard history (passwords). */
    private var clipboardEnabled: Boolean = true

    /** Shift with the bar under it, drawn while caps lock is on. */
    private var capsIconBitmap: Bitmap? = null

    /** The same two glyphs drawn in the active-key colour. */
    private var shiftActiveIconBitmap: Bitmap? = null
    private var capsActiveIconBitmap: Bitmap? = null

    /** The colour scheme in force, from settings. */
    private var theme: KeyboardTheme = KeyboardThemes.gboardDark

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)

    /**
     * Re-theme in place when the choice changes in settings, without waiting
     * for the next time the keyboard is created.
     */
    private val themeChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KeyboardThemes.PREF_KEY) {
                applyTheme()
                buildIcons()
                invalidate()
            }
        }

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
        // Reference metrics, in dp, measured from the Gboard screenshot at the
        // same screen size KeyGuard runs at.
        const val STRIP_HEIGHT_DP = 52f

        /** The chip's dismiss box, the same 44dp target the clipboard rows use. */
        const val CHIP_DISMISS_DP = 44f
        const val CHIP_TEXT_DP = 18f
        const val CHIP_LABEL_DP = 11f
        const val CHIP_LABEL_MAX_DP = 72f
        const val NUMBER_ROW_HEIGHT_DP = 36f
        const val LETTER_ROW_HEIGHT_DP = 38f
        const val BOTTOM_ROW_HEIGHT_DP = 41f

        /**
         * Row heights for the number and phone pads. Four rows plus three gaps
         * of [PAD_ROW_GAP_DP] add up to the same body height as the five-row
         * letter layout, so switching to a dialpad does not shrink the keyboard.
         */
        private val PAD_ROW_HEIGHTS_DP = floatArrayOf(50f, 50f, 50f, 51f)
        private const val PAD_ROW_GAP_DP = 7f
        const val NUMBER_ROW_GAP_DP = 7f
        const val ROW_GAP_DP = 8f
        const val BOTTOM_PADDING_DP = 10f
        const val EDGE_PADDING_DP = 4.3f
        const val KEY_GAP_DP = 4.6f
        const val KEY_CORNER_DP = 5f
        const val STRIP_CENTER_DP = 21.5f

        const val LETTER_TEXT_DP = 25f
        const val DIGIT_TEXT_DP = 22f
        const val SPECIAL_TEXT_DP = 16f
        const val SPACE_TEXT_DP = 21f
        const val SUGGESTION_TEXT_DP = 19f
        const val TOOLBAR_ICON_DP = 19f

        /** The preview square, its glyph, and how far above the key it floats. */
        private const val PREVIEW_SIZE_DP = 56f
        private const val PREVIEW_TEXT_SP = 30f
        private const val PREVIEW_CORNER_DP = 8f
        private const val PREVIEW_STROKE_DP = 1.5f
        private const val PREVIEW_GAP_DP = 6f

        private const val KEY_REPEAT_DELAY = 50L
        private const val KEY_REPEAT_START_DELAY = 400L
        private const val HAPTIC_SETTING = "haptic_feedback_enabled"

        /** Row heights from the top row down; a layout shorter than five rows uses the tail. */
        private val ROW_HEIGHTS_DP = floatArrayOf(
            NUMBER_ROW_HEIGHT_DP,
            LETTER_ROW_HEIGHT_DP,
            LETTER_ROW_HEIGHT_DP,
            LETTER_ROW_HEIGHT_DP,
            BOTTOM_ROW_HEIGHT_DP
        )

        /** Gap after each row, top row first. The digit row sits closer to the letters. */
        private val ROW_GAPS_DP = floatArrayOf(
            NUMBER_ROW_GAP_DP,
            ROW_GAP_DP,
            ROW_GAP_DP,
            ROW_GAP_DP
        )

        /**
         * Toolbar actions, left to right, shown in the strip when there are no
         * suggestions. The emoji panel is reached from the emoji key in the
         * bottom row, so the strip carries no emoji button.
         */
        private val TOOLBAR_CODES = intArrayOf(
            KeyGuardKeyboard.KEYCODE_SETTINGS,
            KeyGuardKeyboard.KEYCODE_CLIPBOARD,
            KeyGuardKeyboard.KEYCODE_HIDE
        )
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
        buildIcons()
        previewEnabled = prefs.getBoolean("key_popup", true)
        systemHapticEnabled = readSystemHaptic()
        registerHapticObserver()
        prefs.registerOnSharedPreferenceChangeListener(themeChangeListener)
    }

    private fun dp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics
    )

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics
    )

    private fun setupPaints() {
        keyPaint.style = Paint.Style.FILL
        for (paint in arrayOf(letterPaint, digitPaint, specialPaint, spacePaint)) {
            paint.textAlign = Paint.Align.CENTER
        }
        keyHintPaint.textAlign = Paint.Align.CENTER
        suggestionPaint.textAlign = Paint.Align.CENTER
        suggestionBgPaint.style = Paint.Style.FILL

        letterPaint.textSize = dp(LETTER_TEXT_DP)
        digitPaint.textSize = dp(DIGIT_TEXT_DP)
        specialPaint.textSize = dp(SPECIAL_TEXT_DP)
        spacePaint.textSize = dp(SPACE_TEXT_DP)
        keyHintPaint.textSize = sp(9f)
        suggestionPaint.textSize = dp(SUGGESTION_TEXT_DP)

        iconPaint.style = Paint.Style.FILL
        iconStrokePaint.style = Paint.Style.STROKE
        iconStrokePaint.strokeCap = Paint.Cap.ROUND
        iconStrokePaint.strokeJoin = Paint.Join.ROUND

        previewFillPaint.style = Paint.Style.FILL
        previewStrokePaint.style = Paint.Style.STROKE
        previewTextPaint.textAlign = Paint.Align.CENTER
        previewTextPaint.isFakeBoldText = true
        previewTextPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun setupDimensions() {
        keySpacing = dp(KEY_GAP_DP)
        edgePadding = dp(EDGE_PADDING_DP)
        stripHeight = dp(STRIP_HEIGHT_DP)
        stripCenterY = dp(STRIP_CENTER_DP)
        bottomPadding = dp(BOTTOM_PADDING_DP)
        keyCornerRadius = dp(KEY_CORNER_DP)
        pressInset = dp(1f)
        iconSize = dp(TOOLBAR_ICON_DP)

        previewSizePx = dp(PREVIEW_SIZE_DP)
        previewTextSizePx = sp(PREVIEW_TEXT_SP)
        previewCornerRadius = dp(PREVIEW_CORNER_DP)
        previewStrokeWidth = dp(PREVIEW_STROKE_DP)
        previewGap = dp(PREVIEW_GAP_DP)
    }

    private fun applyTheme() {
        val night = resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        theme = KeyboardThemes.resolve(prefs, night)

        keyboardBgColor = theme.keyboardBackground
        keyBgColor = theme.keyBackground
        keyPressedColor = theme.keyPressed
        keyTextColor = theme.keyText
        keyHintColor = theme.keyHintText
        specialKeyBgColor = theme.actionKeyBackground
        activeKeyBgColor = theme.activeKeyBackground
        enterKeyBgColor = theme.enterBackground
        enterIconColor = theme.enterIcon
        activeKeyTextColor = theme.activeKeyText
        chipOtpBgColor = theme.activeKeyBackground
        chipCopyBgColor = theme.keyBackground
        chipLabelColor = theme.keyHintText

        setBackgroundColor(keyboardBgColor)
        for (paint in arrayOf(letterPaint, digitPaint, specialPaint, spacePaint)) {
            paint.color = keyTextColor
        }
        keyHintPaint.color = keyHintColor
        suggestionPaint.color = keyTextColor
        iconPaint.color = keyTextColor
        iconStrokePaint.color = keyTextColor
        chipStrokePaint.color = keyHintColor
        chipStrokePaint.style = Paint.Style.STROKE
        chipStrokePaint.strokeCap = Paint.Cap.ROUND
    }

    /** The theme currently painted, for tests and for the settings preview. */
    fun getTheme(): KeyboardTheme = theme

    /**
     * Re-read the theme and the icon colours. Called when the keyboard is
     * shown, and by the preference listener, so a theme picked in Settings
     * reaches a keyboard that is already on screen.
     */
    /**
     * Turn the clipboard button off for fields that must not offer history,
     * such as password boxes.
     */
    fun setClipboardEnabled(enabled: Boolean) {
        if (clipboardEnabled == enabled) return
        clipboardEnabled = enabled
        invalidate()
    }

    fun isClipboardEnabled(): Boolean = clipboardEnabled

    fun refreshTheme() {
        applyTheme()
        buildIcons()
        invalidate()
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
        prefs.registerOnSharedPreferenceChangeListener(themeChangeListener)
        applyTheme()
        buildIcons()
    }

    override fun onDetachedFromWindow() {
        clearPreview()
        prefs.unregisterOnSharedPreferenceChangeListener(themeChangeListener)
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

        if (newRowCount != previousRowCount || contentWidth <= 0f || rowHeights.size != newRowCount) {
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

    /** Offer a one-time code in the strip. */
    fun setOtpChip(code: String?, source: String? = null) {
        if (otpChipCode == code && otpChipSource == source) return
        otpChipCode = code
        otpChipSource = source
        invalidate()
    }

    /** Offer the most recently copied text in the strip. */
    fun setRecentClipChip(text: String?) {
        val trimmed = text?.trim()?.takeIf { it.isNotEmpty() }
        if (recentClipChip == trimmed) return
        recentClipChip = trimmed
        invalidate()
    }

    fun getVisibleOtpChip(): String? = otpChipCode

    fun getVisibleClipChip(): String? = recentClipChip

    fun getActivePressCount(): Int = presses.size

    /** True while the pressed key's glyph is drawn above the keys. */
    fun isPreviewShowing(): Boolean = previewLabel.isNotEmpty()

    /** The glyph the preview is drawing, for tests. */
    fun getPreviewLabel(): CharSequence = previewLabel

    /** Where the preview is drawn, for tests and for the screenshot test. */
    fun getPreviewBounds(): RectF = RectF(previewRect)

    /** The fill the preview is painted with, for tests. */
    fun getPreviewBackgroundColor(): Int = theme.popupBackground

    /** Side length of the preview square, in pixels. */
    fun getPreviewSize(): Int = previewSizePx.toInt()

    fun dismissPreview() {
        presses.values.forEach { it.previewShown = false }
        clearPreview()
    }

    /** Forget the preview and repaint, so nothing of it is left on screen. */
    private fun clearPreview() {
        if (previewLabel.isEmpty()) return
        previewLabel = ""
        invalidate()
    }

    /** Height of the suggestion and toolbar strip above the keys. */
    fun getStripHeight(): Float = stripHeight

    /** How many times the key geometry has been rebuilt, for tests. */
    fun getLayoutRebuildCount(): Int = layoutRebuilds

    /** Gap between two keys in a row, in pixels. */
    fun getKeyGap(): Float = keySpacing

    /** One laid-out key and where it sits, for tests and diagnostics. */
    data class KeyBox(
        val code: Int,
        val label: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    /** Every key on screen with its bounds. */
    fun getKeyBoxes(): List<KeyBox> {
        val out = ArrayList<KeyBox>(keys.size)
        for (row in rows) {
            var x = row.startX
            for (index in row.keys.indices) {
                val key = row.keys[index]
                val width = row.widths[index]
                out.add(KeyBox(key.code, key.label, x, row.top, x + width, row.top + row.height))
                x += width + keySpacing
            }
        }
        return out
    }

    /** Top edge of each row in view coordinates, for tests and diagnostics. */
    fun getRowTops(): List<Float> = rows.map { it.top }

    /** Height of each row in view coordinates. */
    fun getRowHeights(): List<Float> = rows.map { it.height }

    /** Number of keys currently drawn, for the frame benchmark. */
    fun getVisibleKeyCount(): Int = rows.sumOf { it.keys.size }

    // ---- Layout ---------------------------------------------------------

    private fun rowCount(): Int =
        if (keys.isEmpty()) 4 else keys.maxOf { it.row } + 1

    /**
     * One unit of key width for this view width.
     *
     * A row of n keys covering u units spans `u * unit + (u - 1) * gap`, so the
     * narrowest row decides the unit: every row then covers exactly the same
     * width, which is what keeps the shift row and the letter rows aligned.
     */
    private fun computeKeyWidth(available: Float): Float {
        if (keys.isEmpty() || available <= 0f) return available / KeyGuardKeyboard.ROW_UNITS
        var widest = Float.MAX_VALUE
        for (row in keys.groupBy { it.row }.values) {
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            if (units <= 0f) continue
            val gaps = keySpacing * (row.size - 1)
            val candidate = (available - gaps) / units
            if (candidate < widest) widest = candidate
        }
        return if (widest == Float.MAX_VALUE || widest <= 0f) {
            available / KeyGuardKeyboard.ROW_UNITS
        } else {
            widest
        }
    }

    /** True for the number and phone pads, which are four rows and fill the height. */
    private fun isPadLayout(): Boolean {
        if (!::keyboard.isInitialized) return false
        val mode = keyboard.getMode()
        return mode == KeyGuardKeyboard.MODE_NUMERIC || mode == KeyGuardKeyboard.MODE_PHONE
    }

    private fun heightDp(row: Int, rows: Int): Float {
        // A four-row pad has one row fewer than the letter layout, so each of
        // its rows is taller: the pad then covers the same height as the
        // keyboard it replaces instead of leaving dead space under it.
        if (isPadLayout() && rows == PAD_ROW_HEIGHTS_DP.size) {
            return PAD_ROW_HEIGHTS_DP[row.coerceIn(0, PAD_ROW_HEIGHTS_DP.size - 1)]
        }
        val offset = ROW_HEIGHTS_DP.size - rows.coerceAtMost(ROW_HEIGHTS_DP.size)
        val index = (offset + row).coerceIn(0, ROW_HEIGHTS_DP.size - 1)
        return ROW_HEIGHTS_DP[index]
    }

    private fun gapDp(row: Int, rows: Int): Float {
        if (isPadLayout() && rows == PAD_ROW_HEIGHTS_DP.size) return PAD_ROW_GAP_DP
        val offset = ROW_GAPS_DP.size - (rows - 1).coerceAtMost(ROW_GAPS_DP.size)
        val index = (offset + row).coerceIn(0, ROW_GAPS_DP.size - 1)
        return ROW_GAPS_DP[index]
    }

    /** Compute row positions and key widths once, so drawing and hit testing just read them. */
    /** How many times the row geometry has been rebuilt, for tests. */
    private var layoutRebuilds: Int = 0

    private fun rebuildLayout() {
        layoutRebuilds++
        if (keys.isEmpty() || keyWidth <= 0f) {
            rows = emptyList()
            return
        }
        val grouped = keys.groupBy { it.row }
        val count = grouped.size
        if (rowHeights.size != count) return


        val out = ArrayList<RowLayout>(count)
        var top = stripHeight
        for ((index, rowKeys) in grouped.values.withIndex()) {
            val height = rowHeights[index]
            // A wide key covers the gaps it spans, so a 1.5-unit key is 1.5
            // units of key plus the half gap it sits over at each side. That is
            // what makes the ten-unit rows, the nine-key letter row and the
            // shift row all come out the same width.
            val widths = FloatArray(rowKeys.size) {
                keyWidth * rowKeys[it].width + (rowKeys[it].width - 1f) * keySpacing
            }
            val totalWidth = widths.sum() + (rowKeys.size - 1) * keySpacing
            val startX = (contentWidth - totalWidth) / 2f

            val textPaints = arrayOfNulls<Paint>(rowKeys.size)
            val baselines = FloatArray(rowKeys.size)
            val icons = arrayOfNulls<Bitmap>(rowKeys.size)
            for (i in rowKeys.indices) {
                val key = rowKeys[i]
                val icon = when {
                    key.code == KeyGuardKeyboard.KEYCODE_ENTER -> enterIconBitmap
                    key.code == KeyGuardKeyboard.KEYCODE_SHIFT && key.isCapsLock -> capsIconBitmap
                    else -> iconBitmaps[key.code]
                }
                if (icon != null) {
                    icons[i] = icon
                    continue
                }
                val paint = textPaintFor(key)
                textPaints[i] = paint
                baselines[i] = top + height / 2f - (paint.descent() + paint.ascent()) / 2f
            }

            out.add(RowLayout(top, height, rowKeys, startX, widths, textPaints, baselines, icons))
            if (index < rowGaps.size) top += height + rowGaps[index]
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
        val count = rowCount().coerceAtLeast(1)

        val heights = FloatArray(count) { dp(heightDp(it, count)) }
        // One gap between each pair of rows; the space under the last row is
        // the bottom padding, not another gap.
        val gaps = FloatArray((count - 1).coerceAtLeast(0)) { dp(gapDp(it, count)) }

        var body = heights.sum() + gaps.sum()
        val chrome = stripHeight + bottomPadding
        if (availableHeight > 0 && chrome + body > availableHeight) {
            // Shrink every row and gap by the same factor so the layout keeps
            // the reference proportions instead of flattening one row.
            val scale = ((availableHeight - chrome) / body).coerceIn(0.5f, 1f)
            for (i in heights.indices) heights[i] *= scale
            for (i in gaps.indices) gaps[i] *= scale
            body = heights.sum() + gaps.sum()
        }

        rowHeights = heights
        rowGaps = gaps

        setMeasuredDimension(width, (chrome + body).toInt())
        rebuildLayout()
    }

    // ---- Drawing --------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (rows.isEmpty()) {
            canvas.drawColor(keyboardBgColor)
            return
        }

        drawStrip(canvas)

        // One pass to collect what is pressed; drawing then does a set lookup
        // per key instead of scanning every pointer.
        highlightedCodes.clear()
        for (press in presses.values) {
            press.highlight?.let { highlightedCodes.add(it.code) }
        }

        for (row in rows) {
            drawKeyRow(canvas, row)
        }

        drawKeyPreview(canvas)
    }

    /**
     * The pressed key's glyph, lifted above the key.
     *
     * Drawn last, so it sits over the strip and the keys, and clamped to the
     * view so a preview for the top row is never clipped away.
     */
    private fun drawKeyPreview(canvas: Canvas) {
        if (previewLabel.isEmpty() || previewSizePx <= 0f) return

        if (previewRect.isEmpty) return

        previewFillPaint.color = theme.popupBackground
        canvas.drawRoundRect(previewRect, previewCornerRadius, previewCornerRadius, previewFillPaint)

        if (previewStrokeWidth > 0f) {
            previewStrokePaint.strokeWidth = previewStrokeWidth
            previewStrokePaint.color = theme.popupBorder
            val inset = previewStrokeWidth / 2f
            previewRect.inset(inset, inset)
            canvas.drawRoundRect(previewRect, previewCornerRadius, previewCornerRadius, previewStrokePaint)
            previewRect.inset(-inset, -inset)
        }

        previewTextPaint.color = theme.popupText
        previewTextPaint.textSize = previewTextSizePx
        val baseline = previewRect.centerY() -
            (previewTextPaint.descent() + previewTextPaint.ascent()) / 2f
        canvas.drawText(
            previewLabel, 0, previewLabel.length,
            previewRect.centerX(), baseline, previewTextPaint
        )
    }

    /** The strip above the keys: suggestions while typing, otherwise the toolbar. */
    private fun drawStrip(canvas: Canvas) {
        suggestionBgPaint.color = keyboardBgColor
        canvas.drawRect(0f, 0f, contentWidth, stripHeight, suggestionBgPaint)

        // Strip priority, highest first: a one-time code, then the text just
        // copied, then word predictions, and the toolbar icons only when there
        // is nothing to offer.
        val otp = otpChipCode
        if (otp != null) {
            drawChipStrip(canvas, otp, otpChipSource ?: "one-time code", isOtp = true)
            return
        }
        val clip = recentClipChip
        if (clip != null) {
            drawChipStrip(canvas, clip, "copied", isOtp = false)
            return
        }
        if (currentSuggestions.isNotEmpty()) {
            drawSuggestions(canvas)
            return
        }

        val slot = contentWidth / TOOLBAR_CODES.size
        for (index in TOOLBAR_CODES.indices) {
            val code = TOOLBAR_CODES[index]
            if (code == KeyGuardKeyboard.KEYCODE_CLIPBOARD && !clipboardEnabled) continue
            val path = iconBitmaps[code] ?: continue
            val centerX = index * slot + slot / 2f
            if (code == pressedToolbarCode) {
                suggestionBgPaint.color = keyPressedColor
                canvas.drawCircle(centerX, stripCenterY, iconSize * 0.85f, suggestionBgPaint)
            }
            drawIcon(canvas, path, centerX, stripCenterY + (if (code == pressedToolbarCode) pressInset else 0f))
        }
    }

    /**
     * The strip with a chip in it: the toolbar icons stay where they are, at
     * the left and right edges, and the chip is sized to what it has to say
     * and centred between them. A short clip gives a short chip; a long one is
     * capped so it can never reach the icons.
     */
    private fun drawChipStrip(canvas: Canvas, text: String, label: String, isOtp: Boolean) {
        drawChipToolbarIcons(canvas)
        drawChip(canvas, text, label, isOtp)
    }

    /** Settings and clipboard on the left, hide on the right, each a 44dp box. */
    private fun drawChipToolbarIcons(canvas: Canvas) {
        val box = dp(CHIP_DISMISS_DP)
        for (code in chipIconCodes()) {
            val path = iconBitmaps[code] ?: continue
            val centerX = chipIconCenterX(code)
            if (code == pressedToolbarCode) {
                suggestionBgPaint.color = keyPressedColor
                canvas.drawCircle(centerX, stripCenterY, iconSize * 0.85f, suggestionBgPaint)
            }
            drawIcon(canvas, path, centerX, stripCenterY + (if (code == pressedToolbarCode) pressInset else 0f))
        }
    }

    private fun chipIconCodes(): List<Int> = buildList {
        add(KeyGuardKeyboard.KEYCODE_SETTINGS)
        if (clipboardEnabled) add(KeyGuardKeyboard.KEYCODE_CLIPBOARD)
        add(KeyGuardKeyboard.KEYCODE_HIDE)
    }

    private fun chipIconCenterX(code: Int): Float {
        val box = dp(CHIP_DISMISS_DP)
        val edge = dp(EDGE_PADDING_DP)
        return when (code) {
            KeyGuardKeyboard.KEYCODE_SETTINGS -> edge + box / 2f
            KeyGuardKeyboard.KEYCODE_CLIPBOARD -> edge + box + box / 2f
            else -> contentWidth - edge - box / 2f
        }
    }

    /** The space the chip may use: between the left icons and the hide chevron. */
    private fun chipRegion(): Pair<Float, Float> {
        val box = dp(CHIP_DISMISS_DP)
        val edge = dp(EDGE_PADDING_DP)
        val left = edge + box * (if (clipboardEnabled) 2 else 1) + dp(6f)
        val right = contentWidth - edge - box - dp(6f)
        return left to right
    }

    /**
     * One chip, sized to its text, centred in the strip between the icons,
     * with a dismiss cross that always has a full 44dp touch target.
     */
    private fun drawChip(canvas: Canvas, text: String, label: String, isOtp: Boolean) {
        val inset = dp(4f)
        val radius = dp(12f)
        val drawnText = layoutChip(text, label, isOtp)
        val dismissWidth = dp(CHIP_DISMISS_DP)

        suggestionBgPaint.color = if (isOtp) chipOtpBgColor else chipCopyBgColor
        canvas.drawRoundRect(chipRect, radius, radius, suggestionBgPaint)

        val chipCenterY = (chipRect.top + chipRect.bottom) / 2f
        val textLeft = chipRect.left + dp(14f)
        val textRight = chipRect.right - dismissWidth

        suggestionPaint.textAlign = Paint.Align.LEFT
        suggestionPaint.textSize = dp(CHIP_TEXT_DP)
        suggestionPaint.color = keyTextColor
        val textOffset = -(suggestionPaint.descent() + suggestionPaint.ascent()) / 2
        canvas.drawText(drawnText, textLeft, chipCenterY + textOffset, suggestionPaint)

        val labelLeft = textLeft + suggestionPaint.measureText(drawnText) + dp(10f)
        if (labelLeft < textRight - dp(24f)) {
            suggestionPaint.textSize = dp(CHIP_LABEL_DP)
            // A translucent copy of the text colour reads on both the code
            // chip's accent fill and the copied-text chip's dark fill.
            suggestionPaint.color = (keyTextColor and 0x00FFFFFF) or (0xC0 shl 24)
            val labelOffset = -(suggestionPaint.descent() + suggestionPaint.ascent()) / 2
            val fitted = ellipsize(label, textRight - labelLeft, suggestionPaint)
            canvas.drawText(fitted, labelLeft, chipCenterY + labelOffset, suggestionPaint)
            suggestionPaint.textSize = dp(CHIP_TEXT_DP)
            suggestionPaint.color = keyTextColor
        }

        // Dismiss: a drawn cross in a fixed box, so it cannot collapse the way
        // the clipboard row's glyphs once did.
        val crossCenterX = chipRect.right - dismissWidth / 2
        val half = dp(6f)
        chipStrokePaint.color = if (isOtp) {
            (keyTextColor and 0x00FFFFFF) or (0xE0 shl 24)
        } else {
            chipLabelColor
        }
        chipStrokePaint.strokeWidth = dp(1.8f)
        canvas.drawLine(
            crossCenterX - half, chipCenterY - half,
            crossCenterX + half, chipCenterY + half, chipStrokePaint
        )
        canvas.drawLine(
            crossCenterX + half, chipCenterY - half,
            crossCenterX - half, chipCenterY + half, chipStrokePaint
        )

        // Suggestions are centred in their slots; put the paint back for them.
        suggestionPaint.textAlign = Paint.Align.CENTER
    }

    /**
     * Work out the chip's box for [text] and [label] and return the text that
     * fits in it. Drawing and hit testing both call this, so the box a tap
     * lands in is exactly the box that was painted.
     */
    private fun layoutChip(text: String, label: String, isOtp: Boolean): String {
        val inset = dp(4f)
        val (regionLeft, regionRight) = chipRegion()
        val regionWidth = (regionRight - regionLeft).coerceAtLeast(dp(80f))

        val dismissWidth = dp(CHIP_DISMISS_DP)
        val horizontalPadding = dp(14f)
        val gap = dp(10f)

        suggestionPaint.textAlign = Paint.Align.LEFT
        suggestionPaint.textSize = dp(CHIP_LABEL_DP)
        val labelWidth = minOf(suggestionPaint.measureText(label), dp(CHIP_LABEL_MAX_DP))
        suggestionPaint.textSize = dp(CHIP_TEXT_DP)

        val shown = if (isOtp) text else text.replace("\n", " ")
        // The label's space is reserved before the text is shortened, so a long
        // clip loses characters of its own text instead of eating "copied".
        val maxTextWidth = (regionWidth - dismissWidth - horizontalPadding * 2 - gap * 2 - labelWidth)
            .coerceAtLeast(dp(20f))

        var drawnText = shown
        var textWidth = suggestionPaint.measureText(shown)
        if (textWidth > maxTextWidth) {
            drawnText = ellipsize(shown, maxTextWidth, suggestionPaint)
            textWidth = suggestionPaint.measureText(drawnText)
        }

        // A short clip gives a short chip: the width comes from the text, the
        // label and the dismiss box, capped at the space between the icons.
        val wanted = horizontalPadding + textWidth + gap + labelWidth + gap + dismissWidth
        val chipWidth = minOf(wanted, regionWidth)
        val chipLeft = regionLeft + (regionWidth - chipWidth) / 2f
        chipRect.set(chipLeft, inset, chipLeft + chipWidth, stripHeight - inset)
        return drawnText
    }

    /** The chip's box after the last layout, for tests and diagnostics. */
    fun getChipBounds(): RectF = RectF(chipRect)

    private fun ellipsize(text: String, maxWidth: Float, paint: Paint): String {
        if (maxWidth <= 0f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "\u2026") > maxWidth) end--
        return text.substring(0, end) + "\u2026"
    }

    private fun drawSuggestions(canvas: Canvas) {
        val slot = contentWidth / currentSuggestions.size
        suggestionPaint.textSize = dp(SUGGESTION_TEXT_DP)
        val textOffset = -(suggestionPaint.descent() + suggestionPaint.ascent()) / 2
        val textY = stripCenterY + textOffset

        currentSuggestions.forEachIndexed { index, suggestion ->
            val left = index * slot
            if (index == selectedSuggestionIndex) {
                suggestionBgPaint.color = keyPressedColor
                canvas.drawRect(left, 0f, left + slot, stripHeight, suggestionBgPaint)
            }
            suggestionPaint.color = keyTextColor
            canvas.drawText(suggestion, left + slot / 2, textY, suggestionPaint)
        }
    }

    private fun drawKeyRow(canvas: Canvas, row: RowLayout) {
        var currentX = row.startX

        for (i in row.keys.indices) {
            val key = row.keys[i]
            val actualWidth = row.widths[i]
            val pressed = key.code in highlightedCodes

            val bgColor = when {
                pressed -> keyPressedColor
                key.code == KeyGuardKeyboard.KEYCODE_ENTER -> enterKeyBgColor
                key.isActive -> activeKeyBgColor
                key.isModifier -> specialKeyBgColor
                else -> keyBgColor
            }

            keyRect.set(currentX, row.top, currentX + actualWidth, row.top + row.height)
            if (pressed) {
                // Key travel: the pressed key sinks by a hair and pulls in from
                // its edges, so a press reads instantly even before the popup
                // has finished appearing.
                keyRect.inset(pressInset, pressInset)
                keyRect.offset(0f, pressInset)
            }

            // The Enter key is a pill, as on the reference keyboard; every
            // other key is the same rounded rectangle.
            val radius = if (key.code == KeyGuardKeyboard.KEYCODE_ENTER) {
                keyRect.height() / 2f
            } else {
                keyCornerRadius
            }
            keyPaint.color = bgColor
            canvas.drawRoundRect(keyRect, radius, radius, keyPaint)

            val icon = row.icons[i]
            if (icon != null) {
                // The pressed key sinks, so its icon goes with it.
                val sink = if (pressed) pressInset else 0f
                if (key.isActive) {
                    // Shift and caps draw on the accent fill, so they need the
                    // theme's glyph colour for that fill, not the key label colour.
                    drawIcon(canvas, activeIcon(icon), keyRect.centerX(), keyRect.centerY() + sink)
                } else {
                    drawIcon(canvas, icon, keyRect.centerX(), keyRect.centerY() + sink)
                }
            } else {
                row.textPaints[i]?.let { paint ->
                    paint.color = keyTextColor
                    canvas.drawText(key.label, keyRect.centerX(), row.baselines[i], paint)
                }
            }

            if (key.hintLabel.isNotEmpty()) {
                canvas.drawText(key.hintLabel, keyRect.centerX(), keyRect.top + row.height * 0.82f, keyHintPaint)
            }

            currentX += actualWidth + keySpacing
        }
    }

    /**
     * The reference keyboard sizes the letter glyphs larger than the small
     * special-key labels, so each size gets its own paint.
     */
    private fun textPaintFor(key: KeyGuardKeyboard.Key): Paint = when {
        key.code == KeyGuardKeyboard.KEYCODE_SPACE -> spacePaint
        key.code == KeyGuardKeyboard.KEYCODE_MODE_CHANGE -> specialPaint
        key.row == 0 && key.code in '0'.code..'9'.code -> digitPaint
        else -> letterPaint
    }

    /**
     * The active-state copy of an icon. Only the shift key is ever active, and
     * the accent fill needs a glyph that contrasts with it.
     */
    private fun activeIcon(icon: Bitmap): Bitmap =
        if (icon === capsIconBitmap) capsActiveIconBitmap ?: icon
        else shiftActiveIconBitmap ?: icon

    private fun drawIcon(canvas: Canvas, icon: Bitmap, centerX: Float, centerY: Float) {
        canvas.drawBitmap(icon, centerX - iconSize / 2f, centerY - iconSize / 2f, null)
    }

    // ---- Icons ----------------------------------------------------------

    /**
     * Build every icon once, in a 24x24 box scaled to the icon size.
     *
     * The reference keyboard draws vector glyphs rather than font characters:
     * a filled arrow for shift, an outlined backspace, a solid return arrow,
     * a smiley for emoji, a cog for settings and a chevron for hide.
     */
    private fun buildIcons() {
        val scale = iconSize / 24f
        val matrix = Matrix().apply { setScale(scale, scale) }
        iconStrokePaint.strokeWidth = 2f * scale

        iconBitmaps[KeyGuardKeyboard.KEYCODE_SHIFT] =
            renderIcon(shiftPath(), matrix, false, keyTextColor)
        iconBitmaps[KeyGuardKeyboard.KEYCODE_DELETE] =
            renderIcon(deletePath(), matrix, true, keyTextColor)
        iconBitmaps[KeyGuardKeyboard.KEYCODE_EMOJI] =
            renderIcon(emojiPath(), matrix, true, keyTextColor)
        iconBitmaps[KeyGuardKeyboard.KEYCODE_SETTINGS] =
            renderIcon(gearPath(), matrix, false, keyTextColor)
        iconBitmaps[KeyGuardKeyboard.KEYCODE_HIDE] =
            renderIcon(hidePath(), matrix, true, keyTextColor)
        iconBitmaps[KeyGuardKeyboard.KEYCODE_CLIPBOARD] =
            renderIcon(clipboardPath(), matrix, true, keyTextColor)
        // The Enter key paints its arrow in the label colour on the accent fill.
        enterIconBitmap = renderIcon(enterPath(), matrix, false, enterIconColor)
        capsIconBitmap = renderIcon(capsPath(), matrix, false, keyTextColor)
        shiftActiveIconBitmap =
            renderIcon(shiftPath(), matrix, false, activeKeyTextColor)
        capsActiveIconBitmap =
            renderIcon(capsPath(), matrix, false, activeKeyTextColor)
    }

    /** Draw one icon into its own small bitmap, at icon size. */
    private fun renderIcon(source: Path, matrix: Matrix, stroke: Boolean, color: Int): Bitmap {
        val size = iconSize.toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val path = scaled(source, matrix)
        if (stroke) {
            iconStrokePaint.color = color
            canvas.drawPath(path, iconStrokePaint)
        } else {
            iconPaint.color = color
            canvas.drawPath(path, iconPaint)
        }
        return bitmap
    }

    private fun scaled(source: Path, matrix: Matrix): Path = Path(source).apply { transform(matrix) }

    private fun shiftPath(): Path = Path().apply {
        moveTo(12f, 3.6f)
        lineTo(21f, 12.6f)
        lineTo(16.4f, 12.6f)
        lineTo(16.4f, 20f)
        lineTo(7.6f, 20f)
        lineTo(7.6f, 12.6f)
        lineTo(3f, 12.6f)
        close()
    }

    /** A clipboard: a body, the clip on top, and two lines of text. */
    private fun clipboardPath(): Path = Path().apply {
        addRoundRect(5.4f, 4.6f, 18.6f, 20.8f, 2.4f, 2.4f, Path.Direction.CW)
        addRect(9.2f, 2.2f, 14.8f, 6.6f, Path.Direction.CW)
        moveTo(9.2f, 11.4f)
        lineTo(14.8f, 11.4f)
        moveTo(9.2f, 15.4f)
        lineTo(14.8f, 15.4f)
    }

    /** The shift arrow with a bar under it: caps lock, not one-shot shift. */
    private fun capsPath(): Path = Path().apply {
        addPath(
            shiftPath().apply {
                transform(Matrix().apply { setScale(0.82f, 0.82f, 12f, 12f) })
            }
        )
        addRect(5.4f, 20.6f, 18.6f, 22.8f, Path.Direction.CW)
    }

    private fun deletePath(): Path = Path().apply {
        moveTo(8.6f, 5f)
        lineTo(19.4f, 5f)
        quadTo(21.2f, 5f, 21.2f, 6.8f)
        lineTo(21.2f, 17.2f)
        quadTo(21.2f, 19f, 19.4f, 19f)
        lineTo(8.6f, 19f)
        lineTo(2.6f, 12f)
        close()
        moveTo(11.2f, 9.4f)
        lineTo(16f, 14.2f)
        moveTo(16f, 9.4f)
        lineTo(11.2f, 14.2f)
    }

    private fun enterPath(): Path = Path().apply {
        // Shaft, then the hook up the right edge, then the arrow head.
        addRect(8.6f, 11.2f, 18.2f, 13.4f, Path.Direction.CW)
        addRect(16f, 4.6f, 18.2f, 13.4f, Path.Direction.CW)
        moveTo(10.4f, 4.6f)
        lineTo(4.2f, 12.3f)
        lineTo(10.4f, 20f)
        close()
    }

    private fun emojiPath(): Path = Path().apply {
        addCircle(12f, 12f, 9f, Path.Direction.CW)
        moveTo(8.6f, 9.6f)
        lineTo(8.8f, 9.6f)
        moveTo(15.2f, 9.6f)
        lineTo(15.4f, 9.6f)
        moveTo(7.8f, 14f)
        quadTo(12f, 17.6f, 16.2f, 14f)
    }

    private fun gearPath(): Path = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        val teeth = 8
        val step = 2.0 * Math.PI / teeth
        // Each tooth is four points: up to the rim, across it, and back down.
        val rim = 11.6f
        val valley = 9.4f
        var first = true
        for (i in 0 until teeth) {
            val angle = i * step
            for ((radius, offset) in listOf(
                valley to -0.30,
                rim to -0.15,
                rim to 0.15,
                valley to 0.30
            )) {
                val point = polar(radius, angle + offset * step)
                if (first) {
                    moveTo(point[0], point[1])
                    first = false
                } else {
                    lineTo(point[0], point[1])
                }
            }
        }
        close()
        addCircle(12f, 12f, 4.2f, Path.Direction.CW)
    }

    private fun polar(radius: Float, angle: Double): FloatArray = floatArrayOf(
        (12f + radius * Math.cos(angle)).toFloat(),
        (12f + radius * Math.sin(angle)).toFloat()
    )

    private fun hidePath(): Path = Path().apply {
        moveTo(5.4f, 9.4f)
        lineTo(12f, 16f)
        lineTo(18.6f, 9.4f)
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
        if (y < stripHeight) {
            val otp = otpChipCode
            val clip = recentClipChip
            if (otp != null || clip != null) {
                // The icons keep their own boxes at the edges while a chip is
                // showing, so they stay tappable; the chip takes the middle.
                val toolbarCode = chipToolbarCodeAt(x)
                if (toolbarCode != 0) {
                    pressedToolbarCode = toolbarCode
                    invalidate()
                    if (shouldVibrate()) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                    handleKeyPress(
                        KeyGuardKeyboard.Key(code = toolbarCode, label = "", isModifier = true)
                    )
                    return
                }

                val isOtp = otp != null
                val text = if (isOtp) otp!! else clip!!
                layoutChip(
                    text,
                    if (isOtp) otpChipSource ?: "one-time code" else "copied",
                    isOtp
                )
                if (chipRect.contains(x, y)) {
                    val onCross = x >= chipRect.right - dp(CHIP_DISMISS_DP)
                    if (isOtp) {
                        if (onCross) onOtpChipDismissed?.invoke() else onOtpChipTapped?.invoke(text)
                    } else {
                        if (onCross) onClipChipDismissed?.invoke() else onClipChipTapped?.invoke(text)
                    }
                }
                return
            }
            if (currentSuggestions.isNotEmpty()) {
                val index = (x / (contentWidth / currentSuggestions.size)).toInt()
                if (index in currentSuggestions.indices) {
                    selectedSuggestionIndex = index
                    invalidate()
                    handleSuggestionTap(currentSuggestions[index])
                    return
                }
                // A tap that misses every suggestion slot used to be swallowed
                // here; fall through so it can still resolve to a key.
            } else {
                val code = toolbarCodeAt(x)
                if (code != 0) {
                    pressedToolbarCode = code
                    invalidate()
                    if (shouldVibrate()) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                    handleKeyPress(
                        KeyGuardKeyboard.Key(code = code, label = "", isModifier = true)
                    )
                    return
                }
            }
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

    /** Toolbar action for a tap at [x] in the strip, or 0 when it misses. */
    /** Which edge icon, if any, a touch in the strip lands on while a chip shows. */
    private fun chipToolbarCodeAt(x: Float): Int {
        val box = dp(CHIP_DISMISS_DP)
        for (code in chipIconCodes()) {
            val center = chipIconCenterX(code)
            if (x >= center - box / 2f && x <= center + box / 2f) return code
        }
        return 0
    }

    private fun toolbarCodeAt(x: Float): Int {
        if (contentWidth <= 0f) return 0
        val slot = contentWidth / TOOLBAR_CODES.size
        val index = (x / slot).toInt().coerceIn(0, TOOLBAR_CODES.size - 1)
        val code = TOOLBAR_CODES[index]
        if (code == KeyGuardKeyboard.KEYCODE_CLIPBOARD && !clipboardEnabled) return 0
        return code
    }

    /**
     * Show the shared preview for this press. Only text keys get one, and only
     * while the finger is still on the key.
     */
    private fun showPreview(press: Press, key: KeyGuardKeyboard.Key) {
        if (!previewEnabled) return
        // Space is the one key that gets no preview.
        if (key.code == KeyGuardKeyboard.KEYCODE_SPACE) return
        if (key.text.isEmpty() && InputPolicies.textToCommit(key.code, false) == null) return
        if (key.label.isEmpty()) return

        val bounds = keyBounds(key) ?: return
        // Set the glyph and where it goes. Nothing is attached, laid out or
        // animated: the next frame of this view paints it, which is the frame
        // the pressed key is already being painted in.
        previewLabel = key.label
        placePreview(bounds.centerX(), bounds.top)
        press.previewShown = true
    }

    /**
     * Work out the preview's box for a key pressed at [centerX], [keyTop].
     *
     * Done once, when the key goes down, so the frame that paints it only has
     * to draw. Clamped to the view: the number row sits at the very top and a
     * preview above it would otherwise be half off-screen.
     */
    private fun placePreview(centerX: Float, keyTop: Float) {
        val size = previewSizePx
        val maxLeft = (width - size).coerceAtLeast(0f)
        val left = (centerX - size / 2f).coerceIn(0f, maxLeft)
        val top = (keyTop - previewGap - size).coerceAtLeast(0f)
        previewRect.set(left, top, left + size, top + size)
    }

    private fun hidePreview(press: Press) {
        if (!press.previewShown) return
        press.previewShown = false
        // Keep the preview up while another finger is still previewing a key.
        if (presses.values.none { it.previewShown }) {
            clearPreview()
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
        pressedToolbarCode = 0
        clearPreview()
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

        // Horizontal gaps inside a row belong to the nearer key. Vertical gaps
        // between rows stay dead: the rows sit closer together than a key is
        // wide, so a radius-based fallback used to resolve a tap between "a"
        // and "s" to "w" on the row above.
        val slack = dp(3f)
        for (row in rows) {
            if (y < row.top - slack || y > row.top + row.height + slack) continue

            var best: KeyGuardKeyboard.Key? = null
            var bestDistance = Float.MAX_VALUE
            var currentX = row.startX
            for (i in row.keys.indices) {
                val width = row.widths[i]
                val centreX = currentX + width / 2f
                if (x >= currentX - keySpacing && x <= currentX + width + keySpacing) {
                    val distance = kotlin.math.abs(x - centreX)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        best = row.keys[i]
                    }
                }
                currentX += width + keySpacing
            }
            return best
        }
        return null
    }

    /** Key under (x, y), reading the precomputed row geometry. */
    fun findKeyAt(x: Float, y: Float): KeyGuardKeyboard.Key? {
        for (row in rows) {
            if (y < row.top || y > row.top + row.height) continue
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
                    return RectF(currentX, row.top, currentX + width, row.top + row.height)
                }
                currentX += width + keySpacing
            }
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
            KeyGuardKeyboard.KEYCODE_EMOJI -> service.onKey(KeyGuardKeyboard.KEYCODE_EMOJI)
            KeyGuardKeyboard.KEYCODE_SETTINGS -> service.onKey(KeyGuardKeyboard.KEYCODE_SETTINGS)
            KeyGuardKeyboard.KEYCODE_CLIPBOARD -> service.onKey(KeyGuardKeyboard.KEYCODE_CLIPBOARD)
            KeyGuardKeyboard.KEYCODE_HIDE -> service.onKey(KeyGuardKeyboard.KEYCODE_HIDE)
            KeyGuardKeyboard.KEYCODE_SPACE -> service.handleSpace()
            else -> if (key.text.isNotEmpty()) service.onText(key.text) else service.onKey(key.code)
        }

        // The buzz is feedback for the finger, not part of getting the
        // character into the editor. performHapticFeedback is a synchronous
        // call into the window manager, so it goes after the commit: the
        // character never waits behind the haptic. AOSP's LatinIME calls it
        // before the key is handled, which is a round trip the character pays
        // for; Gboard's own key effect is the same KEYBOARD_TAP constant, so
        // the effect is not what makes typing feel slow here - the ordering is.
        vibrateKeyPress()
    }

    /** The system's own key-click effect, the one the hardware has preloaded. */
    private fun vibrateKeyPress() {
        if (shouldVibrate()) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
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
