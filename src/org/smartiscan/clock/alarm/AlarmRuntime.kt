/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.alarm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import org.smartiscan.clock.AlarmAlertActivity
import org.smartiscan.clock.ClockActivity
import org.smartiscan.clock.R
import org.smartiscan.clock.TimeUpActivity
import org.smartiscan.clock.data.Alarm
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.sdk.theme.ThemeManager
import kotlin.random.Random

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmScheduler.ACTION_ALARM_ALERT -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                if (alarmId <= 0L) return
                val svc = Intent(context, AlarmKlaxonService::class.java).apply {
                    action = AlarmKlaxonService.ACTION_START_ALARM
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                }
                context.startForegroundService(svc)
                try {
                    context.startActivity(
                        Intent(context, AlarmAlertActivity::class.java).apply {
                            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
                        },
                    )
                } catch (_: Exception) {
                }
            }
            AlarmScheduler.ACTION_ALARM_DISMISS -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                if (alarmId > 0L) AlarmScheduler.dismissAlarm(context, alarmId)
                else context.stopService(Intent(context, AlarmKlaxonService::class.java))
            }
            AlarmScheduler.ACTION_ALARM_SNOOZE -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                if (alarmId > 0L) AlarmScheduler.snoozeAlarm(context, alarmId)
            }
            AlarmScheduler.ACTION_ALARM_CANCEL_SNOOZE -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                if (alarmId > 0L) AlarmScheduler.cancelSnooze(context, alarmId)
            }
            AlarmScheduler.ACTION_TIMER_EXPIRED -> {
                val totalMs = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_TOTAL_MS, 60_000L)
                ClockPrefs.saveTimer(context, 0, 0L, 0L, 0L)
                context.stopService(Intent(context, TimerService::class.java))
                val svc = Intent(context, AlarmKlaxonService::class.java).apply {
                    action = AlarmKlaxonService.ACTION_START_TIMER
                    putExtra(AlarmScheduler.EXTRA_TIMER_TOTAL_MS, totalMs)
                }
                context.startForegroundService(svc)
                try {
                    context.startActivity(
                        Intent(context, TimeUpActivity::class.java).apply {
                            putExtra(AlarmScheduler.EXTRA_TIMER_TOTAL_MS, totalMs)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
                        },
                    )
                } catch (_: Exception) {
                }
            }
            AlarmScheduler.ACTION_TIMER_STOP -> {
                context.stopService(Intent(context, AlarmKlaxonService::class.java))
                context.getSystemService(NotificationManager::class.java)?.cancel(AlarmScheduler.NOTIF_TIMER_DONE)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmScheduler.ensureChannels(context)
        AlarmScheduler.scheduleNextAlarm(context)
        AlarmScheduler.restoreTimerAfterBoot(context)
    }
}

