/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import org.smartiscan.clock.alarm.AlarmScheduler
import org.smartiscan.clock.data.Alarm
import org.smartiscan.clock.data.ClockStore

/** Handles standard AlarmClock SET_ALARM / SET_TIMER / DISMISS_ALARM / SNOOZE_ALARM intents. */
class HandleApiCallsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            AlarmClock.ACTION_SET_ALARM -> handleSetAlarm(intent)
            AlarmClock.ACTION_SET_TIMER -> handleSetTimer(intent)
            AlarmClock.ACTION_DISMISS_ALARM -> handleDismissAlarm()
            AlarmClock.ACTION_SNOOZE_ALARM -> handleSnoozeAlarm()
        }
        finish()
    }

    private fun handleSetAlarm(i: Intent) {
        val hasHour = i.hasExtra(AlarmClock.EXTRA_HOUR)
        val hasMin = i.hasExtra(AlarmClock.EXTRA_MINUTES)
        val hour = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1)
        val minute = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
        val skipUi = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE) ?: ""
        val vibrate = i.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true)
        val ringtone = when (val r = i.getStringExtra(AlarmClock.EXTRA_RINGTONE)) {
            null -> null
            AlarmClock.VALUE_RINGTONE_SILENT, "" -> ""
            else -> r
        }
        var daysMask = 0
        i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)?.forEach { calDay ->
            val mon0 = Alarm.calendarDayToMon0(calDay)
            daysMask = daysMask or (1 shl mon0)
        }

        if (!hasHour || hour !in 0..23 || minute !in 0..59) {
            startActivity(
                Intent(this, AddAlarmActivity::class.java).apply {
                    putExtra(AddAlarmActivity.EXTRA_INIT_LABEL, label)
                    putExtra(AddAlarmActivity.EXTRA_INIT_DAYS, daysMask)
                    putExtra(AddAlarmActivity.EXTRA_INIT_VIBRATE, vibrate)
                    if (ringtone != null) putExtra(AddAlarmActivity.EXTRA_INIT_RINGTONE, ringtone)
                },
            )
            return
        }

        val store = ClockStore.get(this)
        val existing = store.getAllAlarms().firstOrNull {
            it.hour == hour && it.minutes == minute && it.daysOfWeek == daysMask && it.label == label
        }
        val saved = if (existing != null) {
            store.updateAlarm(existing.copy(enabled = true, vibrate = vibrate, alertUri = ringtone ?: existing.alertUri))
        } else if (store.getAlarmCount() < Alarm.MAX_ALARMS) {
            store.insertAlarm(
                Alarm(
                    hour = hour,
                    minutes = minute,
                    daysOfWeek = daysMask,
                    enabled = true,
                    vibrate = vibrate,
                    label = label,
                    alertUri = ringtone,
                ),
            )
        } else {
            return
        }
        AlarmScheduler.scheduleNextAlarm(this)
        if (!skipUi && hasMin) {
            startActivity(
                Intent(this, ClockActivity::class.java).apply {
                    putExtra(ClockActivity.EXTRA_TAB, ClockActivity.TAB_ALARM)
                },
            )
        } else if (!skipUi) {
            startActivity(
                Intent(this, AddAlarmActivity::class.java).apply {
                    putExtra(AddAlarmActivity.EXTRA_ALARM_ID, saved.id)
                },
            )
        }
    }

    private fun handleSetTimer(i: Intent) {
        val lengthSec = i.getIntExtra(AlarmClock.EXTRA_LENGTH, -1)
        val skipUi = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        if (lengthSec > 0) {
            val ms = (lengthSec.toLong() * 1000L).coerceIn(1_000L, 60L * 60_000L)
            if (skipUi) {
                AlarmScheduler.scheduleTimer(this, ms, ms)
                return
            }
            startActivity(
                Intent(this, ClockActivity::class.java).apply {
                    putExtra(ClockActivity.EXTRA_TAB, ClockActivity.TAB_TIMER)
                    putExtra(ClockActivity.EXTRA_START_TIMER_SEC, lengthSec.toLong())
                },
            )
        } else {
            startActivity(
                Intent(this, ClockActivity::class.java).apply {
                    putExtra(ClockActivity.EXTRA_TAB, ClockActivity.TAB_TIMER)
                },
            )
        }
    }

    private fun handleDismissAlarm() {
        val next = AlarmScheduler.getNextEnabledAlarm(this)
        if (next != null) {
            AlarmScheduler.dismissAlarm(this, next.id)
        } else {
            AlarmScheduler.stopAlarmKlaxon(this)
        }
    }

    private fun handleSnoozeAlarm() {
        val next = AlarmScheduler.getNextEnabledAlarm(this)
        if (next != null) {
            AlarmScheduler.snoozeAlarm(this, next.id)
        }
    }
}

/** Handles ACTION_SHOW_ALARMS and ACTION_SHOW_TIMERS (no permission required). */
class ShowClockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tab = if (intent?.action == AlarmClock.ACTION_SHOW_TIMERS) {
            ClockActivity.TAB_TIMER
        } else {
            ClockActivity.TAB_ALARM
        }
        startActivity(
            Intent(this, ClockActivity::class.java).apply {
                putExtra(ClockActivity.EXTRA_TAB, tab)
            },
        )
        finish()
    }
}
