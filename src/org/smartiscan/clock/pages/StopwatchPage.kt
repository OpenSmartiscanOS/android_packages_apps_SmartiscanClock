/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.clock.ClockActivity
import org.smartiscan.clock.R
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockSounds
import org.smartiscan.clock.ui.AnalogClockView
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.ClockBackground
import org.smartiscan.clock.ui.ClockFonts
import org.smartiscan.clock.ui.ClockHeaderBar
import org.smartiscan.clock.ui.GlyphDrawable
import org.smartiscan.clock.ui.TightCenteredTextView
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.app.MenuDialog
import org.smartiscan.ui.widget.TipToast
import java.util.Locale

class StopwatchPage(private val activity: ClockActivity) : LinearLayout(activity) {
    private val header = ClockHeaderBar(activity)
    private val body: RelativeLayout
    private val dial = AnalogClockView(activity).apply { mode = AnalogClockView.Mode.STOPWATCH }
    private val guideOverlay: RelativeLayout
    private val readoutText: TightCenteredTextView
    private val sepLine: View
    private val hintText: TextView
    private val lapList: ListView
    private val bottomControls: LinearLayout
    private val btnSingleStart: ImageView
    private val btnLeftAction: ImageView
    private val btnRightAction: ImageView
    private val midHit: View
    private val leftHit: View
    private val rightHit: View

    private var state = STATE_IDLE
    private var startElapsed = 0L
    private var accumMs = 0L
    private val laps = ArrayList<Long>()
    private var keepScreenOn = false
    private val lapAdapter = LapAdapter()