/** Foreground service playing alarm / timer ringtone and vibration with auto-silence timeout. */
class AlarmKlaxonService : Service() {
    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var currentAlarmId: Long = -1L
    private val main = Handler(Looper.getMainLooper())
    private val timeoutRunnable = Runnable {
        if (currentAlarmId > 0L) {
            AlarmScheduler.dismissAlarm(this, currentAlarmId)
        } else {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AlarmScheduler.ensureChannels(this)
        acquireWakeLock()
        when (intent?.action) {
            ACTION_START_ALARM -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                currentAlarmId = id
                val alarm = ClockStore.get(this).getAlarm(id)
                val notif = buildAlarmNotification(id, alarm)
                startForeground(
                    AlarmScheduler.NOTIF_ALARM_RINGING,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
                startAlarmAudio(alarm)
                main.removeCallbacks(timeoutRunnable)
                main.postDelayed(timeoutRunnable, Alarm.DEFAULT_TIMEOUT_MINUTES * 60_000L)
            }
            ACTION_START_TIMER -> {
                currentAlarmId = -1L
                val totalMs = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_TOTAL_MS, 60_000L)
                val notif = buildTimerDoneNotification(totalMs)
                startForeground(
                    AlarmScheduler.NOTIF_TIMER_DONE,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
                startTimerAudio()
                main.removeCallbacks(timeoutRunnable)
                main.postDelayed(timeoutRunnable, 5 * 60_000L)
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        stopAudioAndVibrate()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun buildAlarmNotification(alarmId: Long, alarm: Alarm?): Notification {
        val fsIntent = AlarmScheduler.buildAlarmFullScreenIntent(this, alarmId)
        val snoozePi = PendingIntent.getBroadcast(
            this,
            301,
            Intent(this, AlarmReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_ALARM_SNOOZE
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPi = PendingIntent.getBroadcast(
            this,
            302,
            Intent(this, AlarmReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_ALARM_DISMISS
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val timeText = alarm?.let {
            val (t, ap) = it.formatTimeParts(this)
            if (ap.isEmpty()) t else "$t $ap"
        } ?: getString(R.string.alarm_default_label)
        return Notification.Builder(this, AlarmScheduler.CHANNEL_ALARM_ALERT)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(alarm?.displayLabel(this) ?: getString(R.string.alarm_default_label))
            .setContentText(timeText)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fsIntent, true)
            .addAction(Notification.Action.Builder(null, getString(R.string.alarm_alert_snooze), snoozePi).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.alarm_alert_dismiss), dismissPi).build())
            .build()
    }

    private fun buildTimerDoneNotification(totalMs: Long): Notification {
        val fsIntent = AlarmScheduler.buildTimeUpFullScreenIntent(this, totalMs)
        val stopPi = PendingIntent.getBroadcast(
            this,
            303,
            Intent(this, AlarmReceiver::class.java).apply { action = AlarmScheduler.ACTION_TIMER_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, AlarmScheduler.CHANNEL_TIMER_DONE)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.timer_running_title))
            .setContentText(formatTimeUpMessage(this, totalMs))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fsIntent, true)
            .addAction(Notification.Action.Builder(null, getString(R.string.ok), stopPi).build())
            .build()
    }

    private fun startAlarmAudio(alarm: Alarm?) {
        stopAudioAndVibrate()
        val uri = resolvePlayableAlarmUri(alarm)
        if (uri != null) {
            playUriLooping(uri)
        }
        if (alarm == null || alarm.vibrate) {
            startVibration()
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvePlayableAlarmUri(alarm: Alarm?): Uri? {
        if (alarm == null) return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val raw = alarm.alertUri
        if (raw == "") return null // silent
        if (raw != null && raw.startsWith("playlist:")) {
            val pid = raw.removePrefix("playlist:").toLongOrNull()
            if (pid != null) {
                pickRandomPlaylistTrack(pid)?.let { return it }
            }
            return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        }
        return alarm.resolvedRingtoneUri()
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    }

    @Suppress("DEPRECATION")
    private fun pickRandomPlaylistTrack(playlistId: Long): Uri? {
        return try {
            val uri = MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId)
            val ids = ArrayList<Long>()
            contentResolver.query(uri, arrayOf(MediaStore.Audio.Playlists.Members.AUDIO_ID), null, null, null)?.use { c ->
                while (c.moveToNext()) ids.add(c.getLong(0))
            }
            if (ids.isEmpty()) null
            else Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ids[Random.nextInt(ids.size)].toString())
        } catch (_: Exception) {
            null
        }
    }

    private fun startTimerAudio() {
        stopAudioAndVibrate()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        requestAudioFocus(attrs)
        var started = false
        try {
            ThemeManager.from(this).openSound("app.clock.sound.timer_end")?.use { afd ->
                val mp = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = mp
                started = true
            }
        } catch (_: Exception) {
        }
        if (!started) {
            val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (fallback != null) playUriLooping(fallback)
        }
        startVibration()
    }

    private fun playUriLooping(uri: Uri) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        requestAudioFocus(attrs)
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@AlarmKlaxonService, uri)
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = mp
        } catch (_: Exception) {
            val def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            if (def != null && def != uri) {
                try {
                    val mp = MediaPlayer().apply {
                        setAudioAttributes(attrs)
                        setDataSource(this@AlarmKlaxonService, def)
                        isLooping = true
                        prepare()
                        start()
                    }
                    mediaPlayer = mp
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun requestAudioFocus(attrs: AudioAttributes) {
        val am = getSystemService(AudioManager::class.java) ?: return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .build()
        focusRequest = req
        am.requestAudioFocus(req)
    }

    private fun startVibration() {
        val vib = getSystemService(Vibrator::class.java) ?: return
        if (!vib.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(longArrayOf(500L, 500L), 0)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        @Suppress("DEPRECATION")
        vib.vibrate(effect, attrs)
    }

    private fun stopAudioAndVibrate() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        focusRequest?.let { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        focusRequest = null
        getSystemService(Vibrator::class.java)?.cancel()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartiscanClock:Klaxon").apply {
            acquire(Alarm.DEFAULT_TIMEOUT_MINUTES * 60_000L + 30_000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START_ALARM = "start_alarm"
        const val ACTION_START_TIMER = "start_timer"

        fun formatTimeUpMessage(context: Context, totalMs: Long): String {
            val totalSec = ((totalMs + 500L) / 1_000L).coerceAtLeast(1L)
            val mins = (totalSec / 60L).toInt()
            val secs = (totalSec % 60L).toInt()
            return when {
                mins > 0 && secs > 0 -> context.getString(R.string.timer_finished_min_sec, mins, secs)
                mins > 0 -> context.getString(R.string.timer_finished_min, mins)
                else -> context.getString(R.string.timer_finished_sec, secs)
            }
        }
    }
}

/** Lightweight foreground notification service while a countdown timer is running. */
class TimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val snap = ClockPrefs.loadTimer(this@TimerService)
            if (snap.state != 1) {
                stopSelf()
                return
            }
            val remain = snap.endWallMs - System.currentTimeMillis()
            if (remain <= 0L) {
                stopSelf()
                return
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(AlarmScheduler.NOTIF_TIMER_RUNNING, buildNotification(remain))
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AlarmScheduler.ensureChannels(this)
        val snap = ClockPrefs.loadTimer(this)
        val remain = (snap.endWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
        startForeground(
            AlarmScheduler.NOTIF_TIMER_RUNNING,
            buildNotification(remain),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000L)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun buildNotification(remainMs: Long): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            401,
            Intent(this, ClockActivity::class.java).apply {
                putExtra(ClockActivity.EXTRA_TAB, ClockActivity.TAB_TIMER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, AlarmScheduler.CHANNEL_TIMER_RUNNING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.timer_running_title))
            .setContentText(getString(R.string.timer_running_text, ClockPrefs.formatTimerTime(remainMs)))
            .setContentIntent(openPi)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "start_timer_notif"
    }
}
