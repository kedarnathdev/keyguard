package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import com.keyguard.keyboard.R

/**
 * The key preview that pops up above a key while it is pressed.
 *
 * One window for the whole keyboard, not one per key: a single PopupWindow and
 * a single content view are created once and then re-texted and moved for each
 * press. That is how AOSP LatinIME does it (LatinKeyboardBaseView keeps one
 * `mPreviewPopup` and one `mPreviewText` for the whole keyboard) and how FUTO's
 * fork pools and reuses its preview views.
 *
 * It never takes focus or touch, and the keyboard shows it only after the
 * character has already been committed, so it can never sit between a key press
 * and the text reaching the editor.
 *
 * The content view draws itself rather than being a TextView: a TextView wraps
 * and lays its text out against whatever width the window happens to have, and
 * that is what made the preview change shape. This draws a fixed square with a
 * centred glyph, always.
 */
class KeyPreviewPopup(private val context: Context) {

    /** Fixed-size square that draws one glyph, centred. */
    private class PreviewView(context: Context) : View(context) {

        var label: CharSequence = ""
            set(value) {
                field = value
                invalidate()
            }

        var squareSize: Int = 0
        var fillColor: Int = Color.WHITE
        var strokeColor: Int = Color.GRAY
        var textColor: Int = Color.BLACK
        var cornerRadius: Float = 0f
        var strokeWidth: Float = 0f
        var textSizePx: Float = 0f

        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val rect = RectF()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(squareSize, squareSize)
        }

        override fun onDraw(canvas: Canvas) {
            if (squareSize <= 0) return

            rect.set(0f, 0f, squareSize.toFloat(), squareSize.toFloat())

            backgroundPaint.style = Paint.Style.FILL
            backgroundPaint.color = fillColor
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, backgroundPaint)

            if (strokeWidth > 0f) {
                backgroundPaint.style = Paint.Style.STROKE
                backgroundPaint.strokeWidth = strokeWidth
                backgroundPaint.color = strokeColor
                val inset = strokeWidth / 2f
                rect.inset(inset, inset)
                canvas.drawRoundRect(rect, cornerRadius, cornerRadius, backgroundPaint)
                rect.inset(-inset, -inset)
            }

            if (label.isNotEmpty()) {
                textPaint.color = textColor
                textPaint.textSize = textSizePx
                val baseline = squareSize / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(label, 0, label.length, squareSize / 2f, baseline, textPaint)
            }
        }
    }

    private val previewSize: Int = dp(PREVIEW_SIZE_DP)

    private val content: PreviewView = PreviewView(context).apply {
        squareSize = previewSize
        cornerRadius = dp(8f).toFloat()
        strokeWidth = dp(1.5f).toFloat()
        textSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, PREVIEW_TEXT_SP, resources.displayMetrics
        )
    }

    val window: PopupWindow = PopupWindow(
        content,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply {
        isFocusable = false
        isTouchable = false
        isOutsideTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        // A soft shadow lifts the preview off the keys behind it.
        elevation = dp(6f).toFloat()
        animationStyle = R.style.KeyPreviewAnimation
        // The content view paints its own rounded background.
        setBackgroundDrawable(null)
    }

    init {
        applyTheme()
    }

    /** Paint the preview in the keyboard's current theme. */
    fun setTheme(theme: KeyboardTheme) {
        content.fillColor = theme.popupBackground
        content.strokeColor = theme.popupBorder
        content.textColor = theme.popupText
        content.invalidate()
    }

    private fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics
    ).toInt()

    private fun applyTheme() {
        val isDark =
            context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        content.fillColor = if (isDark) Color.parseColor("#4A4A4A") else Color.parseColor("#FFFFFF")
        content.strokeColor = if (isDark) Color.parseColor("#7A7A7A") else Color.parseColor("#9E9E9E")
        content.textColor = if (isDark) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
    }

    /** The fixed side length of the preview, in pixels. */
    fun getPreviewSize(): Int = previewSize

    /** The fill colour currently painted, for tests. */
    fun getBackgroundColor(): Int = content.fillColor

    /** True while the preview is on screen. */
    fun isShowing(): Boolean = window.isShowing

    /** The text currently drawn in the preview. */
    fun getPreviewText(): CharSequence = content.label

    /**
     * Show (or move) the preview for a key.
     *
     * @param anchor the keyboard view the preview belongs to
     * @param label the key's label at the moment it was pressed
     * @param centerX the horizontal centre of the key, in anchor coordinates
     * @param keyTop the top edge of the key, in anchor coordinates
     */
    fun show(anchor: View, label: CharSequence, centerX: Float, keyTop: Float) {
        if (label.isEmpty()) return

        content.label = label

        // Always the same square. The window used to take its size from
        // whichever key last updated it: PopupWindow keeps the width and height
        // it was last given, showAsDropDown reuses them, and the content view
        // was never laid out at the new size, so a wide label in a narrow window
        // wrapped into a tall rectangle and a short label in a wide window came
        // out squat.
        val size = previewSize
        content.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        )
        content.layout(0, 0, size, size)

        val anchorHeight = if (anchor.height > 0) anchor.height else anchor.measuredHeight
        val xOffset = (centerX - size / 2f).toInt()
        // showAsDropDown anchors to the view's bottom edge, so shift up until
        // the preview sits just above the key.
        val yOffset = (keyTop - dp(GAP_DP) - size - anchorHeight).toInt()

        if (window.isShowing) {
            window.update(anchor, xOffset, yOffset, size, size)
        } else {
            // Pin the window size before showing so it never inherits the
            // dimensions of the previous press.
            window.width = size
            window.height = size
            window.showAsDropDown(anchor, xOffset, yOffset)
        }
    }

    fun dismiss() {
        if (window.isShowing) {
            window.dismiss()
        }
    }

    companion object {
        private const val PREVIEW_TEXT_SP = 30f
        private const val PREVIEW_SIZE_DP = 56f
        private const val GAP_DP = 6f
    }
}
