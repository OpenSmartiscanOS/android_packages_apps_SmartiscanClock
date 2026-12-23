/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Helper to fetch and cache theme bitmaps for analog clock drawing without per-frame allocation.
 */
object ClockArt {
    private var cachedGen = -1L
    private var cachedScale = -1
    private val bitmapCache = HashMap<String, Bitmap?>()

    fun bitmap(context: Context, key: String): Bitmap? {
        val tm = ThemeManager.from(context)
        val gen = tm.current?.generation ?: 0L
        val scale = Design.shortSide(context)
        if (gen != cachedGen || scale != cachedScale) {
            bitmapCache.clear()
            cachedGen = gen
            cachedScale = scale
        }
        if (bitmapCache.containsKey(key)) return bitmapCache[key]
        val d = tm.getDrawable(key)
        val bmp = drawableToBitmap(d)
        bitmapCache[key] = bmp
        return bmp
    }

    fun drawable(context: Context, key: String): Drawable? = ThemeManager.from(context).getDrawable(key)

    fun tiled(context: Context, key: String): Drawable? {
        val bmp = bitmap(context, key) ?: return null
        return BitmapDrawable(context.resources, bmp).apply {
            setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    fun color(context: Context, key: String, fallback: Int): Int =
        ThemeManager.from(context).getColor(key, fallback)

    private fun drawableToBitmap(d: Drawable?): Bitmap? {
        if (d == null) return null
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return bmp
    }
}


object ClockFonts {
    private var cachedGen = -1L
    private var cached: Typeface? = null

    fun number(context: Context): Typeface {
        val tm = ThemeManager.from(context)
        val gen = tm.current?.generation ?: 0L
        if (cached != null && cachedGen == gen) return cached!!
        val font = tm.getFont("app.clock.font.number", 0)
        val typeface = if (font == null) {
            Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
        } else {
            val family = FontFamily.Builder(font).build()
            Typeface.CustomFallbackBuilder(family)
                .setSystemFallback("sans-serif")
                .setStyle(FontStyle(300, FontStyle.FONT_SLANT_UPRIGHT))
                .build()
        }
        cached = typeface
        cachedGen = gen
        return typeface
    }
}

class TightCenteredTextView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val textBounds = android.graphics.Rect()
    private var desiredHeight = Design.px(context, 67f)

    var text: String = ""
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    fun configure(textSizePx: Float, color: Int, typeface: Typeface?, heightPx: Int) {
        paint.textSize = textSizePx
        paint.color = color
        paint.typeface = typeface
        desiredHeight = heightPx
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wantW = (paint.measureText(text) + 0.5f).toInt().coerceAtLeast(1)
        setMeasuredDimension(
            resolveSize(wantW, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (text.isEmpty()) return
        paint.getTextBounds(text, 0, text.length, textBounds)
        val baseline = height * 0.5f - (textBounds.top + textBounds.bottom) * 0.5f
        canvas.drawText(text, width * 0.5f, baseline, paint)
    }
}

/**
 * Big analog clock face supporting Alarm, World Clock, Stopwatch, and Timer modes,
 * matching A11 ClockSmartisan's 1080-px geometry and hand rotation/shadow formulas.
 */
class AnalogClockView(context: Context) : View(context) {

    enum class Mode { WORLD_CLOCK, ALARM, STOPWATCH, TIMER }

    var mode: Mode = Mode.ALARM
        set(value) {
            field = value
            invalidate()
        }

    var isNight: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var hour: Float = 10f
    var minute: Float = 10f
    var second: Float = 0f

    /** For Alarm mode: next enabled alarm hour+min/60f, or -1f when no active alarm. */
    var alarmHourValue: Float = -1f

    /** For Stopwatch mode: seconds [0, 60) with fractional precision. */
    var stopwatchSeconds: Float = 0f

    /** For Timer mode: remaining minutes [0, 60] with fractional precision. */
    var timerMinutes: Float = 0f

    /** Optional scale factor for compact edit/list mode (1.0 normal, ~0.62 compact). */
    var dialScale: Float = 1f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** For Stopwatch top mechanical buttons press feedback (0=none, 1=left, 2=mid, 3=right). */
    var pressedButton: Int = 0
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun setFromCalendar(cal: Calendar, smoothSecond: Boolean = false) {
        val h24 = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        val s = cal.get(Calendar.SECOND)
        val ms = cal.get(Calendar.MILLISECOND)
        hour = (h24 % 12) + m / 60f
        minute = m + s / 60f
        second = if (smoothSecond) s + ms / 1000f else s.toFloat()
        isNight = h24 < 6 || h24 >= 18
        invalidate()
    }

    fun setFromTimeZone(tz: TimeZone, smoothSecond: Boolean = false) {
        setFromCalendar(Calendar.getInstance(tz), smoothSecond)
    }

    private fun px(v: Float): Float = Design.pxF(context, v)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        canvas.save()
        if (dialScale != 1f) {
            canvas.scale(dialScale, dialScale, cx, cy)
        }
        val frame = ClockArt.bitmap(context, "app.clock.dial.frame")
        if (frame != null) {
            drawThemed(canvas, cx, cy, frame)
        } else {
            drawFallback(canvas, cx, cy)
        }
        canvas.restore()
    }

    private fun drawThemed(canvas: Canvas, cx: Float, cy: Float, frame: Bitmap) {
        val fw = frame.width.toFloat()
        val fh = frame.height.toFloat()
        // Layout clock box in A11 is 1000x1090 around center
        val boxLeft = cx - px(500f)
        val boxTop = cy - px(545f)

        // 1. Decor behind bezel: alarm ears or stopwatch mechanical pushers
        if (mode == Mode.ALARM) {
            ClockArt.bitmap(context, "app.clock.dial.ear_left")?.let {
                canvas.drawBitmap(it, boxLeft + px(142.5f), boxTop + px(197.5f), bmpPaint)
            }
            ClockArt.bitmap(context, "app.clock.dial.ear_right")?.let {
                canvas.drawBitmap(it, boxLeft + px(1000f - 142.5f) - it.width, boxTop + px(197.5f), bmpPaint)
            }
        } else if (mode == Mode.STOPWATCH) {
            ClockArt.bitmap(context, "app.clock.stopwatch.btn_top_mid")?.let {
                val dy = if (pressedButton == 2) px(10f) else 0f
                canvas.drawBitmap(it, cx - it.width * 0.5f, boxTop + px(35f) + dy, bmpPaint)
            }
            ClockArt.bitmap(context, "app.clock.stopwatch.btn_top_left")?.let {
                val d = if (pressedButton == 1) px(8f) else 0f
                canvas.drawBitmap(it, boxLeft + px(120f) + d, boxTop + px(190f) + d, bmpPaint)
            }
            ClockArt.bitmap(context, "app.clock.stopwatch.btn_top_right")?.let {
                val d = if (pressedButton == 3) px(8f) else 0f
                canvas.drawBitmap(it, boxLeft + px(1000f - 120f) - it.width - d, boxTop + px(190f) + d, bmpPaint)
            }
        }

        // 2. White outer frame + optional night dark face
        canvas.drawBitmap(frame, cx - fw * 0.5f, cy - fh * 0.5f, bmpPaint)
        val nightFace = (mode == Mode.ALARM || mode == Mode.WORLD_CLOCK) && isNight
        if (nightFace) {
            ClockArt.bitmap(context, "app.clock.dial.black")?.let {
                canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
            }
        }

        // 3. Degree ring & digits
        if (mode == Mode.STOPWATCH || mode == Mode.TIMER) {
            ClockArt.bitmap(context, "app.clock.dial.degree")?.let {
                canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
            }
            ClockArt.bitmap(context, "app.clock.dial.digit_60")?.let {
                canvas.drawBitmap(it, cx - it.width * 0.5f, boxTop + px(275f), bmpPaint)
            }
            ClockArt.bitmap(context, "app.clock.dial.digit_15")?.let {
                canvas.drawBitmap(it, boxLeft + px(1000f - 232.5f) - it.width, cy - it.height * 0.5f, bmpPaint)
            }
        } else {
            val d12 = ClockArt.bitmap(context, if (nightFace) "app.clock.dial.digit_12_night" else "app.clock.dial.digit_12")
            val d3 = ClockArt.bitmap(context, if (nightFace) "app.clock.dial.digit_3_night" else "app.clock.dial.digit_3")
            d12?.let { canvas.drawBitmap(it, cx - it.width * 0.5f, boxTop + px(262.5f), bmpPaint) }
            d3?.let { canvas.drawBitmap(it, boxLeft + px(1000f - 211.5f) - it.width, cy - it.height * 0.5f, bmpPaint) }
        }

        // 4. Hands (A11 exact pivot ratios and shadow offsets)
        val shadowH = px(12f)
        val shadowM = px(16f)
        val shadowS = px(20f)
        when (mode) {
            Mode.ALARM, Mode.WORLD_CLOCK -> {
                if (mode == Mode.ALARM && alarmHourValue >= 0f) {
                    drawHand(
                        canvas, cx, cy,
                        alarmHourValue * 30f,
                        ClockArt.bitmap(context, "app.clock.hand.alarm"),
                        ClockArt.bitmap(context, "app.clock.hand.alarm_shadow"),
                        152f / 184f, px(10f),
                    )
                }
                val hKey = if (nightFace) "app.clock.hand.hour_night" else "app.clock.hand.hour"
                val mKey = if (nightFace) "app.clock.hand.minute_night" else "app.clock.hand.minute"
                drawHand(
                    canvas, cx, cy,
                    hour * 30f,
                    ClockArt.bitmap(context, hKey),
                    ClockArt.bitmap(context, "app.clock.hand.hour_shadow"),
                    6.9f / 8.0f, shadowH,
                )
                drawHand(
                    canvas, cx, cy,
                    minute * 6f,
                    ClockArt.bitmap(context, mKey),
                    ClockArt.bitmap(context, "app.clock.hand.minute_shadow"),
                    6.9f / 8.0f, shadowM,
                )
                drawHand(
                    canvas, cx, cy,
                    second * 6f,
                    ClockArt.bitmap(context, "app.clock.hand.second"),
                    ClockArt.bitmap(context, "app.clock.hand.second_shadow"),
                    6.5f / 8.0f, shadowS,
                )
                val centerKey = if (nightFace) "app.clock.hand.center_night" else "app.clock.hand.center"
                ClockArt.bitmap(context, centerKey)?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
                }
                ClockArt.bitmap(context, "app.clock.hand.center_red")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
                }
            }
            Mode.STOPWATCH -> {
                ClockArt.bitmap(context, "app.clock.hand.center")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
                }
                drawHand(
                    canvas, cx, cy,
                    stopwatchSeconds * 6f,
                    ClockArt.bitmap(context, "app.clock.hand.second"),
                    ClockArt.bitmap(context, "app.clock.hand.second_shadow"),
                    6.5f / 8.0f, shadowS,
                )
                ClockArt.bitmap(context, "app.clock.hand.center_red")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
                }
            }
            Mode.TIMER -> {
                drawHand(
                    canvas, cx, cy,
                    timerMinutes * 6f,
                    ClockArt.bitmap(context, "app.clock.hand.minute"),
                    ClockArt.bitmap(context, "app.clock.hand.minute_shadow"),
                    6.9f / 8.0f, shadowM,
                )
                ClockArt.bitmap(context, "app.clock.hand.center")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
                }
                ClockArt.bitmap(context, "app.clock.hand.center_red")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, bmpPaint)
                }
            }
        }
    }

    private fun drawHand(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        deg: Float,
        hand: Bitmap?,
        shadow: Bitmap?,
        pivotRatio: Float,
        shadowDelta: Float,
    ) {
        if (hand == null) return
        canvas.save()
        canvas.rotate(deg, cx, cy)
        val x = cx - hand.width * 0.5f
        val y = cy - hand.height * pivotRatio
        if (shadow != null) {
            val rad = Math.toRadians(deg.toDouble())
            val sx = x + (sin(rad) * shadowDelta).toFloat()
            val sy = y + (cos(rad) * shadowDelta).toFloat()
            canvas.drawBitmap(shadow, sx, sy, bmpPaint)
        }
        canvas.drawBitmap(hand, x, y, bmpPaint)
        canvas.restore()
    }

    /** Clean vector fallback when running on the default theme without A11 bitmaps. */
    private fun drawFallback(canvas: Canvas, cx: Float, cy: Float) {
        val radius = min(width, height) * 0.34f
        val nightFace = (mode == Mode.ALARM || mode == Mode.WORLD_CLOCK) && isNight

        if (mode == Mode.ALARM) {
            fallbackPaint.style = Paint.Style.FILL
            fallbackPaint.color = 0xFFEBEBEB.toInt()
            canvas.drawCircle(cx - radius * 0.72f, cy - radius * 0.72f, radius * 0.28f, fallbackPaint)
            canvas.drawCircle(cx + radius * 0.72f, cy - radius * 0.72f, radius * 0.28f, fallbackPaint)
        } else if (mode == Mode.STOPWATCH) {
            fallbackPaint.style = Paint.Style.STROKE
            fallbackPaint.strokeWidth = px(14f)
            fallbackPaint.color = 0xFFDADADA.toInt()
            canvas.drawCircle(cx, cy - radius * 1.18f, radius * 0.2f, fallbackPaint)
        }

        // Outer bezel
        fallbackPaint.style = Paint.Style.FILL
        fallbackPaint.color = 0xFFECECEC.toInt()
        canvas.drawCircle(cx, cy + px(6f), radius * 1.09f, fallbackPaint)
        fallbackPaint.color = Color.WHITE
        canvas.drawCircle(cx, cy, radius * 1.07f, fallbackPaint)

        // Face
        fallbackPaint.color = if (nightFace) 0xFF424345.toInt() else 0xFFFAFAFA.toInt()
        canvas.drawCircle(cx, cy, radius * 0.94f, fallbackPaint)

        // Ticks for Stopwatch/Timer
        if (mode == Mode.STOPWATCH || mode == Mode.TIMER) {
            fallbackPaint.style = Paint.Style.STROKE
            for (i in 0 until 60) {
                val ang = Math.toRadians(i * 6.0 - 90.0)
                val major = i % 5 == 0
                val r1 = radius * 0.90f
                val r2 = radius * if (major) 0.79f else 0.85f
                fallbackPaint.strokeWidth = px(if (major) 3.5f else 1.8f)
                fallbackPaint.color = if (major) 0xFF666666.toInt() else 0xFFAAAAAA.toInt()
                canvas.drawLine(
                    cx + (cos(ang) * r1).toFloat(),
                    cy + (sin(ang) * r1).toFloat(),
                    cx + (cos(ang) * r2).toFloat(),
                    cy + (sin(ang) * r2).toFloat(),
                    fallbackPaint,
                )
            }
        }

        // Digits 12/3 or 60/15
        fallbackText.textSize = px(44f)
        fallbackText.color = if (nightFace) 0xFFE6E6E6.toInt() else 0xFF4A4A4A.toInt()
        val topLabel = if (mode == Mode.STOPWATCH || mode == Mode.TIMER) "60" else "12"
        val rightLabel = if (mode == Mode.STOPWATCH || mode == Mode.TIMER) "15" else "3"
        canvas.drawText(topLabel, cx, cy - radius * 0.62f, fallbackText)
        canvas.drawText(rightLabel, cx + radius * 0.72f, cy + px(15f), fallbackText)

        // Hands
        fallbackPaint.style = Paint.Style.STROKE
        fallbackPaint.strokeCap = Paint.Cap.ROUND
        when (mode) {
            Mode.ALARM, Mode.WORLD_CLOCK -> {
                val mainColor = if (nightFace) Color.WHITE else 0xFF3A3A3A.toInt()
                if (mode == Mode.ALARM && alarmHourValue >= 0f) {
                    drawFallbackHand(canvas, cx, cy, alarmHourValue * 30f, radius * 0.70f, px(5f), 0xFF4CAF50.toInt())
                }
                drawFallbackHand(canvas, cx, cy, hour * 30f, radius * 0.48f, px(22f), mainColor)
                drawFallbackHand(canvas, cx, cy, minute * 6f, radius * 0.68f, px(15f), mainColor)
                drawFallbackHand(canvas, cx, cy, second * 6f, radius * 0.78f, px(4f), 0xFFD5544B.toInt(), tail = radius * 0.16f)
            }
            Mode.STOPWATCH -> {
                drawFallbackHand(canvas, cx, cy, stopwatchSeconds * 6f, radius * 0.80f, px(5f), 0xFFD44D44.toInt(), tail = radius * 0.16f)
            }
            Mode.TIMER -> {
                drawFallbackHand(canvas, cx, cy, timerMinutes * 6f, radius * 0.68f, px(20f), 0xFF4A4A4A.toInt())
            }
        }
        fallbackPaint.style = Paint.Style.FILL
        fallbackPaint.color = 0xFFD5544B.toInt()
        canvas.drawCircle(cx, cy, px(14f), fallbackPaint)
    }

    private fun drawFallbackHand(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        deg: Float,
        length: Float,
        strokeWidth: Float,
        color: Int,
        tail: Float = 0f,
    ) {
        canvas.save()
        canvas.rotate(deg, cx, cy)
        fallbackPaint.color = color
        fallbackPaint.strokeWidth = strokeWidth
        canvas.drawLine(cx, cy + tail, cx, cy - length, fallbackPaint)
        canvas.restore()
    }
}

