/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import org.smartiscan.clock.alarm.AlarmScheduler
import org.smartiscan.clock.data.Alarm
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.data.HolidayCalendar
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.ClockHeaderBar
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.PageBackground
import org.smartiscan.ui.app.AlertDialog
import org.smartiscan.ui.app.MenuDialog
import org.smartiscan.ui.widget.ListItem
import org.smartiscan.ui.widget.ListItemSwitch
import org.smartiscan.ui.widget.ListItemText
import org.smartiscan.ui.widget.LongButton
import org.smartiscan.ui.widget.SwitchButton
import org.smartiscan.ui.widget.TextField
import org.smartiscan.ui.widget.TimePicker
import java.util.Calendar

class AddAlarmActivity : Activity() {
    private var editingId: Long = -1L
    private var hour: Int = 7
    private var minute: Int = 0
    private var daysOfWeek: Int = 0
    private var followHoliday: Boolean = false
    private var vibrate: Boolean = true
    private var label: String = ""
    private var alertUri: String? = null

    private lateinit var countdownView: TextView
    private lateinit var timePicker: TimePicker
    private lateinit var repeatRow: ListItemText
    private lateinit var ringtoneRow: ListItemText
    private lateinit var vibrateRow: ListItemSwitch
    private lateinit var labelRow: ListItemText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        editingId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val existing = if (editingId > 0L) ClockStore.get(this).getAlarm(editingId) else null
        if (existing != null) {
            hour = existing.hour
            minute = existing.minutes
            daysOfWeek = existing.daysOfWeek
            followHoliday = existing.followHoliday
            vibrate = existing.vibrate
            label = existing.label
            alertUri = existing.alertUri
        } else {
            val now = Calendar.getInstance()
            hour = intent.getIntExtra(EXTRA_INIT_HOUR, now.get(Calendar.HOUR_OF_DAY))
            minute = intent.getIntExtra(EXTRA_INIT_MINUTE, now.get(Calendar.MINUTE))
            daysOfWeek = intent.getIntExtra(EXTRA_INIT_DAYS, 0)
            vibrate = intent.getBooleanExtra(EXTRA_INIT_VIBRATE, true)
            label = intent.getStringExtra(EXTRA_INIT_LABEL) ?: ""
            alertUri = intent.getStringExtra(EXTRA_INIT_RINGTONE)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = PageBackground.create(this@AddAlarmActivity)
            fitsSystemWindows = true
        }