    init {
        orientation = VERTICAL
        ClockBackground.apply(this)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

        header.setTitle(R.string.tab_stopwatch)
        header.rightBtn.setOnClickListener { toggleKeepScreenOn() }
        addView(header)

        body = RelativeLayout(activity).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        addView(body)

        // Analog stopwatch dial
        dial.layoutParams = RelativeLayout.LayoutParams(
            Design.px(activity, 1000f),
            Design.px(activity, 1090f),
        ).apply {
            addRule(RelativeLayout.CENTER_HORIZONTAL)
            topMargin = Design.px(activity, 92f)
        }
        body.addView(dial)

        // Transparent mechanical button hit targets matching A11 stopwatch_btns
        midHit = View(activity).apply {
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 228f), Design.px(activity, 264f)).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(activity, 127f)
            }
            setOnClickListener { onStartPauseClicked() }
        }
        leftHit = View(activity).apply {
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 256f), Design.px(activity, 250f)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                marginStart = Design.px(activity, 148f)
                topMargin = Design.px(activity, 270f)
            }
            setOnClickListener { onLapClicked() }
        }
        rightHit = View(activity).apply {
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 256f), Design.px(activity, 250f)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                marginEnd = Design.px(activity, 148f)
                topMargin = Design.px(activity, 270f)
            }
            setOnClickListener { onResetClicked() }
        }
        body.addView(midHit)
        body.addView(leftHit)
        body.addView(rightHit)

        // First-time guide bubbles overlay (switches off once user starts timing)
        guideOverlay = RelativeLayout(activity).apply {
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 600f))
        }
        guideOverlay.addView(makeGuideBubble(R.string.stopwatch_guide_switch).apply {
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(activity, 23.5f)
            }
        })
        guideOverlay.addView(makeGuideBubble(R.string.stopwatch_guide_lap).apply {
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                marginStart = Design.px(activity, 159f)
                topMargin = Design.px(activity, 207.5f)
            }
        })
        guideOverlay.addView(makeGuideBubble(R.string.stopwatch_guide_reset).apply {
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                marginStart = Design.px(activity, 687f)
                topMargin = Design.px(activity, 207.5f)
            }
        })
        body.addView(guideOverlay)
        guideOverlay.post { positionGuideBubbles() }

        // Red readout 00:00.00 (topMargin 1180 from content top = 1300 - 120 header)
        readoutText = TightCenteredTextView(activity).apply {
            id = View.generateViewId()
            configure(
                Design.textPx(activity, 90f),
                0xFFD44D44.toInt(),
                ClockFonts.number(activity),
                Design.px(activity, 67f),
            )
            text = "00:00.00"
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Design.px(activity, 67f)).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(activity, 1060f)
            }
        }
        body.addView(readoutText)

        // Short divider line
        sepLine = View(activity).apply {
            id = View.generateViewId()
            val tiled = ClockArt.tiled(activity, "app.clock.divider.stopwatch")
            if (tiled != null) background = tiled else setBackgroundColor(0xFFE6E6E6.toInt())
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 200f), Design.px(activity, 2f)).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                topMargin = Design.px(activity, 1228f)
            }
        }
        body.addView(sepLine)

        hintText = TextView(activity).apply {
            id = View.generateViewId()
            typeface = Fonts.typeface(activity, Fonts.WEIGHT_REGULAR)
            setText(R.string.stopwatch_click_describe)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 25f))
            setTextColor(0x4D000000)
            gravity = Gravity.CENTER
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 400f), Design.px(activity, 75f)).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                addRule(RelativeLayout.BELOW, sepLine.id)
            }
        }
        body.addView(hintText)

        // Bottom control buttons
        bottomControls = LinearLayout(activity).apply {
            id = View.generateViewId()
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 120f)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                bottomMargin = Design.px(activity, 63f)
            }
        }
        val btnSz = Design.px(activity, 120f)
        btnSingleStart = makeRoundBtn(btnSz).apply { setOnClickListener { onStartPauseClicked() } }
        btnLeftAction = makeRoundBtn(btnSz).apply {
            layoutParams = LayoutParams(btnSz, btnSz).apply { marginEnd = Design.px(activity, 75f) }
            setOnClickListener {
                if (state == STATE_RUNNING) onLapClicked() else onResetClicked()
            }
        }
        btnRightAction = makeRoundBtn(btnSz).apply {
            setOnClickListener { onStartPauseClicked() }
        }
        bottomControls.addView(btnSingleStart)
        bottomControls.addView(btnLeftAction)
        bottomControls.addView(btnRightAction)
        body.addView(bottomControls)

        // Lap records tape list between sepLine and bottomControls
        lapList = ListView(activity).apply {
            divider = null
            dividerHeight = 0
            setSelector(android.R.color.transparent)
            adapter = lapAdapter
            layoutParams = RelativeLayout.LayoutParams(Design.px(activity, 400f), LayoutParams.MATCH_PARENT).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                addRule(RelativeLayout.BELOW, sepLine.id)
                addRule(RelativeLayout.ABOVE, bottomControls.id)
                topMargin = Design.px(activity, 12f)
                bottomMargin = Design.px(activity, 16f)
            }
            setOnItemLongClickListener { _, _, _, _ ->
                showCopyDialog()
                true
            }
        }
        body.addView(lapList)

        restoreState()
        refreshTheme()
    }

    private fun makeGuideBubble(textRes: Int): TextView = TextView(activity).apply {
        setText(textRes)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.pxF(activity, 31.5f))
        setTextColor(0xFF4D4D4D.toInt())
        typeface = Fonts.typeface(activity, Fonts.WEIGHT_REGULAR)
        gravity = Gravity.CENTER
        applyGuideBubblePadding(this)
    }

    private fun applyGuideBubblePadding(v: TextView) {
        v.setPadding(
            Design.px(activity, 55f),
            Design.px(activity, 32.5f),
            Design.px(activity, 55f),
            Design.px(activity, 60f),
        )
    }

    private fun positionGuideBubbles() {
        if (guideOverlay.childCount < 3 || midHit.width == 0) return
        val mid = guideOverlay.getChildAt(0)
        val left = guideOverlay.getChildAt(1)
        val right = guideOverlay.getChildAt(2)
        (mid.layoutParams as? RelativeLayout.LayoutParams)?.let { lp ->
            lp.topMargin = (midHit.top - mid.height * 0.75f - Design.pxF(activity, 7.5f)).toInt()
            mid.layoutParams = lp
        }
        (left.layoutParams as? RelativeLayout.LayoutParams)?.let { lp ->
            lp.topMargin = (leftHit.top - left.height * 0.5f).toInt()
            lp.leftMargin = (leftHit.left + leftHit.width * 0.5f - left.width * 0.5f).toInt()
            left.layoutParams = lp
        }
        (right.layoutParams as? RelativeLayout.LayoutParams)?.let { lp ->
            lp.topMargin = (rightHit.top - right.height * 0.5f).toInt()
            lp.leftMargin = (rightHit.left + rightHit.width * 0.5f - right.width * 0.5f).toInt()
            right.layoutParams = lp
        }
    }

    private fun makeRoundBtn(size: Int): ImageView = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LayoutParams(size, size)
    }

    private fun restoreState() {
        val snap = ClockPrefs.loadStopwatch(activity)
        state = snap.state
        startElapsed = snap.startElapsed
        accumMs = snap.accumMs
        laps.clear()
        laps.addAll(snap.laps)
        if (state == STATE_RUNNING && startElapsed > SystemClock.elapsedRealtime()) {
            // Device rebooted while running; reset cleanly
            state = STATE_IDLE
            accumMs = 0L
            startElapsed = 0L
            laps.clear()
        }
        updateUi()
    }

    private fun persist() {
        ClockPrefs.saveStopwatch(activity, state, startElapsed, accumMs, laps)
    }

    fun isRunning(): Boolean = state == STATE_RUNNING

    fun currentElapsedMs(): Long = when (state) {
        STATE_RUNNING -> accumMs + (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(0L)
        STATE_PAUSED -> accumMs
        else -> 0L
    }

    fun tick() {
        val ms = currentElapsedMs()
        readoutText.text = ClockPrefs.formatStopwatchTime(ms)
        dial.stopwatchSeconds = (ms % 60_000L) / 1000f
        dial.invalidate()
    }

    fun refreshTheme() {
        updateHeaderLight()
        val bubbleBg = ClockArt.drawable(activity, "app.clock.stopwatch.guide_bubble")
        for (i in 0 until guideOverlay.childCount) {
            val v = guideOverlay.getChildAt(i)
            if (bubbleBg != null) {
                v.background = bubbleBg.constantState?.newDrawable()?.mutate() ?: bubbleBg
            } else {
                v.background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = Design.pxF(activity, 16f)
                    setStroke(Design.px(activity, 2f), 0xFFE0E0E0.toInt())
                }
            }
            (v as? TextView)?.let { applyGuideBubblePadding(it) }
        }
        guideOverlay.post { positionGuideBubbles() }
        updateButtons()
        dial.invalidate()
    }

    private fun toggleKeepScreenOn() {
        keepScreenOn = !keepScreenOn
        if (keepScreenOn) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            TipToast.makeText(activity, activity.getString(R.string.stopwatch_screen_on), TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD).show(activity)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            TipToast.makeText(activity, activity.getString(R.string.stopwatch_screen_off), TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD).show(activity)
        }
        updateHeaderLight()
    }

    private fun updateHeaderLight() {
        val key = if (keepScreenOn) "app.clock.ic.light_on" else "app.clock.ic.light_off"
        header.setIconButton(header.rightBtn, key, "☀", if (keepScreenOn) 0xFFD5544B.toInt() else 0xFF666666.toInt())
    }

    private fun dismissGuide() {
        if (!ClockPrefs.isStopwatchGuideDismissed(activity)) {
            ClockPrefs.setStopwatchGuideDismissed(activity)
            guideOverlay.visibility = GONE
        }
    }

    private fun onStartPauseClicked() {
        dismissGuide()
        ClockSounds.play(activity, "app.clock.sound.stopwatch_mid")
        when (state) {
            STATE_IDLE, STATE_PAUSED -> {
                startElapsed = SystemClock.elapsedRealtime()
                state = STATE_RUNNING
            }
            STATE_RUNNING -> {
                accumMs += (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(0L)
                state = STATE_PAUSED
            }
        }
        persist()
        updateUi()
    }

    private fun onLapClicked() {
        if (state != STATE_RUNNING) return
        if (laps.size >= MAX_LAPS) {
            TipToast.makeText(activity, activity.getString(R.string.stopwatch_lap_over_limit), TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD).show(activity)
            return
        }
        ClockSounds.play(activity, "app.clock.sound.stopwatch_left_right")
        laps.add(0, currentElapsedMs())
        persist()
        lapAdapter.notifyDataSetChanged()
        updateUi()
    }

    private fun onResetClicked() {
        if (state == STATE_IDLE) return
        ClockSounds.play(activity, "app.clock.sound.stopwatch_clear")
        state = STATE_IDLE
        accumMs = 0L
        startElapsed = 0L
        laps.clear()
        persist()
        lapAdapter.notifyDataSetChanged()
        updateUi()
    }

    private fun showCopyDialog() {
        if (laps.isEmpty()) return
        val dlg = MenuDialog(activity)
        dlg.setTitle(activity.getString(R.string.copy_stopwatch_record))
        dlg.setItems(arrayOf(activity.getString(R.string.copy_stopwatch_record))) { _, _ ->
            dlg.dismiss()
            val sb = StringBuilder()
            val total = laps.size
            for (i in laps.indices) {
                val num = total - i
                val cur = laps[i]
                val prev = if (i + 1 < laps.size) laps[i + 1] else 0L
                sb.append(
                    String.format(
                        Locale.US,
                        "%02d  %s  +%s\n",
                        num,
                        ClockPrefs.formatStopwatchTime(cur),
                        ClockPrefs.formatStopwatchTime(cur - prev),
                    ),
                )
            }
            val cm = activity.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("stopwatch_laps", sb.toString().trimEnd()))
            TipToast.makeText(activity, activity.getString(R.string.stopwatch_record_saved), TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD).show(activity)
        }
        dlg.show()
    }

    private fun updateUi() {
        guideOverlay.visibility =
            if (state == STATE_IDLE && !ClockPrefs.isStopwatchGuideDismissed(activity)) VISIBLE else GONE
        val hasLaps = laps.isNotEmpty()
        lapList.visibility = if (hasLaps) VISIBLE else GONE
        hintText.visibility = if (hasLaps) GONE else VISIBLE
        hintText.setText(if (state == STATE_IDLE) R.string.stopwatch_click_describe else R.string.stopwatch_record_to_save)
        updateButtons()
        tick()
    }

    private fun updateButtons() {
        if (state == STATE_IDLE) {
            btnSingleStart.visibility = VISIBLE
            btnLeftAction.visibility = GONE
            btnRightAction.visibility = GONE
            bindRoundBtn(btnSingleStart, "app.clock.stopwatch.play", "▶", 0xFF4D4D4D.toInt())
        } else {
            btnSingleStart.visibility = GONE
            btnLeftAction.visibility = VISIBLE
            btnRightAction.visibility = VISIBLE
            if (state == STATE_RUNNING) {
                bindRoundBtn(btnLeftAction, "app.clock.stopwatch.dot_active", "●", 0xFFD44D44.toInt())
                bindRoundBtn(btnRightAction, "app.clock.stopwatch.stop", "❚❚", 0xFF4D4D4D.toInt())
            } else {
                bindRoundBtn(btnLeftAction, "app.clock.stopwatch.reset", "↺", 0xFF4D4D4D.toInt())
                bindRoundBtn(btnRightAction, "app.clock.stopwatch.play", "▶", 0xFF4D4D4D.toInt())
            }
        }
    }

    private fun bindRoundBtn(iv: ImageView, key: String, fallbackGlyph: String, color: Int) {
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

    private inner class LapAdapter : BaseAdapter() {
        override fun getCount(): Int = laps.size
        override fun getItem(pos: Int): Long = laps[pos]
        override fun getItemId(pos: Int): Long = (laps.size - pos).toLong()

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LapRowView) ?: LapRowView(activity)
            val num = laps.size - pos
            val cur = laps[pos]
            val prev = if (pos + 1 < laps.size) laps[pos + 1] else 0L
            row.bind(num, cur, cur - prev)
            return row
        }
    }

    private class LapRowView(context: Context) : RelativeLayout(context) {
        private val idxView: TextView
        private val totalView: TextView
        private val deltaView: TextView

        init {
            minimumHeight = Design.px(context, 75f)
            idxView = TextView(context).apply {
                typeface = Fonts.typeface(context, 300)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 26f))
                setTextColor(0x66000000)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(ALIGN_PARENT_START)
                    addRule(CENTER_VERTICAL)
                }
            }
            totalView = TextView(context).apply {
                typeface = Fonts.typeface(context, 300)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 36f))
                setTextColor(0x99000000.toInt())
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(CENTER_IN_PARENT)
                }
            }
            deltaView = TextView(context).apply {
                typeface = Fonts.typeface(context, 300)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 26f))
                setTextColor(0x66000000)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(ALIGN_PARENT_END)
                    addRule(CENTER_VERTICAL)
                }
            }
            addView(idxView)
            addView(totalView)
            addView(deltaView)

            val div = View(context).apply {
                setBackgroundColor(0xFFE6E6E6.toInt())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, 1.5f).coerceAtLeast(1)).apply {
                    addRule(ALIGN_PARENT_BOTTOM)
                }
            }
            addView(div)
        }

        fun bind(num: Int, totalMs: Long, deltaMs: Long) {
            idxView.text = String.format(Locale.US, "%02d", num)
            totalView.text = ClockPrefs.formatStopwatchTime(totalMs)
            deltaView.text = "+${ClockPrefs.formatStopwatchTime(deltaMs)}"
        }
    }

    companion object {
        private const val STATE_IDLE = 0
        private const val STATE_RUNNING = 1
        private const val STATE_PAUSED = 2
        private const val MAX_LAPS = 100
    }
}
