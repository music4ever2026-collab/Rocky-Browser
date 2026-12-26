package de.firetvstick2k2.rockybrowser.tv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

object TvUi {
    val black = Color.rgb(0, 0, 0)
    val navy = Color.rgb(8, 11, 18)
    val panel = Color.rgb(16, 29, 43)
    val blue = Color.rgb(0, 168, 255)
    val soft = Color.rgb(105, 201, 255)
    val muted = Color.rgb(164, 183, 199)
    fun dp(context: Context, n: Int): Int = (n * context.resources.displayMetrics.density + .5f).toInt()
    private fun shape(context: Context, fill: Int, stroke: Int, width: Int = 1) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(context, 8).toFloat(); setStroke(dp(context, width), stroke)
    }
    fun focusBackground(context: Context): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), shape(context, blue, Color.WHITE, 2))
        addState(intArrayOf(android.R.attr.state_focused), shape(context, Color.rgb(0, 89, 143), soft, 3))
        addState(intArrayOf(), shape(context, panel, Color.rgb(26, 55, 75)))
    }
    fun row(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    fun col(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun label(context: Context, value: String, size: Float = 20f, color: Int = Color.WHITE) =
        TextView(context).apply { text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER_VERTICAL }
    fun heading(context: Context, value: String) = label(context, value, 26f, blue).apply { typeface = Typeface.DEFAULT_BOLD }
    fun button(context: Context, value: String, action: () -> Unit) = Button(context).apply {
        text = value; textSize = 18f; setAllCaps(false)
        setTextColor(ColorStateList.valueOf(Color.WHITE)); minHeight = dp(context, 52)
        setPadding(dp(context, 14), dp(context, 6), dp(context, 14), dp(context, 6))
        background = focusBackground(context); isFocusable = true
        setOnClickListener { action() }
    }
    fun addAction(row: LinearLayout, view: View) {
        row.addView(view, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(row.context, 8) })
    }
    fun scrollRow(context: Context, row: LinearLayout) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false; isFillViewport = false
        addView(row, android.widget.FrameLayout.LayoutParams(-2, -2))
    }
}
