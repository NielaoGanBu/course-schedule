package top.nyqking.kb

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import kotlin.math.roundToInt

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.shape(fill: Int, radius: Int = 14, outline: Int? = null) = GradientDrawable().apply {
    setColor(getColor(fill))
    cornerRadius = dp(radius).toFloat()
    outline?.let { setStroke(dp(1), getColor(it)) }
}

internal fun Context.ripple(fill: Int = android.R.color.transparent, radius: Int = 14, outline: Int? = null) =
    RippleDrawable(
        ColorStateList.valueOf(ColorUtils.setAlphaComponent(getColor(R.color.app_accent), 36)),
        shape(fill, radius, outline),
        GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(radius).toFloat() },
    )

internal fun Context.label(value: CharSequence, size: Int, color: Int = R.color.app_text, medium: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(getColor(color))
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(dp(2).toFloat(), 1f)
    }

internal enum class ButtonTone { FILLED, OUTLINE, TONAL, TEXT }

internal fun Context.action(value: String, tone: ButtonTone = ButtonTone.TEXT, onClick: () -> Unit) = Button(this).apply {
    val fill = when (tone) {
        ButtonTone.FILLED -> R.color.app_primary
        ButtonTone.OUTLINE -> R.color.app_surface
        ButtonTone.TONAL -> R.color.app_primary_container
        ButtonTone.TEXT -> android.R.color.transparent
    }
    text = value
    textSize = 14f
    isAllCaps = false
    minHeight = dp(48)
    minimumHeight = dp(48)
    minWidth = dp(48)
    minimumWidth = dp(48)
    stateListAnimator = null
    backgroundTintList = null
    background = ripple(fill, radius = 12, outline = R.color.app_outline.takeIf { tone == ButtonTone.OUTLINE })
    setTextColor(getColor(if (tone == ButtonTone.FILLED) R.color.app_on_primary else R.color.app_accent))
    setPadding(dp(12), dp(8), dp(12), dp(8))
    setOnClickListener { onClick() }
}

internal fun Context.iconButton(icon: Int, description: String, onClick: () -> Unit) = ImageButton(this).apply {
    setImageResource(icon)
    contentDescription = description
    background = ripple(radius = 24)
    minimumHeight = dp(48)
    minimumWidth = dp(48)
    setOnClickListener { onClick() }
}

internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

internal fun LinearLayout.append(child: View, space: Int = 0, width: Int = MATCH_PARENT) {
    addView(child, LinearLayout.LayoutParams(width, WRAP_CONTENT).apply { topMargin = context.dp(space) })
}

internal fun LinearLayout.section(title: String, space: Int, size: Int = 18) {
    append(context.label(title, size, medium = true).apply { ViewCompat.setAccessibilityHeading(this, true) }, space)
}

internal fun LinearLayout.divider(space: Int = 0) {
    val line = View(context).apply {
        setBackgroundColor(context.getColor(R.color.app_divider))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    addView(line, LinearLayout.LayoutParams(MATCH_PARENT, context.dp(1)).apply { topMargin = context.dp(space) })
}

internal fun Context.pageColumn(maxWidth: Int = 820) = column().apply {
    val gutter = ((resources.configuration.screenWidthDp - maxWidth) / 2).coerceAtLeast(18)
    setPadding(dp(gutter), dp(16), dp(gutter), dp(32))
}

internal fun Context.scroller(content: View) = ScrollView(this).apply {
    isFillViewport = true
    clipToPadding = false
    addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
}