        // Title bar: left X, center title, right blue check button (matching A11 alarm_new.png)
        val header = ClockHeaderBar(this).apply {
            setTitle(if (existing != null) R.string.edit_alarm else R.string.new_alarm)
            setIconButton(leftBtn, "app.clock.ic.cancel", "✕", 0xFF666666.toInt())
            leftBtn.setOnClickListener { finish() }
            setIconButton(rightBtn, "app.clock.ic.confirm", "✓", 0xFF4A72E8.toInt(), 0x1A4A72E8)
            rightBtn.setOnClickListener { saveAndFinish() }
        }
        root.addView(header)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, Design.px(this@AddAlarmActivity, 60f))
        }

        countdownView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AddAlarmActivity, 37.5f))
            setTextColor(0x66000000)
            typeface = Fonts.typeface(this@AddAlarmActivity, Fonts.WEIGHT_BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = Design.px(this@AddAlarmActivity, 35f)
            }
        }
        content.addView(countdownView)

        // Rounded card container around TimePicker (matches A11 alarm_new.png)
        val pickerBg = ClockArt.drawable(this, "app.clock.picker.bg")
        val pickerCard = FrameLayout(this).apply {
            background = pickerBg ?: GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = Design.pxF(this@AddAlarmActivity, 24f)
                setStroke(Design.px(this@AddAlarmActivity, 1.5f), 0x1A000000)
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@AddAlarmActivity, 520f),
            ).apply {
                marginStart = Design.px(this@AddAlarmActivity, 30f)
                marginEnd = Design.px(this@AddAlarmActivity, 30f)
                topMargin = Design.px(this@AddAlarmActivity, 35f)
            }
        }
        timePicker = TimePicker(this).apply {
            if (pickerBg != null) background = null
            is24HourView = DateFormat.is24HourFormat(this@AddAlarmActivity)
            val normalPx = Design.px(this@AddAlarmActivity, 37.5f)
            val highlightPx = Design.px(this@AddAlarmActivity, 45f)
            hourPicker.setTextSize(normalPx, highlightPx)
            minutePicker.setTextSize(normalPx, highlightPx)
            amPmPicker.setTextSize(normalPx, highlightPx)
            hourPicker.setTextColor(0xFFB3B3B5.toInt(), 0xFF5079D9.toInt())
            minutePicker.setTextColor(0xFFB3B3B5.toInt(), 0xFF5079D9.toInt())
            amPmPicker.setTextColor(0xFFB3B3B5.toInt(), 0xFF5079D9.toInt())
            setTime(this@AddAlarmActivity.hour, this@AddAlarmActivity.minute)
            setOnTimeChangedListener { _, h, m ->
                this@AddAlarmActivity.hour = h
                this@AddAlarmActivity.minute = m
                updateCountdown()
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        pickerCard.addView(timePicker)
        content.addView(pickerCard)

        // Settings group card (Repeat, Ringtone, Vibrate, Label)
        val groupBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = Design.px(this@AddAlarmActivity, 35f)
            }
        }

        repeatRow = ListItemText(this).apply {
            groupPosition = ListItem.GroupPosition.TOP
            setTitle(R.string.alarm_repeat)
            setArrowVisible(true)
            setOnClickListener { showRepeatDialog() }
        }
        ringtoneRow = ListItemText(this).apply {
            groupPosition = ListItem.GroupPosition.MIDDLE
            setTitle(R.string.alarm_ringtone)
            setArrowVisible(true)
            setOnClickListener {
                startActivityForResult(
                    Intent(this@AddAlarmActivity, RingtoneSettingsActivity::class.java).apply {
                        putExtra(RingtoneSettingsActivity.EXTRA_CURRENT_URI, alertUri)
                    },
                    REQ_RINGTONE,
                )
            }
        }
        vibrateRow = ListItemSwitch(this).apply {
            groupPosition = ListItem.GroupPosition.MIDDLE
            setTitle(R.string.alarm_vibrate)
            setChecked(vibrate)
            visibility = View.GONE
            setOnCheckedChangeListener { _, isChecked -> vibrate = isChecked }
        }
        labelRow = ListItemText(this).apply {
            groupPosition = ListItem.GroupPosition.BOTTOM
            setTitle(R.string.alarm_label)
            setArrowVisible(true)
            setOnClickListener { showLabelDialog() }
        }

        groupBox.addView(repeatRow)
        groupBox.addView(ringtoneRow)
        groupBox.addView(vibrateRow)
        groupBox.addView(labelRow)
        content.addView(groupBox)

        if (existing != null) {
            val delBtn = LongButton(this).apply {
                buttonStyle = LongButton.Style.RED
                setText(R.string.delete_alarm)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = Design.px(this@AddAlarmActivity, 36f)
                    marginStart = Design.px(this@AddAlarmActivity, 30f)
                    marginEnd = Design.px(this@AddAlarmActivity, 30f)
                }
                setOnClickListener { confirmDelete() }
            }
            content.addView(delBtn)
        }

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)

        refreshFields()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_RINGTONE && resultCode == RESULT_OK && data != null) {
            alertUri = if (data.getBooleanExtra(RingtoneSettingsActivity.EXTRA_IS_DEFAULT, false)) {
                null
            } else {
                data.getStringExtra(RingtoneSettingsActivity.EXTRA_RESULT_URI)
            }
            refreshFields()
        }
    }

    private fun refreshFields() {
        val temp = Alarm(
            hour = hour,
            minutes = minute,
            daysOfWeek = daysOfWeek,
            followHoliday = followHoliday,
            vibrate = vibrate,
            label = label,
            alertUri = alertUri,
        )
        repeatRow.setSubtitle(temp.formatRepeat(this))
        ringtoneRow.setSubtitle(resolveRingtoneTitle(alertUri))
        labelRow.setSubtitle(temp.displayLabel(this))
        updateCountdown()
    }

    private fun updateCountdown() {
        val next = HolidayCalendar.computeNextFireTime(this, hour, minute, daysOfWeek, followHoliday, 0L)
        countdownView.text = ClockPrefs.formatCountdownText(this, next)
    }

    @Suppress("DEPRECATION")
    private fun resolveRingtoneTitle(uriStr: String?): String {
        if (uriStr == null) return getString(R.string.ringtone_default)
        if (uriStr.isEmpty()) return getString(R.string.ringtone_silent)
        if (uriStr.startsWith("playlist:")) {
            val pid = uriStr.removePrefix("playlist:").toLongOrNull() ?: return getString(R.string.ringtone_playlist_section)
            try {
                contentResolver.query(
                    MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Playlists.NAME),
                    "${MediaStore.Audio.Playlists._ID}=?",
                    arrayOf(pid.toString()),
                    null,
                )?.use { c ->
                    if (c.moveToFirst()) return c.getString(0) ?: getString(R.string.ringtone_playlist_section)
                }
            } catch (_: Exception) {
            }
            return getString(R.string.ringtone_playlist_section)
        }
        return try {
            val r = RingtoneManager.getRingtone(this, Uri.parse(uriStr))
            r?.getTitle(this)?.takeIf { it.isNotBlank() } ?: getString(R.string.ringtone_custom)
        } catch (_: Exception) {
            getString(R.string.ringtone_custom)
        }
    }

    /** A11 Repeat dialog: Mon..Sun multi-select + "Follow statutory holidays & workdays" toggle. */
    private fun showRepeatDialog() {
        var draftMask = daysOfWeek
        var draftHoliday = followHoliday

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val dayNames = intArrayOf(
            R.string.day_mon, R.string.day_tue, R.string.day_wed,
            R.string.day_thu, R.string.day_fri, R.string.day_sat, R.string.day_sun,
        )
        val holidaySwitch = SwitchButton(this)
        val holidayLabel = TextView(this)

        fun updateHolidayRowEnabled() {
            val enabled = draftMask != 0
            holidaySwitch.isEnabled = enabled
            holidaySwitch.alpha = 1f
            holidayLabel.setTextColor(if (enabled) 0xE6000000.toInt() else 0x4D000000)
            if (!enabled) {
                draftHoliday = false
                holidaySwitch.isChecked = false
            }
        }

        for (i in 0 until 7) {
            val row = RelativeLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    Design.px(this@AddAlarmActivity, 122f),
                )
                setPadding(Design.px(this@AddAlarmActivity, 45f), 0, Design.px(this@AddAlarmActivity, 15f), 0)
            }
            val tv = TextView(this).apply {
                typeface = Fonts.typeface(this@AddAlarmActivity, Fonts.WEIGHT_REGULAR)
                setText(dayNames[i])
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AddAlarmActivity, 38f))
                setTextColor(0xE6000000.toInt())
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply { addRule(RelativeLayout.CENTER_VERTICAL) }
            }
            val checkIv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = RelativeLayout.LayoutParams(
                    Design.px(this@AddAlarmActivity, 80f),
                    Design.px(this@AddAlarmActivity, 80f),
                ).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_END)
                    addRule(RelativeLayout.CENTER_VERTICAL)
                }
            }
            fun renderCheck() {
                val checked = (draftMask and (1 shl i)) != 0
                val d = ClockArt.drawable(this@AddAlarmActivity, "app.clock.ic.check")
                if (d != null) {
                    val m = d.mutate()
                    m.state = if (checked) intArrayOf(android.R.attr.state_checked) else intArrayOf()
                    checkIv.setImageDrawable(m)
                } else {
                    checkIv.setImageDrawable(
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (checked) setColor(0xFFD5544B.toInt())
                            else {
                                setColor(Color.TRANSPARENT)
                                setStroke(Design.px(this@AddAlarmActivity, 3f), 0xFFCCCCCC.toInt())
                            }
                        },
                    )
                }
            }
            renderCheck()
            row.addView(tv)
            row.addView(checkIv)
            row.addView(
                View(this).apply {
                    setBackgroundColor(0xFFEAEAEA.toInt())
                    layoutParams = RelativeLayout.LayoutParams(
                        RelativeLayout.LayoutParams.MATCH_PARENT,
                        Design.px(this@AddAlarmActivity, 1.5f).coerceAtLeast(1),
                    ).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM) }
                },
            )
            row.setOnClickListener {
                draftMask = draftMask xor (1 shl i)
                renderCheck()
                updateHolidayRowEnabled()
            }
            container.addView(row)
        }

        // Footer row: Follow statutory holidays & make-up workdays
        val footer = RelativeLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@AddAlarmActivity, 130f),
            )
            setPadding(Design.px(this@AddAlarmActivity, 45f), 0, Design.px(this@AddAlarmActivity, 20f), 0)
        }
        holidaySwitch.apply {
            id = View.generateViewId()
            isChecked = draftHoliday
            setOnCheckedChangeListener { _, isChecked -> draftHoliday = isChecked }
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
        }
        holidayLabel.apply {
            typeface = Fonts.typeface(this@AddAlarmActivity, Fonts.WEIGHT_REGULAR)
            setText(R.string.alarm_follow_holiday)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@AddAlarmActivity, 38f))
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                addRule(RelativeLayout.START_OF, holidaySwitch.id)
                addRule(RelativeLayout.CENTER_VERTICAL)
                marginEnd = Design.px(this@AddAlarmActivity, 16f)
            }
        }
        footer.addView(holidayLabel)
        footer.addView(holidaySwitch)
        container.addView(footer)
        updateHolidayRowEnabled()

        val dlg = AlertDialog.Builder(this)
            .setTitle(R.string.alarm_repeat)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _: DialogInterface, _: Int ->
                daysOfWeek = draftMask
                followHoliday = draftHoliday
                refreshFields()
            }
            .create()
        dlg.show()
        dlg.window?.let { w ->
            val lp = w.attributes
            lp.y = Design.px(this, 30f)
            w.attributes = lp
        }
    }

    private fun showLabelDialog() {
        val box = FrameLayout(this).apply {
            setPadding(
                Design.px(this@AddAlarmActivity, 42f),
                Design.px(this@AddAlarmActivity, 28f),
                Design.px(this@AddAlarmActivity, 42f),
                Design.px(this@AddAlarmActivity, 28f),
            )
        }
        val edit = TextField(this).apply {
            setText(label)
            hint = getString(R.string.alarm_default_label)
            isSingleLine = true
            setSelection(text.length)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        box.addView(edit)
        AlertDialog.Builder(this)
            .setTitle(R.string.alarm_label)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                label = edit.text.toString().trim()
                refreshFields()
            }
            .show()
    }

    private fun confirmDelete() {
        if (editingId <= 0L) return
        val dlg = MenuDialog(this)
        dlg.setTitle(getString(R.string.delete_alarms_title))
        dlg.setPositiveButton(getString(R.string.confirm_delete)) {
            dlg.dismiss()
            ClockStore.get(this).deleteAlarms(listOf(editingId))
            AlarmScheduler.scheduleNextAlarm(this)
            finish()
        }
        dlg.show()
    }

    private fun saveAndFinish() {
        val store = ClockStore.get(this)
        val alarm = Alarm(
            id = editingId,
            hour = hour,
            minutes = minute,
            daysOfWeek = daysOfWeek,
            enabled = true,
            vibrate = vibrate,
            label = label,
            alertUri = alertUri,
            followHoliday = followHoliday,
            snoozedUntil = 0L,
            skipUntil = 0L,
        )
        if (editingId > 0L) store.updateAlarm(alarm) else store.insertAlarm(alarm)
        AlarmScheduler.scheduleNextAlarm(this)
        finish()
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_INIT_HOUR = "init_hour"
        const val EXTRA_INIT_MINUTE = "init_minute"
        const val EXTRA_INIT_DAYS = "init_days"
        const val EXTRA_INIT_VIBRATE = "init_vibrate"
        const val EXTRA_INIT_LABEL = "init_label"
        const val EXTRA_INIT_RINGTONE = "init_ringtone"
        private const val REQ_RINGTONE = 101
    }
}
