package com.example.emergencysafety

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.DialogInterface.BUTTON_NEGATIVE
import android.content.DialogInterface.BUTTON_NEUTRAL
import android.content.DialogInterface.BUTTON_POSITIVE
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.method.TransformationMethod
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.core.widget.TextViewCompat
import java.util.Locale

internal enum class MenuButtonColor(
    val fill: Int,
    val border: Int,
    val label: Int,
    val activeFill: Int
) {
    RED(0xff5b1720.toInt(), 0xffe7737b.toInt(), 0xffffe7e9.toInt(), 0xff81212d.toInt()),
    YELLOW(0xff302608.toInt(), 0xffe4bb60.toInt(), 0xffffe3a1.toInt(), 0xff594315.toInt()),
    BLUE(0xff182d48.toInt(), 0xff86addb.toInt(), 0xffe2efff.toInt(), 0xff28446a.toInt());

    fun background(context: Context, selected: Boolean = false): RippleDrawable {
        fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()
        val shape = GradientDrawable().apply {
            setColor(if (selected) activeFill else fill)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), border)
        }
        return RippleDrawable(ColorStateList.valueOf(0x33ffffff), shape, null)
    }
}

private fun Context.menuButtonColor(): MenuButtonColor {
    var current = this
    while (current is ContextWrapper && current !is Activity) {
        val parent = current.baseContext
        if (parent === current) break
        current = parent
    }
    return when (current) {
        is VoiceCommandSettingsActivity, is SettingsCategoriesActivity, is SettingsActivity,
        is ContactMessageSettingsActivity, is SafeZonesActivity -> MenuButtonColor.RED
        is YellowSafetyActivity, is MatrixTestActivity, is ShareToEsActivity,
        is EmergencyLocationMapActivity -> MenuButtonColor.YELLOW
        else -> MenuButtonColor.BLUE
    }
}

private object TurkishButtonCaps : TransformationMethod {
    private val locale = Locale("tr", "TR")

    override fun getTransformation(source: CharSequence?, view: View): CharSequence =
        source?.toString()?.uppercase(locale).orEmpty()

    override fun onFocusChanged(
        view: View, sourceText: CharSequence?, focused: Boolean, direction: Int,
        previouslyFocusedRect: Rect?
    ) = Unit
}

class MenuButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.buttonStyle
) : AppCompatButton(context, attrs, defStyleAttr) {
    init {
        applyMenuStyle()
    }
}

internal fun TextView.applyMenuStyle(
    palette: MenuButtonColor = context.menuButtonColor(),
    compact: Boolean = false
) {
    fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    backgroundTintList = null
    background = palette.background(context)
    setTextColor(ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(Color.argb(140, Color.red(palette.label), Color.green(palette.label), Color.blue(palette.label)), palette.label)
    ))
    gravity = Gravity.CENTER
    setTypeface(null, Typeface.BOLD)
    letterSpacing = 0.02f
    minWidth = 0
    minimumWidth = 0
    minHeight = dp(if (compact) 40 else 48)
    minimumHeight = dp(if (compact) 40 else 48)
    setPadding(dp(if (compact) 6 else 12), dp(5), dp(if (compact) 6 else 12), dp(5))
    setSingleLine(false)
    maxLines = 2
    setHorizontallyScrolling(false)
    ellipsize = null
    transformationMethod = TurkishButtonCaps
    TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
        this, 10, if (compact) 13 else 15, 1, TypedValue.COMPLEX_UNIT_SP
    )
}

internal fun android.app.AlertDialog.Builder.showMenuDialog(
    palette: MenuButtonColor = context.menuButtonColor()
): android.app.AlertDialog = show().apply { applyMenuDialogButtons(palette) }

internal fun android.app.AlertDialog.applyMenuDialogButtons(
    palette: MenuButtonColor = context.menuButtonColor()
) {
    listOf(BUTTON_POSITIVE, BUTTON_NEGATIVE, BUTTON_NEUTRAL).forEach { which ->
        getButton(which)?.applyMenuStyle(palette, compact = true)
    }
}

internal fun androidx.appcompat.app.AlertDialog.Builder.showMenuDialog(
    palette: MenuButtonColor = context.menuButtonColor()
): androidx.appcompat.app.AlertDialog = show().apply { applyMenuDialogButtons(palette) }

internal fun androidx.appcompat.app.AlertDialog.applyMenuDialogButtons(
    palette: MenuButtonColor = context.menuButtonColor()
) {
    listOf(BUTTON_POSITIVE, BUTTON_NEGATIVE, BUTTON_NEUTRAL).forEach { which ->
        getButton(which)?.applyMenuStyle(palette, compact = true)
    }
}
