/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.pages

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.clock.ClockActivity
import org.smartiscan.clock.R
import org.smartiscan.clock.alarm.AlarmScheduler
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockSounds
import org.smartiscan.clock.ui.AnalogClockView
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.ClockBackground
import org.smartiscan.clock.ui.ClockFonts
import org.smartiscan.clock.ui.ClockHeaderBar
import org.smartiscan.clock.ui.GlyphDrawable
import org.smartiscan.clock.ui.HorizontalRulerView
import org.smartiscan.clock.ui.TightCenteredTextView
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import kotlin.math.roundToLong

class TimerPage(private val activity: ClockActivity) : LinearLayout(activity) {
    private val header = ClockHeaderBar(activity)
    private val body: RelativeLayout
    private val dial = AnalogClockView(activity).apply { mode = AnalogClockView.Mode.TIMER }
    private val readoutText: TightCenteredTextView
    private val sepLine: View
    private val hintText: TextView
    private val btnReset: ImageView
    private val ruler: HorizontalRulerView
    private val btnPlayPause: ImageView

    private var state = STATE_IDLE
    private var totalMs = 0L
    private var remainMs = 0L
    private var endWallMs = 0L

    init {
        orientation = VERTICAL
        ClockBackground.apply(this)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

        header.setTitle(R.string.tab_timer)
        addView(header)

        body = RelativeLayout(activity).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        addView(body)

        dial.layoutParams = RelativeLayout.LayoutParams(
            Design.px(activity, 1000f),
            Design.px(activity, 1090f),
        ).apply {
            addRule(RelativeLayout.CENTER_HORIZONTAL)
            topMargin = Design.px(activity, 92f)
        }
        body.addView(dial)

        readoutText = TightCenteredTextView(activity).apply {
            configure(
                Design.textPx(activity, 90f),
                0xFFD44D44.toInt(),
                ClockFonts.number(activity),
                Design.px(activity, 67f),
            )
            text = "00:00"
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Design.px(activity, 67f)).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(activity, 1060f)
            }
        }
        body.addView(readoutText)

        sepLine = View(activity).apply {
            id = View.generateViewId()
            val tiled = ClockArt.tiled(activity, "app.clock.divider.timer")
            if (tiled != null) background = tiled else setBackgroundColor(0xFFE6E6E6.toInt())
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 200f), Design.px(activity, 2f)).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(activity, 1228f)
            }
        }
        body.addView(sepLine)

        hintText = TextView(activity).apply {
            typeface = Fonts.typeface(activity, Fonts.WEIGHT_REGULAR)
            setText(R.string.timer_scroll_describe)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 25f))
            setTextColor(0x4D000000)
            gravity = Gravity.CENTER
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                addRule(RelativeLayout.BELOW, sepLine.id)
                topMargin = Design.px(activity, 20f)
            }
        }
        body.addView(hintText)

        // Bottom caliper control row (aligned near bottom matching A11 timer_bottom_control [1962..2082])
        val controlRow = RelativeLayout(activity).apply {
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 120f)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                bottomMargin = Design.px(activity, 63f)
            }
        }
        val btnSz = Design.px(activity, 120f)
        val boundMargin = Design.px(activity, 45f)
        val innerGap = Design.px(activity, 45f)

        btnReset = ImageView(activity).apply {
            id = View.generateViewId()
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = RelativeLayout.LayoutParams(btnSz, btnSz).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                addRule(RelativeLayout.CENTER_VERTICAL)
                marginStart = boundMargin
            }
            setOnClickListener { onResetClicked() }
        }
        btnPlayPause = ImageView(activity).apply {
            id = View.generateViewId()
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = RelativeLayout.LayoutParams(btnSz, btnSz).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.CENTER_VERTICAL)
                marginEnd = boundMargin
            }
            setOnClickListener { onPlayPauseClicked() }
        }
        ruler = HorizontalRulerView(activity).apply {
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 120f)).apply {
                addRule(RelativeLayout.END_OF, btnReset.id)
                addRule(RelativeLayout.START_OF, btnPlayPause.id)
                addRule(RelativeLayout.CENTER_VERTICAL)
                marginStart = innerGap
                marginEnd = innerGap
            }
            listener = object : HorizontalRulerView.Listener {
                override fun onMinutesChanged(minutes: Float, fromUser: Boolean) {
                    if (!fromUser) return
                    val ms = (minutes * 60_000f).roundToLong()
                    if (state == STATE_RUNNING) {
                        // Pause while user is dragging the ruler
                        AlarmScheduler.pauseTimer(activity, ms, ms)
                        state = STATE_PAUSED
                    }
                    totalMs = ms
                    remainMs = ms
                    readoutText.text = ClockPrefs.formatTimerTime(ms)
                    dial.timerMinutes = minutes
                    dial.invalidate()
                    updateButtons()
                }

                override fun onDragReleased(minutes: Float) {
                    val ms = (minutes * 60_000f).roundToLong()
                    if (ms >= 5_000L) {
                        startCountdown(ms, ms)
                    } else {
                        onResetClicked()
                    }
                }
            }
        }
        controlRow.addView(btnReset)
        controlRow.addView(btnPlayPause)
        controlRow.addView(ruler)
        body.addView(controlRow)

        reload()
    }

    fun isRunning(): Boolean = state == STATE_RUNNING

    fun reload() {
        val snap = ClockPrefs.loadTimer(activity)
        state = snap.state
        totalMs = snap.totalMs
        remainMs = snap.remainMs
        endWallMs = snap.endWallMs
        if (state == STATE_RUNNING) {
            val rem = endWallMs - System.currentTimeMillis()
            if (rem <= 0L) {
                state = STATE_IDLE
                totalMs = 0L
                remainMs = 0L
                endWallMs = 0L
                ClockPrefs.saveTimer(activity, 0, 0L, 0L, 0L)
            } else {
                remainMs = rem
            }
        }
        updateButtons()
        tick()
    }

    fun startFromIntent(durationSeconds: Long) {
        val ms = (durationSeconds * 1000L).coerceIn(1_000L, 60L * 60_000L)
        startCountdown(ms, ms)
    }

    private fun startCountdown(total: Long, remain: Long) {
        totalMs = total
        remainMs = remain
        endWallMs = System.currentTimeMillis() + remain
        state = STATE_RUNNING
        AlarmScheduler.scheduleTimer(activity, totalMs, remainMs)
        updateButtons()
        tick()
    }

    private fun onPlayPauseClicked() {
        when (state) {
            STATE_RUNNING -> {
                remainMs = (endWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
                state = STATE_PAUSED
                AlarmScheduler.pauseTimer(activity, totalMs, remainMs)
                updateButtons()
                tick()
            }
            STATE_PAUSED -> {
                if (remainMs > 0L) startCountdown(totalMs, remainMs)
            }
            STATE_IDLE -> Unit
        }
    }

    private fun onResetClicked() {
        if (state != STATE_PAUSED) return
        ClockSounds.play(activity, "app.clock.sound.ruler_back")
        state = STATE_IDLE
        totalMs = 0L
        remainMs = 0L
        endWallMs = 0L
        AlarmScheduler.cancelTimer(activity)
        ruler.minutes = 0f
        updateButtons()
        tick()
    }

    fun tick() {
        val rem = when (state) {
            STATE_RUNNING -> (endWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
            STATE_PAUSED -> remainMs
            else -> remainMs
        }
        if (state == STATE_RUNNING && rem <= 0L) {
            state = STATE_IDLE
            totalMs = 0L
            remainMs = 0L
            endWallMs = 0L
            ruler.minutes = 0f
            updateButtons()
        }
        val minVal = rem / 60_000f
        readoutText.text = ClockPrefs.formatTimerTime(rem)
        dial.timerMinutes = minVal.coerceIn(0f, 60f)
        dial.invalidate()
        if (state == STATE_RUNNING) {
            ruler.minutes = minVal.coerceIn(0f, 60f)
        }
    }

    fun refreshTheme() {
        updateButtons()
        dial.invalidate()
        ruler.invalidate()
    }

    private fun updateButtons() {
        btnReset.isEnabled = state == STATE_PAUSED
        btnPlayPause.isEnabled = state != STATE_IDLE
        btnReset.alpha = 1f
        btnPlayPause.alpha = 1f
        bindBtn(btnReset, "app.clock.stopwatch.reset", "↺", 0xFF4D4D4D.toInt())
        if (state == STATE_RUNNING || state == STATE_IDLE) {
            bindBtn(btnPlayPause, "app.clock.stopwatch.stop", "❚❚", 0xFF4D4D4D.toInt())
        } else {
            bindBtn(btnPlayPause, "app.clock.stopwatch.play", "▶", 0xFF4D4D4D.toInt())
        }
    }

    private fun bindBtn(iv: ImageView, key: String, fallbackGlyph: String, color: Int) {
        val d = ClockArt.drawable(activity, key)
        if (d != null) {
            iv.setImageDrawable(d)
            iv.background = null
        } else {
            iv.setImageDrawable(GlyphDrawable(activity, fallbackGlyph, color))
            iv.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFF6F6F6.toInt())
                setStroke(Design.px(activity, 2f), 0xFFE0E0E0.toInt())
            }
        }
    }

    companion object {
        private const val STATE_IDLE = 0
        private const val STATE_RUNNING = 1
        private const val STATE_PAUSED = 2
    }
}