/**
 * Small analog world clock dial (150x150 design px) shown in the center of each World Clock row.
 */
class SmallWorldClockView(context: Context) : View(context) {
    private var hour = 10f
    private var minute = 10f
    private var second = 0f
    private var isNight = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fallback = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setFromTimeZone(tz: TimeZone) {
        val cal = Calendar.getInstance(tz)
        val h24 = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        val s = cal.get(Calendar.SECOND)
        hour = (h24 % 12) + m / 60f
        minute = m + s / 60f
        second = s.toFloat()
        isNight = h24 < 6 || h24 >= 18
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val face = ClockArt.bitmap(context, if (isNight) "app.clock.small.dial_night" else "app.clock.small.dial_day")
        if (face != null) {
            canvas.drawBitmap(face, cx - face.width * 0.5f, cy - face.height * 0.5f, paint)
            drawSmallHand(canvas, cx, cy, hour * 30f, ClockArt.bitmap(context, if (isNight) "app.clock.small.hour_night" else "app.clock.small.hour_day"), 6.9f / 8.0f)
            drawSmallHand(canvas, cx, cy, minute * 6f, ClockArt.bitmap(context, if (isNight) "app.clock.small.minute_night" else "app.clock.small.minute_day"), 6.9f / 8.0f)
            drawSmallHand(canvas, cx, cy, second * 6f, ClockArt.bitmap(context, "app.clock.small.second"), 6.5f / 8.0f)
            ClockArt.bitmap(context, if (isNight) "app.clock.small.center_night" else "app.clock.small.center_day")?.let {
                canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, paint)
            }
            ClockArt.bitmap(context, "app.clock.small.center_red")?.let {
                canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, paint)
            }
        } else {
            val r = min(width, height) * 0.42f
            fallback.style = Paint.Style.FILL
            fallback.color = 0xFFE4E4E4.toInt()
            canvas.drawCircle(cx, cy, r * 1.08f, fallback)
            fallback.color = if (isNight) 0xFF424345.toInt() else Color.WHITE
            canvas.drawCircle(cx, cy, r * 0.94f, fallback)
            fallback.style = Paint.Style.STROKE
            fallback.strokeCap = Paint.Cap.ROUND
            fallback.color = if (isNight) Color.WHITE else 0xFF333333.toInt()
            fallback.strokeWidth = Design.pxF(context, 6f)
            drawLine(canvas, cx, cy, hour * 30f, r * 0.48f)
            fallback.strokeWidth = Design.pxF(context, 4f)
            drawLine(canvas, cx, cy, minute * 6f, r * 0.68f)
            fallback.color = 0xFFD5544B.toInt()
            fallback.strokeWidth = Design.pxF(context, 2f)
            drawLine(canvas, cx, cy, second * 6f, r * 0.74f)
        }
    }

    private fun drawSmallHand(canvas: Canvas, cx: Float, cy: Float, deg: Float, bmp: Bitmap?, pivotRatio: Float) {
        if (bmp == null) return
        canvas.save()
        canvas.rotate(deg, cx, cy)
        canvas.drawBitmap(bmp, cx - bmp.width * 0.5f, cy - bmp.height * pivotRatio, paint)
        canvas.restore()
    }

    private fun drawLine(canvas: Canvas, cx: Float, cy: Float, deg: Float, len: Float) {
        canvas.save()
        canvas.rotate(deg, cx, cy)
        canvas.drawLine(cx, cy, cx, cy - len, fallback)
        canvas.restore()
    }
}

