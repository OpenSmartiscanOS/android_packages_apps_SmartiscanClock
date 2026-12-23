/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.pages

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.clock.AddAlarmActivity
import org.smartiscan.clock.ClockActivity
import org.smartiscan.clock.R
import org.smartiscan.clock.alarm.AlarmScheduler
import org.smartiscan.clock.data.Alarm
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.data.HolidayCalendar
import org.smartiscan.clock.ui.AnalogClockView
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.ClockBackground
import org.smartiscan.clock.ui.ClockHeaderBar
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.app.MenuDialog
import org.smartiscan.ui.widget.SwitchButton
import org.smartiscan.ui.widget.TipToast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class AlarmPage(private val activity: ClockActivity) : LinearLayout(activity) {
    private val header = ClockHeaderBar(activity)
    private val dialBox: RelativeLayout
    private val dial = AnalogClockView(activity).apply { mode = AnalogClockView.Mode.ALARM }
    private val labelText: TextView
    private val divider: View
    private val listView: ListView

    private var alarms: List<Alarm> = emptyList()
    private var editMode = false
    private val selectedIds = LinkedHashSet<Long>()
    private val adapter = AlarmAdapter()

    init {
        orientation = VERTICAL
        ClockBackground.apply(this)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

        header.setTitle(R.string.tab_alarm)
        addView(header)

        // Top dial/text section (A11 text_holder_height 491dp = 1227.5px)
        dialBox = RelativeLayout(activity).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 1227.5f))
        }
        dial.layoutParams = RelativeLayout.LayoutParams(
            Design.px(activity, 1000f),
            Design.px(activity, 1090f),
        ).apply {
            addRule(RelativeLayout.CENTER_HORIZONTAL)
            topMargin = Design.px(activity, 92f)
        }
        dialBox.addView(dial)

        labelText = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 45f))
            setTextColor(0xB3000000.toInt())
            typeface = Fonts.typeface(activity, Fonts.WEIGHT_BOLD)
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = RelativeLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                addRule(RelativeLayout.ALIGN_PARENT_TOP)
                topMargin = Design.px(activity, 1080f)
            }
        }
        dialBox.addView(labelText)
        addView(dialBox)

        divider = View(activity).apply {
            setBackgroundColor(0xFFE6E6E6.toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 1.5f).coerceAtLeast(1))
        }
        addView(divider)

        listView = ListView(activity).apply {
            divider = null
            dividerHeight = 0
            setSelector(android.R.color.transparent)
            val footer = LinearLayout(activity).apply {
                orientation = VERTICAL
                layoutParams = android.widget.AbsListView.LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    Design.px(activity, 738.3f),
                )
                addView(View(activity).apply {
                    setBackgroundColor(0xFFE6E6E6.toInt())
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 1.5f).coerceAtLeast(1))
                })
            }
            addFooterView(footer, null, false)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = -this@AlarmPage.divider.layoutParams.height
            }
            adapter = this@AlarmPage.adapter
        }
        addView(listView)

        reload()
    }

    fun isEditing(): Boolean = editMode

    fun exitEditMode() {
        if (!editMode) return
        editMode = false
        selectedIds.clear()
        updateLayoutState()
        adapter.notifyDataSetChanged()
    }

    fun reload() {
        alarms = ClockStore.get(activity).recomputeAllFireTimes()
        if (alarms.isEmpty() && editMode) {
            editMode = false
            selectedIds.clear()
        } else {
            val valid = alarms.map { it.id }.toHashSet()
            selectedIds.retainAll(valid)
        }
        updateLayoutState()
        adapter.notifyDataSetChanged()
        tick()
    }

    fun tick() {
        val cal = Calendar.getInstance()
        val now = cal.timeInMillis
        val next = alarms.filter { it.enabled && it.nextFireTime > now }.minByOrNull { it.nextFireTime }
        dial.alarmHourValue = if (next != null) {
            val nc = Calendar.getInstance().apply { timeInMillis = next.nextFireTime }
            (nc.get(Calendar.HOUR_OF_DAY) % 12) + nc.get(Calendar.MINUTE) / 60f
        } else {
            -1f
        }
        dial.setFromCalendar(cal, smoothSecond = false)
        labelText.text = when {
            alarms.isEmpty() -> activity.getString(R.string.no_alarm)
            next == null -> activity.getString(R.string.alarm_all_off)
            else -> ClockPrefs.formatCountdownText(activity, next.nextFireTime, now)
        }
    }

    fun refreshTheme() {
        updateHeaderButtons()
        dial.invalidate()
        adapter.notifyDataSetChanged()
    }

    private fun updateLayoutState() {
        val hasItems = alarms.isNotEmpty()
        val boxH = Design.px(activity, if (editMode) 635f else 1227.5f)
        if (dialBox.layoutParams.height != boxH) {
            dialBox.layoutParams = (dialBox.layoutParams as LayoutParams).apply { height = boxH }
        }
        val dialLp = dial.layoutParams as RelativeLayout.LayoutParams
        val labelLp = labelText.layoutParams as RelativeLayout.LayoutParams
        if (editMode) {
            dial.dialScale = 0.5f
            dialLp.topMargin = Design.px(activity, -302.5f)
            labelLp.topMargin = Design.px(activity, 510f)
            labelText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 38f))
        } else {
            dial.dialScale = 1.0f
            dialLp.topMargin = Design.px(activity, 92f)
            labelLp.topMargin = Design.px(activity, 1080f)
            labelText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 45f))
        }
        dial.layoutParams = dialLp
        labelText.layoutParams = labelLp
        divider.visibility = if (hasItems) VISIBLE else GONE
        listView.visibility = if (hasItems) VISIBLE else GONE
        updateHeaderButtons()
    }

    private fun updateHeaderButtons() {
        if (editMode) {
            header.setIconButton(header.leftBtn, "app.clock.ic.cancel", "✕", 0xFF666666.toInt())
            header.leftBtn.setOnClickListener { exitEditMode() }
            val hasSel = selectedIds.isNotEmpty()
            header.setIconButton(
                header.rightBtn,
                "app.clock.ic.delete",
                "🗑",
                if (hasSel) 0xFFD5544B.toInt() else 0x44D5544B,
                if (hasSel) 0x1AD5544B else 0x0AD5544B,
            )
            header.rightBtn.isEnabled = hasSel
            header.rightBtn.setOnClickListener { confirmDeleteSelected() }
        } else {
            if (alarms.isNotEmpty()) {
                header.setIconButton(header.leftBtn, "app.clock.ic.edit", "☰")
                header.leftBtn.setOnClickListener {
                    editMode = true
                    selectedIds.clear()
                    updateLayoutState()
                    adapter.notifyDataSetChanged()
                }
            } else {
                header.leftBtn.visibility = GONE
            }
            header.setIconButton(header.rightBtn, "app.clock.ic.add", "+")
            header.rightBtn.isEnabled = true
            header.rightBtn.setOnClickListener { openAddAlarm(null) }
        }
    }

    private fun openAddAlarm(alarmId: Long?) {
        if (alarmId == null && alarms.size >= Alarm.MAX_ALARMS) {
            TipToast.makeText(activity, activity.getString(R.string.alarm_count_over_limit), TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD).show(activity)
            return
        }
        val intent = Intent(activity, AddAlarmActivity::class.java)
        if (alarmId != null) intent.putExtra(AddAlarmActivity.EXTRA_ALARM_ID, alarmId)
        activity.startActivity(intent)
    }

    private fun confirmDeleteSelected() {
        if (selectedIds.isEmpty()) return
        val ids = selectedIds.toList()
        val dlg = MenuDialog(activity)
        dlg.setTitle(activity.getString(R.string.delete_alarms_title))
        dlg.setPositiveButton(activity.getString(R.string.confirm_delete)) {
            dlg.dismiss()
            ClockStore.get(activity).deleteAlarms(ids)
            AlarmScheduler.scheduleNextAlarm(activity)
            editMode = false
            selectedIds.clear()
            reload()
        }
        dlg.show()
    }

    private fun onToggleAlarm(alarm: Alarm, targetEnabled: Boolean) {
        if (!targetEnabled && alarm.isRepeating && alarm.enabled) {
            showRepeatDisableSheet(alarm)
            return
        }
        val store = ClockStore.get(activity)
        store.updateAlarm(alarm.copy(enabled = targetEnabled, snoozedUntil = 0L, skipUntil = 0L))
        AlarmScheduler.scheduleNextAlarm(activity)
        reload()
    }

    private fun showRepeatDisableSheet(alarm: Alarm) {
        val nextMs = HolidayCalendar.computeNextFireTime(
            activity, alarm.hour, alarm.minutes, alarm.daysOfWeek, alarm.followHoliday, 0L
        )
        val nowCal = Calendar.getInstance()
        val nextCal = Calendar.getInstance().apply { timeInMillis = nextMs }
        val dateStr = SimpleDateFormat("M.d", Locale.getDefault()).format(Date(nextMs))
        val dayDiff = nextCal.get(Calendar.DAY_OF_YEAR) - nowCal.get(Calendar.DAY_OF_YEAR) +
            (nextCal.get(Calendar.YEAR) - nowCal.get(Calendar.YEAR)) * 365
        val skipText = when (dayDiff) {
            0 -> activity.getString(R.string.skip_today_once, dateStr)
            1 -> activity.getString(R.string.skip_tomorrow_once, dateStr)
            else -> activity.getString(R.string.skip_date_once, dateStr)
        }
        var acted = false
        val dlg = MenuDialog(activity)
        dlg.setTitle(activity.getString(R.string.close_repeat_alarm_title))
        dlg.setItems(arrayOf(skipText, activity.getString(R.string.turn_off_repeat_alarm))) { _, which ->
            acted = true
            dlg.dismiss()
            if (which == 0) {
                AlarmScheduler.skipNextOccurrence(activity, alarm.id)
            } else {
                ClockStore.get(activity).updateAlarm(alarm.copy(enabled = false, snoozedUntil = 0L, skipUntil = 0L))
                AlarmScheduler.scheduleNextAlarm(activity)
            }
            reload()
        }
        dlg.setOnDismissListener {
            if (!acted) adapter.notifyDataSetChanged()
        }
        dlg.show()
    }

    private inner class AlarmAdapter : BaseAdapter() {
        override fun getCount(): Int = alarms.size
        override fun getItem(pos: Int): Alarm = alarms[pos]
        override fun getItemId(pos: Int): Long = alarms[pos].id

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? AlarmRowView) ?: AlarmRowView(activity)
            val alarm = alarms[pos]
            val checked = selectedIds.contains(alarm.id)
            row.bind(
                alarm = alarm,
                editMode = editMode,
                checked = checked,
                onClick = {
                    if (editMode) {
                        if (selectedIds.contains(alarm.id)) selectedIds.remove(alarm.id) else selectedIds.add(alarm.id)
                        updateHeaderButtons()
                        notifyDataSetChanged()
                    } else {
                        openAddAlarm(alarm.id)
                    }
                },
                onToggle = { enabled -> onToggleAlarm(alarm, enabled) },
            )
            return row
        }
    }

    private class AlarmRowView(context: Context) : RelativeLayout(context) {
        private val checkIcon: ImageView
        private val textCol: LinearLayout
        private val timeText: TextView
        private val amPmText: TextView
        private val ringTimeText: TextView
        private val labelText: TextView
        private val repeatText: TextView
        private val switchBtn: SwitchButton
        private val greenDot: View
        private val arrowIcon: ImageView

        init {
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(0x08000000))
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            minimumHeight = Design.px(context, 150f)

            checkIcon = ImageView(context).apply {
                id = View.generateViewId()
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(Design.px(context, 113f), Design.px(context, 113f)).apply {
                    addRule(ALIGN_PARENT_START)
                    addRule(CENTER_VERTICAL)
                    marginStart = Design.px(context, 17f)
                }
                visibility = GONE
            }
            addView(checkIcon)

            switchBtn = SwitchButton(context).apply {
                id = View.generateViewId()
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(ALIGN_PARENT_END)
                    addRule(CENTER_VERTICAL)
                    marginEnd = Design.px(context, 20f)
                }
            }
            addView(switchBtn)

            greenDot = View(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0xFF97BD97.toInt(), 0xFF7AA97A.toInt()),
                ).apply { shape = GradientDrawable.OVAL }
                layoutParams = LayoutParams(Design.px(context, 24f), Design.px(context, 24f)).apply {
                    addRule(ALIGN_PARENT_END)
                    addRule(CENTER_VERTICAL)
                    marginEnd = Design.px(context, 126f)
                }
            }
            addView(greenDot)

            arrowIcon = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(Design.px(context, 70f), Design.px(context, 90f)).apply {
                    addRule(ALIGN_PARENT_END)
                    addRule(CENTER_VERTICAL)
                    marginEnd = Design.px(context, 19f)
                }
                visibility = GONE
            }
            addView(arrowIcon)

            textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LayoutParams(Design.px(context, 848f), LayoutParams.WRAP_CONTENT).apply {
                    addRule(ALIGN_PARENT_START)
                    addRule(CENTER_VERTICAL)
                    marginStart = Design.px(context, 47f)
                }
            }

            val timeRow = RelativeLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    Design.px(context, 67f),
                )
            }
            timeText = TextView(context).apply {
                id = View.generateViewId()
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 50f))
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_START)
                    addRule(RelativeLayout.ALIGN_PARENT_TOP)
                }
            }
            amPmText = TextView(context).apply {
                id = View.generateViewId()
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                setPadding(Design.px(context, 10f), 0, 0, 0)
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    addRule(RelativeLayout.END_OF, timeText.id)
                    addRule(RelativeLayout.ALIGN_TOP, timeText.id)
                    topMargin = Design.px(context, 7.5f)
                }
            }
            ringTimeText = TextView(context).apply {
                id = View.generateViewId()
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                setTextColor(0x99000000.toInt())
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                setPadding(Design.px(context, 25f), 0, 0, 0)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    addRule(RelativeLayout.END_OF, amPmText.id)
                    addRule(RelativeLayout.CENTER_VERTICAL)
                }
            }
            timeRow.addView(timeText)
            timeRow.addView(amPmText)
            timeRow.addView(ringTimeText)
            textCol.addView(timeRow)

            val subRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    Design.px(context, 41f),
                )
            }
            labelText = TextView(context).apply {
                typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                setTextColor(0x66000000)
                setMaxEms(7)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            val shortLine = View(context).apply {
                setBackgroundColor(0x1A000000)
                layoutParams = LinearLayout.LayoutParams(
                    Design.px(context, 1.7f).coerceAtLeast(1),
                    Design.px(context, 25f),
                ).apply {
                    marginStart = Design.px(context, 12.5f)
                    marginEnd = Design.px(context, 12.5f)
                }
            }
            repeatText = TextView(context).apply {
                typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                setTextColor(0x66000000)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            subRow.addView(labelText)
            subRow.addView(shortLine)
            subRow.addView(repeatText)
            textCol.addView(subRow)
            addView(textCol)

            val div = View(context).apply {
                setBackgroundColor(0xFFE6E6E6.toInt())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, 1.5f).coerceAtLeast(1)).apply {
                    addRule(ALIGN_PARENT_TOP)
                }
            }
            addView(div)
        }

        fun bind(
            alarm: Alarm,
            editMode: Boolean,
            checked: Boolean,
            onClick: () -> Unit,
            onToggle: (Boolean) -> Unit,
        ) {
            val (t, ap) = alarm.formatTimeParts(context)
            timeText.text = t
            amPmText.text = ap
            amPmText.visibility = if (ap.isEmpty()) GONE else VISIBLE

            val activeColor = ClockArt.color(context, "app.clock.color.accent_red", 0xFFD5544B.toInt())
            val color = when {
                editMode -> 0xB3000000.toInt()
                alarm.enabled -> activeColor
                else -> 0x66000000
            }
            timeText.setTextColor(color)
            amPmText.setTextColor(color)

            if (alarm.enabled && alarm.nextFireTime > 0L) {
                ringTimeText.visibility = VISIBLE
                ringTimeText.text = if (alarm.isSnoozed()) {
                    ClockPrefs.formatCountdownText(context, alarm.snoozedUntil)
                } else {
                    ClockPrefs.formatCountdownText(context, alarm.nextFireTime)
                }
            } else {
                ringTimeText.visibility = INVISIBLE
            }

            labelText.text = alarm.displayLabel(context)
            repeatText.text = alarm.formatRepeat(context).let { base ->
                if (alarm.skipUntil > System.currentTimeMillis()) {
                    base + "  " + context.getString(R.string.alarm_skipped_once)
                } else {
                    base
                }
            }

            checkIcon.visibility = if (editMode) VISIBLE else GONE
            if (editMode) {
                val d = ClockArt.drawable(context, "app.clock.ic.check")
                if (d != null) {
                    val m = d.mutate()
                    m.state = if (checked) intArrayOf(android.R.attr.state_checked) else intArrayOf()
                    checkIcon.setImageDrawable(m)
                } else {
                    checkIcon.setImageDrawable(makeFallbackCheck(checked))
                }
            }

            (textCol.layoutParams as LayoutParams).marginStart =
                Design.px(context, if (editMode) 147f else 47f)

            switchBtn.visibility = if (editMode) GONE else VISIBLE
            greenDot.visibility = if (!editMode && alarm.enabled) VISIBLE else GONE
            switchBtn.setOnCheckedChangeListener(null)
            switchBtn.isChecked = alarm.enabled
            switchBtn.setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }

            arrowIcon.visibility = if (editMode) VISIBLE else GONE
            if (editMode) {
                val d = ClockArt.drawable(context, "app.clock.ic.arrow")
                if (d != null) arrowIcon.setImageDrawable(d)
                else arrowIcon.setImageDrawable(org.smartiscan.clock.ui.GlyphDrawable(context, "›", 0xFF9A9A9A.toInt()))
            }

            setOnClickListener { onClick() }
        }

        private fun makeFallbackCheck(checked: Boolean): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (checked) {
                setColor(0xFFD5544B.toInt())
            } else {
                setColor(Color.TRANSPARENT)
                setStroke(Design.px(context, 3f), 0xFFCCCCCC.toInt())
            }
        }
    }
}
