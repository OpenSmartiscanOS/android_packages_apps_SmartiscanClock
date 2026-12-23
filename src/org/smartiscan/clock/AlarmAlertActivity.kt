/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import org.smartiscan.clock.alarm.AlarmScheduler
import org.smartiscan.clock.data.Alarm
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.data.WeatherReader
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.ClockFonts
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.WindowBlur
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen alarm alert over lockscreen / apps (ClockSmartisan-04).
 *
 * Uses unified [WindowBlur] for frosted-glass background, A11 floating alarm card with shaking
 * bell-ear dial, optional WeatherContract weather badge, red Snooze button, and swipe-up dismiss.
 */
class AlarmAlertActivity : Activity(), SensorEventListener {
    private var alarmId: Long = -1L
    private var alarm: Alarm? = null
    private var blurHandle: WindowBlur.Handle? = null
    private lateinit var cardView: RelativeLayout
    private lateinit var ringingDial: RingingClockView
    private var sensorManager: SensorManager? = null
    private var sawFaceUp = false
    private var downY = 0f
    private var dragging = false
    private val main = Handler(Looper.getMainLooper())

    private val dismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!isFinishing) finish()
        }
    }

    private val shakeTick = object : Runnable {
        override fun run() {
            ringingDial.stepShake()
            main.postDelayed(this, 60L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        blurHandle = WindowBlur.attach(
            window,
            120f,
            0x66000000,
            0xCC161618.toInt(),
            true,
        )

        alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
        alarm = if (alarmId > 0L) ClockStore.get(this).getAlarm(alarmId) else null

        val root = FrameLayout(this)
        val cardW = Design.px(this, 977f)
        val cardH = Design.px(this, 1527f)

        cardView = RelativeLayout(this).apply {
            val bg = ClockArt.drawable(this@AlarmAlertActivity, "app.clock.alert.card_bg")
            background = bg ?: GradientDrawable().apply {
                setColor(0xFFFAFAFA.toInt())
                cornerRadius = Design.pxF(this@AlarmAlertActivity, 32f)
            }
            layoutParams = FrameLayout.LayoutParams(cardW, cardH, Gravity.CENTER)
        }

        // Top row: alarm label + optional weather icon & temperature (WeatherContract)
        val topRow = LinearLayout(this).apply {
            id = View.generateViewId()
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_TOP)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(this@AlarmAlertActivity, 150f)
            }
        }
        val labelTv = TextView(this).apply {
            typeface = Fonts.typeface(this@AlarmAlertActivity, Fonts.WEIGHT_REGULAR)
            text = alarm?.displayLabel(this@AlarmAlertActivity) ?: getString(R.string.alarm_default_label)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AlarmAlertActivity, 44f))
            setTextColor(0x66000000)
            isSingleLine = true
            maxWidth = Design.px(this@AlarmAlertActivity, 440f)
        }
        topRow.addView(labelTv)

        val weather = WeatherReader.queryCurrent(this)
        if (weather != null) {
            val isNight = Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it < 6 || it >= 18 }
            topRow.addView(
                View(this).apply {
                    setBackgroundColor(0x26000000)
                    layoutParams = LinearLayout.LayoutParams(
                        Design.px(this@AlarmAlertActivity, 2f),
                        Design.px(this@AlarmAlertActivity, 34f),
                    ).apply {
                        marginStart = Design.px(this@AlarmAlertActivity, 28f)
                        marginEnd = Design.px(this@AlarmAlertActivity, 20f)
                    }
                },
            )
            ClockArt.drawable(this, weather.themeIconKey(isNight))?.let { wd ->
                topRow.addView(
                    ImageView(this).apply {
                        setImageDrawable(wd)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        layoutParams = LinearLayout.LayoutParams(
                            Design.px(this@AlarmAlertActivity, 52f),
                            Design.px(this@AlarmAlertActivity, 52f),
                        )
                    },
                )
            }
            topRow.addView(
                TextView(this).apply {
                    typeface = Fonts.typeface(this@AlarmAlertActivity, Fonts.WEIGHT_REGULAR)
                    text = "${weather.tempC}°"
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AlarmAlertActivity, 44f))
                    setTextColor(0x66000000)
                    setPadding(Design.px(this@AlarmAlertActivity, 12f), 0, 0, 0)
                },
            )
        }
        cardView.addView(topRow)

        // Center 74-scale shaking alarm dial
        ringingDial = RingingClockView(this).apply {
            layoutParams = RelativeLayout.LayoutParams(
                Design.px(this@AlarmAlertActivity, 565f),
                Design.px(this@AlarmAlertActivity, 590f),
            ).apply {
                addRule(RelativeLayout.BELOW, topRow.id)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(this@AlarmAlertActivity, 50f)
            }
        }
        cardView.addView(ringingDial)

        // Bottom: slide-up hint
        val slideHint = TextView(this).apply {
            typeface = Fonts.typeface(this@AlarmAlertActivity, Fonts.WEIGHT_REGULAR)
            id = View.generateViewId()
            setText(R.string.alarm_alert_slide_dismiss)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AlarmAlertActivity, 30f))
            setTextColor(0x66000000)
            gravity = Gravity.CENTER
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT,
                Design.px(this@AlarmAlertActivity, 106f),
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
            }
        }
        cardView.addView(slideHint)

        // Red Snooze button above slide-up hint
        val snoozeBtn = TextView(this).apply {
            id = View.generateViewId()
            setText(R.string.alarm_alert_snooze)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AlarmAlertActivity, 36f))
            setTextColor(Color.WHITE)
            typeface = Fonts.typeface(this@AlarmAlertActivity, Fonts.WEIGHT_BOLD)
            gravity = Gravity.CENTER
            val bg = ClockArt.drawable(this@AlarmAlertActivity, "app.clock.alert.snooze_btn")
            background = bg ?: GradientDrawable().apply {
                setColor(0xFFD5544B.toInt())
                cornerRadius = Design.pxF(this@AlarmAlertActivity, 18f)
            }
            layoutParams = RelativeLayout.LayoutParams(
                Design.px(this@AlarmAlertActivity, 630f),
                Design.px(this@AlarmAlertActivity, 240f),
            ).apply {
                addRule(RelativeLayout.ABOVE, slideHint.id)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                bottomMargin = Design.px(this@AlarmAlertActivity, 5f)
            }
            setOnClickListener { doSnooze() }
        }
        cardView.addView(snoozeBtn)

        // Red time readout above Snooze button
        val cal = Calendar.getInstance()
        val displayAlarm = alarm ?: Alarm(hour = cal.get(Calendar.HOUR_OF_DAY), minutes = cal.get(Calendar.MINUTE))
        val (timeStr, amPm) = displayAlarm.formatTimeParts(this)
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(RelativeLayout.ABOVE, snoozeBtn.id)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                bottomMargin = 0
            }
        }
        timeRow.addView(
            TextView(this).apply {
                text = timeStr
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AlarmAlertActivity, 75f))
                setTextColor(0xFFD44D44.toInt())
                typeface = ClockFonts.number(this@AlarmAlertActivity)
            },
        )
        if (amPm.isNotEmpty()) {
            timeRow.addView(
                TextView(this).apply {
                    text = amPm
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AlarmAlertActivity, 34f))
                    setTextColor(0xFFD44D44.toInt())
                    setPadding(Design.px(this@AlarmAlertActivity, 8f), 0, 0, Design.px(this@AlarmAlertActivity, 8f))
                },
            )
        }
        cardView.addView(timeRow)

        // Slide-up-to-dismiss touch listener on the card
        val dismissThreshold = Design.pxF(this, 260f)
        cardView.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    dragging = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    val dy = (ev.rawY - downY).coerceAtMost(0f)
                    v.translationY = dy
                    v.alpha = (1f + dy / (v.height.coerceAtLeast(1) * 0.9f)).coerceIn(0.25f, 1f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    if (-v.translationY >= dismissThreshold) {
                        v.animate()
                            .translationY(-v.height.toFloat())
                            .alpha(0f)
                            .setDuration(220L)
                            .setInterpolator(DecelerateInterpolator())
                            .withEndAction { doDismiss() }
                            .start()
                    } else {
                        v.animate().translationY(0f).alpha(1f).setDuration(220L).start()
                    }
                    true
                }
                else -> false
            }
        }

        root.addView(cardView)
        setContentView(root)

        // A11 AlarmAlert.onBackPressed: back on the firing alarm dismisses it (stops the
        // klaxon) instead of leaving sound playing without UI.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            doDismiss()
        }

        registerReceiver(
            dismissReceiver,
            IntentFilter(AlarmScheduler.ACTION_ALARM_DISMISS),
            Context.RECEIVER_NOT_EXPORTED,
        )

        sensorManager = getSystemService(SensorManager::class.java)
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { accel ->
            sensorManager?.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onResume() {
        super.onResume()
        main.removeCallbacks(shakeTick)
        main.post(shakeTick)
    }

    override fun onPause() {
        main.removeCallbacks(shakeTick)
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        sensorManager?.unregisterListener(this)
        try {
            unregisterReceiver(dismissReceiver)
        } catch (_: Exception) {
        }
        blurHandle?.detach()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            doSnooze()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val z = event.values[2]
        if (z > 7.5f) {
            sawFaceUp = true
        } else if (sawFaceUp && z < -7.5f && abs(event.values[0]) < 4f && abs(event.values[1]) < 4f) {
            sawFaceUp = false
            doSnooze()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun doSnooze() {
        if (alarmId > 0L) AlarmScheduler.snoozeAlarm(this, alarmId)
        else AlarmScheduler.stopAlarmKlaxon(this)
        finish()
    }

    private fun doDismiss() {
        if (alarmId > 0L) AlarmScheduler.dismissAlarm(this, alarmId)
        else AlarmScheduler.stopAlarmKlaxon(this)
        finish()
    }

    /** 74-scale ringing alarm dial with subtle oscillating ear vibration. */
    private class RingingClockView(context: Context) : View(context) {
        private var phase = 0
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val fallback = Paint(Paint.ANTI_ALIAS_FLAG)

        fun stepShake() {
            phase = (phase + 1) % 8
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val cal = Calendar.getInstance()
            val h24 = cal.get(Calendar.HOUR_OF_DAY)
            val m = cal.get(Calendar.MINUTE)
            val s = cal.get(Calendar.SECOND)
            val isNight = h24 < 6 || h24 >= 18
            val shakeDeg = when (phase) {
                0, 4 -> 0f
                1, 5 -> -4f
                2, 6 -> 4f
                else -> -2f
            }

            val frame = ClockArt.bitmap(context, "app.clock.alert.dial_frame")
            if (frame != null) {
                ClockArt.bitmap(context, "app.clock.alert.ear_ring")?.let { ear ->
                    canvas.save()
                    canvas.rotate(shakeDeg, cx, cy)
                    canvas.drawBitmap(ear, cx - ear.width * 0.5f, 0f, paint)
                    canvas.restore()
                }
                canvas.drawBitmap(frame, cx - frame.width * 0.5f, cy - frame.height * 0.5f, paint)
                if (isNight) {
                    ClockArt.bitmap(context, "app.clock.alert.dial_black")?.let {
                        canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, paint)
                    }
                }
                val d12 = ClockArt.bitmap(context, if (isNight) "app.clock.alert.digit_12_night" else "app.clock.alert.digit_12")
                val d3 = ClockArt.bitmap(context, if (isNight) "app.clock.alert.digit_3_night" else "app.clock.alert.digit_3")
                d12?.let { canvas.drawBitmap(it, cx - it.width * 0.5f, Design.pxF(context, 75f), paint) }
                d3?.let { canvas.drawBitmap(it, width - Design.pxF(context, 62.5f) - it.width, cy - it.height * 0.5f, paint) }

                val hDeg = ((h24 % 12) + m / 60f) * 30f
                val mDeg = (m + s / 60f) * 6f
                val sDeg = s * 6f
                drawBmpHand(canvas, cx, cy, hDeg, ClockArt.bitmap(context, if (isNight) "app.clock.alert.hour_night" else "app.clock.alert.hour"), 6.9f / 8f)
                drawBmpHand(canvas, cx, cy, mDeg, ClockArt.bitmap(context, if (isNight) "app.clock.alert.minute_night" else "app.clock.alert.minute"), 6.9f / 8f)
                drawBmpHand(canvas, cx, cy, sDeg, ClockArt.bitmap(context, "app.clock.alert.second"), 6.5f / 8f)
                ClockArt.bitmap(context, if (isNight) "app.clock.alert.center_night" else "app.clock.alert.center")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, paint)
                }
                ClockArt.bitmap(context, "app.clock.alert.center_red")?.let {
                    canvas.drawBitmap(it, cx - it.width * 0.5f, cy - it.height * 0.5f, paint)
                }
            } else {
                val r = width * 0.38f
                canvas.save()
                canvas.rotate(shakeDeg, cx, cy)
                fallback.style = Paint.Style.FILL
                fallback.color = 0xFFE6E6E6.toInt()
                canvas.drawCircle(cx - r * 0.72f, cy - r * 0.72f, r * 0.28f, fallback)
                canvas.drawCircle(cx + r * 0.72f, cy - r * 0.72f, r * 0.28f, fallback)
                canvas.restore()
                fallback.color = Color.WHITE
                canvas.drawCircle(cx, cy, r * 1.06f, fallback)
                fallback.color = if (isNight) 0xFF424345.toInt() else 0xFFFAFAFA.toInt()
                canvas.drawCircle(cx, cy, r * 0.94f, fallback)
                fallback.style = Paint.Style.STROKE
                fallback.strokeCap = Paint.Cap.ROUND
                val hc = if (isNight) Color.WHITE else 0xFF333333.toInt()
                drawVecHand(canvas, cx, cy, ((h24 % 12) + m / 60f) * 30f, r * 0.48f, Design.pxF(context, 16f), hc)
                drawVecHand(canvas, cx, cy, (m + s / 60f) * 6f, r * 0.68f, Design.pxF(context, 11f), hc)
                drawVecHand(canvas, cx, cy, s * 6f, r * 0.78f, Design.pxF(context, 4f), 0xFFD5544B.toInt())
            }
        }

        private fun drawBmpHand(canvas: Canvas, cx: Float, cy: Float, deg: Float, bmp: android.graphics.Bitmap?, pivot: Float) {
            if (bmp == null) return
            canvas.save()
            canvas.rotate(deg, cx, cy)
            canvas.drawBitmap(bmp, cx - bmp.width * 0.5f, cy - bmp.height * pivot, paint)
            canvas.restore()
        }

        private fun drawVecHand(canvas: Canvas, cx: Float, cy: Float, deg: Float, len: Float, w: Float, color: Int) {
            val rad = Math.toRadians(deg.toDouble() - 90.0)
            fallback.color = color
            fallback.strokeWidth = w
            canvas.drawLine(cx, cy, cx + (cos(rad) * len).toFloat(), cy + (sin(rad) * len).toFloat(), fallback)
        }
    }
}
