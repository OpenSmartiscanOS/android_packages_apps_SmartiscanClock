/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import org.smartiscan.clock.AlarmAlertActivity
import org.smartiscan.clock.ClockActivity
import org.smartiscan.clock.R
import org.smartiscan.clock.TimeUpActivity
import org.smartiscan.clock.data.Alarm
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.data.HolidayCalendar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AlarmScheduler {
    const val ACTION_ALARM_ALERT = "org.smartiscan.clock.ALARM_ALERT"
    const val ACTION_ALARM_DISMISS = "org.smartiscan.clock.ALARM_DISMISS"
    const val ACTION_ALARM_SNOOZE = "org.smartiscan.clock.ALARM_SNOOZE"
    const val ACTION_ALARM_CANCEL_SNOOZE = "org.smartiscan.clock.ALARM_CANCEL_SNOOZE"
    const val ACTION_TIMER_EXPIRED = "org.smartiscan.clock.TIMER_EXPIRED"
    const val ACTION_TIMER_STOP = "org.smartiscan.clock.TIMER_STOP"

    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_TIMER_TOTAL_MS = "timer_total_ms"

    const val CHANNEL_ALARM_ALERT = "smartiscan_clock_alarm_alert"
    const val CHANNEL_ALARM_SNOOZE = "smartiscan_clock_alarm_snooze"
    const val CHANNEL_TIMER_RUNNING = "smartiscan_clock_timer_running"
    const val CHANNEL_TIMER_DONE = "smartiscan_clock_timer_done"

    const val NOTIF_ALARM_RINGING = 1001
    const val NOTIF_TIMER_RUNNING = 1002
    const val NOTIF_TIMER_DONE = 1003
    const val NOTIF_SNOOZE_BASE = 2000

    private const val REQ_NEXT_ALARM = 100
    private const val REQ_TIMER = 200

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val alertCh = NotificationChannel(
            CHANNEL_ALARM_ALERT,
            context.getString(R.string.channel_alarm_alert),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setBypassDnd(true)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val snoozeCh = NotificationChannel(
            CHANNEL_ALARM_SNOOZE,
            context.getString(R.string.channel_alarm_snooze),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        val timerRunCh = NotificationChannel(
            CHANNEL_TIMER_RUNNING,
            context.getString(R.string.channel_timer_running),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        val timerDoneCh = NotificationChannel(
            CHANNEL_TIMER_DONE,
            context.getString(R.string.channel_timer_done),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setBypassDnd(true)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(alertCh)
        nm.createNotificationChannel(snoozeCh)
        nm.createNotificationChannel(timerRunCh)
        nm.createNotificationChannel(timerDoneCh)
    }

    /** Recompute fire times for all alarms and schedule the earliest active one via setAlarmClock. */
    fun scheduleNextAlarm(context: Context): Alarm? {
        val am = context.getSystemService(AlarmManager::class.java) ?: return null
        val store = ClockStore.get(context)
        val all = store.recomputeAllFireTimes()
        val now = System.currentTimeMillis()
        val next = all.filter { it.enabled && it.nextFireTime > now }.minByOrNull { it.nextFireTime }

        val pi = alarmPendingIntent(context, next?.id ?: -1L)
        if (next == null) {
            am.cancel(pi)
            return null
        }
        val showIntent = PendingIntent.getActivity(
            context,
            REQ_NEXT_ALARM + 1,
            Intent(context, ClockActivity::class.java).apply {
                putExtra(ClockActivity.EXTRA_TAB, ClockActivity.TAB_ALARM)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val info = AlarmManager.AlarmClockInfo(next.nextFireTime, showIntent)
        try {
            am.setAlarmClock(info, pi)
        } catch (_: SecurityException) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.nextFireTime, pi)
        }
        return next
    }

    fun getNextEnabledAlarm(context: Context): Alarm? {
        val now = System.currentTimeMillis()
        return ClockStore.get(context).recomputeAllFireTimes()
            .filter { it.enabled && it.nextFireTime > now }
            .minByOrNull { it.nextFireTime }
    }

    fun snoozeAlarm(context: Context, alarmId: Long, minutes: Int = Alarm.DEFAULT_SNOOZE_MINUTES) {
        val store = ClockStore.get(context)
        val alarm = store.getAlarm(alarmId) ?: return
        val snoozeAt = System.currentTimeMillis() + minutes * 60_000L
        val updated = store.updateAlarm(alarm.copy(enabled = true, snoozedUntil = snoozeAt))
        stopAlarmKlaxon(context)
        scheduleNextAlarm(context)
        showSnoozeNotification(context, updated, snoozeAt)
    }

    fun cancelSnooze(context: Context, alarmId: Long) {
        val store = ClockStore.get(context)
        val alarm = store.getAlarm(alarmId) ?: return
        val keepEnabled = alarm.isRepeating
        store.updateAlarm(alarm.copy(enabled = keepEnabled, snoozedUntil = 0L))
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(NOTIF_SNOOZE_BASE + alarmId.toInt())
        scheduleNextAlarm(context)
    }

    fun dismissAlarm(context: Context, alarmId: Long) {
        val store = ClockStore.get(context)
        val alarm = store.getAlarm(alarmId)
        if (alarm != null) {
            val nextEnabled = alarm.isRepeating
            store.updateAlarm(alarm.copy(enabled = nextEnabled, snoozedUntil = 0L, skipUntil = 0L))
        }
        context.getSystemService(NotificationManager::class.java)?.apply {
            cancel(NOTIF_ALARM_RINGING)
            cancel(NOTIF_SNOOZE_BASE + alarmId.toInt())
        }
        stopAlarmKlaxon(context)
        scheduleNextAlarm(context)
    }

    fun skipNextOccurrence(context: Context, alarmId: Long) {
        val store = ClockStore.get(context)
        val alarm = store.getAlarm(alarmId) ?: return
        val next = HolidayCalendar.computeNextFireTime(
            context, alarm.hour, alarm.minutes, alarm.daysOfWeek, alarm.followHoliday, 0L
        )
        store.updateAlarm(alarm.copy(enabled = true, snoozedUntil = 0L, skipUntil = next + 1_000L))
        scheduleNextAlarm(context)
    }

    fun stopAlarmKlaxon(context: Context) {
        context.stopService(Intent(context, AlarmKlaxonService::class.java))
        context.sendBroadcast(Intent(ACTION_ALARM_DISMISS).setPackage(context.packageName))
    }

    fun showSnoozeNotification(context: Context, alarm: Alarm, snoozeAtMs: Long) {
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val fmt = SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault())
        val timeStr = fmt.format(Date(snoozeAtMs))
        val cancelPi = PendingIntent.getBroadcast(
            context,
            NOTIF_SNOOZE_BASE + alarm.id.toInt(),
            Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_ALARM_CANCEL_SNOOZE
                putExtra(EXTRA_ALARM_ID, alarm.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openPi = PendingIntent.getActivity(
            context,
            NOTIF_SNOOZE_BASE + 500 + alarm.id.toInt(),
            Intent(context, ClockActivity::class.java).apply {
                putExtra(ClockActivity.EXTRA_TAB, ClockActivity.TAB_ALARM)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(context, CHANNEL_ALARM_SNOOZE)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.alarm_notify_snooze_label, alarm.displayLabel(context)))
            .setContentText(context.getString(R.string.alarm_notify_snooze_text, timeStr))
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.alarm_cancel_snooze),
                    cancelPi,
                ).build(),
            )
            .build()
        nm.notify(NOTIF_SNOOZE_BASE + alarm.id.toInt(), n)
    }

    // --- Timer scheduling ---

    fun scheduleTimer(context: Context, totalMs: Long, remainMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val endWall = System.currentTimeMillis() + remainMs
        ClockPrefs.saveTimer(context, 1, totalMs, remainMs, endWall)
        val pi = timerPendingIntent(context, totalMs)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endWall, pi)
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, endWall, pi)
        }
        val svc = Intent(context, TimerService::class.java).apply {
            action = TimerService.ACTION_START
            putExtra(EXTRA_TIMER_TOTAL_MS, totalMs)
        }
        try {
            context.startForegroundService(svc)
        } catch (_: Exception) {
        }
    }

    fun pauseTimer(context: Context, totalMs: Long, remainMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        am?.cancel(timerPendingIntent(context, totalMs))
        ClockPrefs.saveTimer(context, 2, totalMs, remainMs, 0L)
        context.stopService(Intent(context, TimerService::class.java))
    }

    fun cancelTimer(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am?.cancel(timerPendingIntent(context, 0L))
        ClockPrefs.saveTimer(context, 0, 0L, 0L, 0L)
        context.stopService(Intent(context, TimerService::class.java))
        context.getSystemService(NotificationManager::class.java)?.apply {
            cancel(NOTIF_TIMER_RUNNING)
            cancel(NOTIF_TIMER_DONE)
        }
    }

    fun restoreTimerAfterBoot(context: Context) {
        val snap = ClockPrefs.loadTimer(context)
        if (snap.state != 1) return
        val remain = snap.endWallMs - System.currentTimeMillis()
        if (remain > 1_000L) {
            scheduleTimer(context, snap.totalMs, remain)
        } else {
            ClockPrefs.saveTimer(context, 0, 0L, 0L, 0L)
        }
    }

    private fun alarmPendingIntent(context: Context, alarmId: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_ALERT
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_NEXT_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun timerPendingIntent(context: Context, totalMs: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TIMER_EXPIRED
            putExtra(EXTRA_TIMER_TOTAL_MS, totalMs)
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_TIMER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildAlarmFullScreenIntent(context: Context, alarmId: Long): PendingIntent {
        val i = Intent(context, AlarmAlertActivity::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        return PendingIntent.getActivity(
            context,
            NOTIF_ALARM_RINGING,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildTimeUpFullScreenIntent(context: Context, totalMs: Long): PendingIntent {
        val i = Intent(context, TimeUpActivity::class.java).apply {
            putExtra(EXTRA_TIMER_TOTAL_MS, totalMs)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        return PendingIntent.getActivity(
            context,
            NOTIF_TIMER_DONE,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