/**
 * Horizontal caliper ruler for setting the countdown timer (0..60 minutes),
 * matching A11 HorizontalRulerView's appearance, tactile drag, and tick sound.
 */
class HorizontalRulerView(context: Context) : View(context) {
    interface Listener {
        fun onMinutesChanged(minutes: Float, fromUser: Boolean)
        fun onDragReleased(minutes: Float)
    }

    var listener: Listener? = null

    /** Current timer value in minutes [0f, 60f]. */
    var minutes: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, MAX_MINUTES)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var interactive: Boolean = true

    private var lastTouchX = 0f
    private var dragging = false
    private var lastSoundStep = 0

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val sightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD44D44.toInt()
    }
    private val clipRect = RectF()
    private val drawRect = Rect()

    private fun px(v: Float): Float = Design.pxF(context, v)
    private fun pxPerMinute(): Float =
        ClockArt.bitmap(context, "app.clock.timer.scale_normal")?.width?.toFloat() ?: px(64f)

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (!interactive) return false
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                lastTouchX = event.x
                lastSoundStep = (minutes * 5f).toInt()
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val dx = event.x - lastTouchX
                lastTouchX = event.x
                // Dragging left increases minutes (ruler moves left under fixed center red sight)
                val deltaMin = -dx / pxPerMinute()
                val next = (minutes + deltaMin).coerceIn(0f, MAX_MINUTES)
                if (next != minutes) {
                    minutes = next
                    val step = (next * 5f).toInt()
                    if (step != lastSoundStep) {
                        lastSoundStep = step
                        org.smartiscan.clock.data.ClockSounds.play(context, "app.clock.sound.ruler_ring", 0.35f)
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                    listener?.onMinutesChanged(minutes, true)
                }
                return true
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    // A11 rounds the released position to the nearest whole minute.
                    val snapped = kotlin.math.round(minutes).coerceIn(0f, MAX_MINUTES)
                    minutes = snapped
                    listener?.onMinutesChanged(snapped, true)
                    listener?.onDragReleased(snapped)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (drawThemedRuler(canvas)) return

        val corner = px(12f)
        val outerBg = ClockArt.drawable(context, "app.clock.timer.caliper_bg")
        if (outerBg != null) {
            outerBg.setBounds(0, 0, width, height)
            outerBg.draw(canvas)
        } else {
            bgPaint.style = Paint.Style.FILL
            bgPaint.color = 0xFFF3F4F1.toInt()
            clipRect.set(0f, 0f, w, h)
            canvas.drawRoundRect(clipRect, corner, corner, bgPaint)
            bgPaint.style = Paint.Style.STROKE
            bgPaint.strokeWidth = px(2f)
            bgPaint.color = 0xFFD5D7D2.toInt()
            canvas.drawRoundRect(clipRect, corner, corner, bgPaint)
        }

        // Clip inner track
        val pad = px(4f)
        clipRect.set(pad, pad, w - pad, h - pad)
        val save = canvas.save()
        canvas.clipRect(clipRect)

        val cx = w * 0.5f
        val ppm = pxPerMinute()
        val zeroX = cx - minutes * ppm

        // Light greenish-gray shading on the >=0 side (matches A11 caliper look)
        bgPaint.style = Paint.Style.FILL
        bgPaint.color = if (interactive) 0xFFE9EDE6.toInt() else 0xFFEFEFEF.toInt()
        if (zeroX < w) {
            canvas.drawRect(zeroX.coerceAtLeast(pad), pad, w - pad, h - pad, bgPaint)
        }

        // Left drag hint arrows on the <0 side
        if (zeroX > pad + px(24f)) {
            tickPaint.color = 0xFF4D885C.toInt()
            tickPaint.style = Paint.Style.FILL
            val midY = h * 0.58f
            val arrowEnd = (zeroX - px(36f)).coerceAtMost(cx - px(30f))
            for (i in 0 until 12) {
                val x = arrowEnd - i * px(12f)
                if (x < pad + px(16f)) break
                val r = if (i % 4 == 3) px(4f) else px(2f)
                canvas.drawCircle(x, midY, r, tickPaint)
            }
        }

        // Draw ticks from 0 to 60 minutes (5 subdivisions per minute)
        val minVisible = ((pad - zeroX) / ppm).toInt().coerceAtLeast(0)
        val maxVisible = ((w - zeroX) / ppm).toInt().coerceAtMost(MAX_MINUTES.toInt())
        numPaint.textSize = px(24f)
        numPaint.color = if (interactive) 0xFF5D7660.toInt() else 0xFFAAAAAA.toInt()
        tickPaint.style = Paint.Style.STROKE
        for (m in minVisible..maxVisible) {
            for (sub in 0 until 5) {
                if (m == MAX_MINUTES.toInt() && sub > 0) break
                val x = zeroX + (m + sub / 5f) * ppm
                if (x < pad || x > w - pad) continue
                val isMajor = sub == 0
                tickPaint.strokeWidth = px(if (isMajor) 2.2f else 1.4f)
                tickPaint.color = if (interactive) {
                    if (isMajor) 0xFF7B957E.toInt() else 0xFFA4B8A6.toInt()
                } else {
                    0xFFBDBDBD.toInt()
                }
                val tickH = px(if (isMajor) 28f else 16f)
                canvas.drawLine(x, pad, x, pad + tickH, tickPaint)
                if (isMajor) {
                    canvas.drawText(m.toString(), x, pad + px(54f), numPaint)
                }
            }
        }

        // Center fixed red hairline sight
        val sight = ClockArt.bitmap(context, "app.clock.timer.red_sight")
        if (sight != null) {
            drawRect.set((cx - px(1.5f)).toInt(), pad.toInt(), (cx + px(1.5f)).toInt(), (h - pad).toInt())
            canvas.drawBitmap(sight, null, drawRect, bgPaint)
        } else {
            sightPaint.strokeWidth = px(2.5f)
            canvas.drawLine(cx, pad, cx, h - pad, sightPaint)
        }

        canvas.restoreToCount(save)

        val overlay = ClockArt.drawable(context, "app.clock.timer.caliper_overlay")
        if (overlay != null) {
            overlay.setBounds(0, 0, width, height)
            overlay.draw(canvas)
        }
    }

    private var composedGen = -1L
    private var composedScale = -1
    private var composedRuler: Bitmap? = null

    private fun stateBitmap(key: String, disabled: Boolean): Bitmap? {
        val d = ClockArt.drawable(context, key) ?: return null
        if (disabled && d is StateListDrawable) {
            d.state = intArrayOf(-android.R.attr.state_enabled)
        }
        val cur = d.current
        if (cur is BitmapDrawable && cur.bitmap != null) return cur.bitmap
        val w = cur.intrinsicWidth
        val h = cur.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        cur.setBounds(0, 0, w, h)
        cur.draw(c)
        return bmp
    }

    /**
     * A11 HorizontalRulerView pre-composes a 140-minute bitmap: 40 minutes of padding,
     * the selectable 0..60 minute range, then 40 more minutes. The viewport is a moving crop.
     */
    private fun composeThemedRuler(): Bitmap? {
        val scaleNormal = ClockArt.bitmap(context, "app.clock.timer.scale_normal") ?: return null
        val scaleDisabled = ClockArt.bitmap(context, "app.clock.timer.scale_disable") ?: return null
        val blank = ClockArt.bitmap(context, "app.clock.timer.blank") ?: return null
        val trackNormal = stateBitmap("app.clock.timer.caliper_track", false) ?: return null
        val trackDisabled = stateBitmap("app.clock.timer.caliper_track", true) ?: return null
        val glass = ClockArt.drawable(context, "app.clock.timer.caliper_overlay") ?: return null

        val stripW = scaleNormal.width
        if (stripW <= 0 || scaleDisabled.width != stripW) return null
        val totalW = stripW * 140
        val h = Design.px(context, 120f) // horizontal_ruler_height: 48dp at 400dpi
        val bmp = Bitmap.createBitmap(totalW, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        glass.setBounds(0, 0, totalW, h)
        glass.draw(c)
        fun stretched(track: Bitmap, left: Int, right: Int) {
            c.drawBitmap(track, null, Rect(left, 0, right, h), null)
        }
        stretched(trackDisabled, 0, stripW * 40)
        stretched(trackNormal, stripW * 40, stripW * 100)
        stretched(trackDisabled, stripW * 100, totalW)

        for (i in 0 until 40) c.drawBitmap(scaleDisabled, (stripW * i).toFloat(), 0f, null)
        c.drawBitmap(blank, (stripW * 37).toFloat(), ((h - blank.height) / 2).toFloat(), null)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF739973.toInt()
            textSize = Design.textPx(context, 20f) // ruler_scale_text_size: 8sp at 400dpi
            typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
        }
        val baseline = Design.pxF(context, 41.25f) // ruler_font_margin_top: 16.5dp at 400dpi
        for (i in 40..100) {
            val minute = i - 40
            val x = stripW * i
            if (minute < 60) c.drawBitmap(scaleNormal, x.toFloat(), 0f, null)
            val label = minute.toString()
            c.drawText(label, x - textPaint.measureText(label) / 2f, baseline, textPaint)
        }
        for (i in 100 until 140) c.drawBitmap(scaleDisabled, (stripW * i).toFloat(), 0f, null)
        return bmp
    }

    private fun themedRuler(): Bitmap? {
        val gen = ThemeManager.from(context).current?.generation ?: 0L
        val scale = Design.shortSide(context)
        if (gen != composedGen || scale != composedScale) {
            composedGen = gen
            composedScale = scale
            composedRuler = composeThemedRuler()
        }
        return composedRuler
    }

    private fun drawThemedRuler(canvas: Canvas): Boolean {
        val ruler = themedRuler() ?: return false
        val stripW = ClockArt.bitmap(context, "app.clock.timer.scale_normal")?.width ?: return false
        val h = height.toFloat()
        val cy = (h - ruler.height) / 2f
        clipRect.set(0f, cy, width.toFloat(), h - cy)
        val radius = px(15f) // ruler_mask_rect_fillet_radius: 6dp at 400dpi

        val centerX = stripW * 40f + minutes * stripW
        val left = Math.round(centerX - width / 2f)
        val src = Rect(left, 0, left + width, ruler.height)
        val dst = RectF(0f, cy, width.toFloat(), h - cy)
        val save = canvas.save()
        canvas.clipRoundRectCompat(clipRect, radius)
        canvas.drawBitmap(ruler, src, dst, null)
        canvas.restoreToCount(save)

        // A11 uses a plain #e63f3c hairline over the composed ruler (0.66dp at 400dpi).
        sightPaint.color = 0xFFE63F3C.toInt()
        sightPaint.strokeWidth = px(1.65f).coerceAtLeast(1f)
        val cx = width / 2f
        canvas.drawLine(cx, 0f, cx, h, sightPaint)

        ClockArt.drawable(context, "app.clock.timer.caliper_bg")?.let { outer ->
            outer.setBounds(0, 0, width, height)
            outer.draw(canvas)
        }
        return true
    }

    private fun Canvas.clipRoundRectCompat(rect: RectF, radius: Float) {
        val path = android.graphics.Path()
        path.addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        clipPath(path)
    }

    companion object {
        const val MAX_MINUTES = 60f
    }
}
