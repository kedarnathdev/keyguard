package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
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
 */
class KeyPreviewPopup(private val context: Context) {

    private val content: TextView = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        includeFontPadding = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, PREVIEW_TEXT_SP)
        minWidth = dp(MIN_WIDTH_DP)
        minHeight = dp(MIN_HEIGHT_DP)
        setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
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

    private fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics
    ).toInt()

    private fun applyTheme() {
        val isDark =
            context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        val fill = if (isDark) Color.parseColor("#4A4A4A") else Color.parseColor("#FFFFFF")
        val stroke = if (isDark) Color.parseColor("#7A7A7A") else Color.parseColor("#9E9E9E")
        val text = if (isDark) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")

        content.setTextColor(text)
        content.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8f).toFloat()
            setColor(fill)
            setStroke(dp(1.5f), stroke)
        }
    }

    /** True while the preview is on screen. */
    fun isShowing(): Boolean = window.isShowing

    /** The text currently drawn in the preview. */
    fun getPreviewText(): CharSequence = content.text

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

        content.text = label
        content.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val width = content.measuredWidth
        val height = content.measuredHeight

        val anchorHeight = if (anchor.height > 0) anchor.height else anchor.measuredHeight
        val xOffset = (centerX - width / 2f).toInt()
        // showAsDropDown anchors to the view's bottom edge, so shift up until
        // the preview sits just above the key.
        val yOffset = (keyTop - dp(GAP_DP) - height - anchorHeight).toInt()

        if (window.isShowing) {
            window.update(anchor, xOffset, yOffset, width, height)
        } else {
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
        private const val MIN_WIDTH_DP = 46f
        private const val MIN_HEIGHT_DP = 54f
        private const val GAP_DP = 6f
    }
}
