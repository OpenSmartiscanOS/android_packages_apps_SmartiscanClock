/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import org.smartiscan.clock.alarm.AlarmKlaxonService
import org.smartiscan.clock.alarm.AlarmScheduler
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.WindowBlur

/**
 * Full-screen countdown timer-finished alert (ClockSmartisan-07).
 * Uses unified [WindowBlur] + A11 three-part TimeUp dialog card.
 */
class TimeUpActivity : Activity() {
    private var blurHandle: WindowBlur.Handle? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        blurHandle = WindowBlur.attach(window, 100f, 0x66000000, 0xCC161618.toInt(), true)

        val totalMs = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_TOTAL_MS, 60_000L)
        val root = FrameLayout(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                Design.px(this@TimeUpActivity, 770f),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
            if (ClockArt.drawable(this@TimeUpActivity, "app.clock.timeup.bg_top") == null) {
                background = GradientDrawable().apply {
                    setColor(0xFFFAFAFA.toInt())
                    cornerRadius = Design.pxF(this@TimeUpActivity, 24f)
                }
            }
        }

        val title = TextView(this).apply {
            setText(R.string.timer_notice)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@TimeUpActivity, 45f))
            setTextColor(0x9A000000.toInt())
            typeface = Fonts.typeface(this@TimeUpActivity, Fonts.WEIGHT_BOLD)
            gravity = Gravity.CENTER
            ClockArt.drawable(this@TimeUpActivity, "app.clock.timeup.bg_top")?.let { background = it }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@TimeUpActivity, 120f),
            )
        }

        val msg = TextView(this).apply {
            typeface = Fonts.typeface(this@TimeUpActivity, Fonts.WEIGHT_REGULAR)
            text = AlarmKlaxonService.formatTimeUpMessage(this@TimeUpActivity, totalMs)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@TimeUpActivity, 37.5f))
            setTextColor(0x9A000000.toInt())
            gravity = Gravity.CENTER
            minimumHeight = Design.px(this@TimeUpActivity, 240f)
            setPadding(
                Design.px(this@TimeUpActivity, 45f),
                Design.px(this@TimeUpActivity, 45f),
                Design.px(this@TimeUpActivity, 45f),
                Design.px(this@TimeUpActivity, 45f),
            )
            ClockArt.drawable(this@TimeUpActivity, "app.clock.timeup.bg_mid")?.let { background = it }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val bottomBox = FrameLayout(this).apply {
            setPadding(
                Design.px(this@TimeUpActivity, 45f),
                Design.px(this@TimeUpActivity, 20f),
                Design.px(this@TimeUpActivity, 45f),
                Design.px(this@TimeUpActivity, 20f),
            )
            ClockArt.drawable(this@TimeUpActivity, "app.clock.timeup.bg_bottom")?.let { background = it }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@TimeUpActivity, 128f),
            )
        }
        val okBtn = TextView(this).apply {
            setText(R.string.ok)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@TimeUpActivity, 34f))
            setTextColor(Color.WHITE)
            typeface = Fonts.typeface(this@TimeUpActivity, Fonts.WEIGHT_BOLD)
            gravity = Gravity.CENTER
            background = ClockArt.drawable(this@TimeUpActivity, "app.clock.timeup.btn")
                ?: GradientDrawable().apply {
                    setColor(0xFFD5544B.toInt())
                    cornerRadius = Design.pxF(this@TimeUpActivity, 12f)
                }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@TimeUpActivity, 86f),
                Gravity.CENTER,
            )
            setOnClickListener { dismissAndStop() }
        }
        bottomBox.addView(okBtn)

        card.addView(title)
        card.addView(msg)
        card.addView(bottomBox)
        root.addView(card)
        setContentView(root)

        // A11 TimeUp.onBackPressed is an empty override: back is ignored on the timer-up
        // alert so the ringing cannot be orphaned without UI; only 确定 stops it.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
        }
    }

    override fun onDestroy() {
        blurHandle?.detach()
        super.onDestroy()
    }

    private fun dismissAndStop() {
        stopService(Intent(this, AlarmKlaxonService::class.java))
        getSystemService(NotificationManager::class.java)?.cancel(AlarmScheduler.NOTIF_TIMER_DONE)
        finish()
    }
}
