/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.clock.R
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts

object ClockBackground {
    /** A11 drawable/fragment_content_background.xml: vertical gradient #ffffff -> #f5f5f5. */
    fun apply(view: View) {
        view.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.WHITE, 0xFFF5F5F5.toInt()),
        )
    }
}

/**
 * Shared 1080-px A11 Clock header bar (120px high, centered bold title, optional left/right icon buttons).
 */
class ClockHeaderBar(context: Context) : FrameLayout(context) {
    val leftBtn: ImageView
    val rightBtn: ImageView
    val titleView: TextView
    private val divider: View

    init {
        setBackgroundColor(Color.WHITE)
        val h = Design.px(context, 120f)
        layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, h)

        val btnSize = Design.px(context, 90f)
        val btnMargin = Design.px(context, 15f)

        leftBtn = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            visibility = View.GONE
            layoutParams = LayoutParams(btnSize, btnSize, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = btnMargin
            }
        }
        addView(leftBtn)

        titleView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 45f))
            setTextColor(0x99000000.toInt())
            typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
            paintFlags = paintFlags or Paint.FAKE_BOLD_TEXT_FLAG
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        addView(titleView)

        rightBtn = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            visibility = View.GONE
            layoutParams = LayoutParams(btnSize, btnSize, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = btnMargin
            }
        }
        addView(rightBtn)

        // A11 BarsHelper places the divider just below the title bar and disables parent clipping.
        clipChildren = false
        divider = View(context).apply {
            setBackgroundColor(0x0F000000)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, 1.675f).coerceAtLeast(1))
        }
        addView(divider)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        divider.translationY = height.toFloat()
        (parent as? android.view.ViewGroup)?.clipChildren = false
    }

    fun setTitle(resId: Int) = titleView.setText(resId)
    fun setTitle(text: CharSequence) { titleView.text = text }

    fun setIconButton(btn: ImageView, themeKey: String?, fallbackGlyph: String, tint: Int? = null, bgColor: Int = Color.TRANSPARENT) {
        btn.visibility = View.VISIBLE
        val d = themeKey?.let { ClockArt.drawable(context, it) }
        if (d != null) {
            btn.setImageDrawable(d)
            btn.clearColorFilter()
        } else {
            btn.setImageDrawable(GlyphDrawable(context, fallbackGlyph, tint ?: 0xFF666666.toInt()))
            btn.clearColorFilter()
        }
        if (bgColor != Color.TRANSPARENT && d == null) {
            btn.background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = Design.pxF(context, 12f)
            }
        } else {
            btn.background = null
        }
    }
}

/** Vertical alpha profile of A11 drawable-xxhdpi/bottom_bar_shadow.png (black, 12x33). */
class BottomBarShadowDrawable : android.graphics.drawable.Drawable() {
    private val alphas = intArrayOf(
        0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        1, 1, 1, 2, 2, 2, 2, 2, 3, 3, 3,
        3, 3, 4, 4, 4, 4, 4, 5, 5, 5, 5,
    )
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val rows = b.height().coerceAtLeast(1)
        for (y in 0 until rows) {
            val src = ((y + 0.5f) * alphas.size / rows).toInt().coerceIn(0, alphas.size - 1)
            val a = alphas[src]
            if (a == 0) continue
            paint.color = Color.argb(a, 0, 0, 0)
            canvas.drawRect(b.left.toFloat(), (b.top + y).toFloat(), b.right.toFloat(), (b.top + y + 1).toFloat(), paint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

/**
 * Shared 1080-px A11 bottom tab bar (135px high, 4 tabs: World Clock, Alarm, Stopwatch, Timer).
 */
class ClockTabBar(context: Context, private val onSelect: (Int) -> Unit) : FrameLayout(context) {
    private val icons = ArrayList<ImageView>(4)
    private val labels = ArrayList<TextView>(4)
    private var selectedIndex = -1

    private val tabKeys = arrayOf(
        "app.clock.tab.worldclock",
        "app.clock.tab.alarm",
        "app.clock.tab.stopwatch",
        "app.clock.tab.timer",
    )
    private val tabTitles = intArrayOf(
        R.string.tab_world_clock,
        R.string.tab_alarm,
        R.string.tab_stopwatch,
        R.string.tab_timer,
    )
    private val fallbackGlyphs = arrayOf("🌐", "⏰", "⏱", "⌛")

    init {
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFFF5F5F5.toInt(), 0xFFFFFFFF.toInt()),
        )
        // A11 BottomBar shadow/divider protrude above the bar; parent clipping is disabled.
        clipChildren = false
        val shadowH = Design.px(context, 27.5f).coerceAtLeast(1)
        val dividerH = Design.px(context, 1.675f).coerceAtLeast(1)
        val shadow = View(context).apply {
            background = BottomBarShadowDrawable()
            translationY = -shadowH.toFloat()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, shadowH)
        }
        addView(shadow)
        val topDivider = View(context).apply {
            setBackgroundColor(0x0F000000)
            translationY = -dividerH.toFloat()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dividerH)
        }
        addView(topDivider)
        val h = Design.px(context, 135f)
        layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, h)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        for (i in 0 until 4) {
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(Design.px(context, 216f), LayoutParams.MATCH_PARENT)
                setOnClickListener { onSelect(i) }
            }
            val iv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(
                    Design.px(context, 75f),
                    Design.px(context, 75f),
                )
            }
            val tv = TextView(context).apply {
                setText(tabTitles[i])
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 22.5f))
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Design.px(context, 7.5f)
                }
            }
            cell.addView(iv)
            cell.addView(tv)
            row.addView(cell)
            icons.add(iv)
            labels.add(tv)
        }
        addView(row)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        (parent as? android.view.ViewGroup)?.clipChildren = false
    }

    fun select(index: Int) {
        selectedIndex = index
        refreshTheme()
    }

    fun refreshTheme() {
        for (i in 0 until 4) {
            val active = i == selectedIndex
            val tint = if (active) 0x99000000.toInt() else 0x33000000
            val scale = if (active) 1.0f else 0.9f
            icons[i].scaleX = scale
            icons[i].scaleY = scale
            labels[i].scaleX = scale
            labels[i].scaleY = scale
            val d = ClockArt.drawable(context, tabKeys[i])
            if (d != null) {
                icons[i].setImageDrawable(d.mutate())
                icons[i].setColorFilter(tint, PorterDuff.Mode.SRC_IN)
            } else {
                icons[i].setImageDrawable(GlyphDrawable(context, fallbackGlyphs[i], tint))
                icons[i].clearColorFilter()
            }
            labels[i].setTextColor(if (active) 0x9A000000.toInt() else 0x66000000)
        }
    }
}

/** Simple crisp vector text/symbol fallback drawable when theme bitmap is absent. */
class GlyphDrawable(
    private val context: Context,
    private val glyph: String,
    private val color: Int,
) : android.graphics.drawable.Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = this@GlyphDrawable.color
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun draw(canvas: android.graphics.Canvas) {
        val b = bounds
        if (b.isEmpty) return
        paint.textSize = (b.height() * 0.58f).coerceAtLeast(Design.pxF(context, 28f))
        val fm = paint.fontMetrics
        val y = b.exactCenterY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(glyph, b.exactCenterX(), y, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
