/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.data

import android.content.Context
import android.database.Cursor
import android.media.AudioAttributes
import android.media.SoundPool
import android.provider.Settings
import org.smartiscan.clock.R
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.sdk.weather.WeatherContract
import java.util.Locale

data class WeatherSnapshot(
    val code: Int,
    val tempC: Int,
    val tempF: Int,
    val city: String,
    val pubTime: Long,
) {
    fun conditionText(context: Context): String = when (code) {
        0 -> context.getString(R.string.weather_sunny)
        1 -> context.getString(R.string.weather_cloudy)
        2 -> context.getString(R.string.weather_overcast)
        4, 5 -> context.getString(R.string.weather_storm)
        6 -> context.getString(R.string.weather_sleet)
        3, in 7..12, 19, in 21..25 -> context.getString(R.string.weather_rain)
        in 13..17, in 26..28 -> context.getString(R.string.weather_snow)
        18, 32, 49, 57, 58 -> context.getString(R.string.weather_fog)
        20, 29, 30, 31, in 53..56 -> context.getString(R.string.weather_haze)
        else -> ""
    }

    fun themeIconKey(isNight: Boolean): String {
        val base = when (code) {
            0 -> "sunny"
            1, 2 -> "cloudy"
            6 -> "sleet"
            3, 4, 5, in 7..12, 19, in 21..25 -> "rain"
            in 13..17, in 26..28 -> "snow"
            18, 32, 49, 57, 58, 20, 29, 30, 31, in 53..56 -> "fog"
            else -> "unknown"
        }
        return if (isNight) "app.clock.weather.${base}_night" else "app.clock.weather.$base"
    }
}

object WeatherReader {
    fun queryCurrent(context: Context): WeatherSnapshot? {
        return try {
            val c: Cursor = context.contentResolver.query(
                WeatherContract.CURRENT_URI,
                arrayOf(
                    WeatherContract.COLUMN_WEATHER_CODE,
                    WeatherContract.COLUMN_TEMP_CELSIUS,
                    WeatherContract.COLUMN_TEMP_FAHRENHEIT,
                    WeatherContract.COLUMN_CITY,
                    WeatherContract.COLUMN_PUBLISH_TIME,
                ),
                null,
                null,
                null,
            ) ?: return null
            c.use {
                if (!it.moveToFirst()) return null
                WeatherSnapshot(
                    code = it.getInt(0),
                    tempC = it.getInt(1),
                    tempF = it.getInt(2),
                    city = it.getString(3) ?: "",
                    pubTime = it.getLong(4),
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}

object ClockPrefs {
    private const val PREFS = "smartiscan_clock_prefs"
    private const val KEY_LAST_TAB = "last_tab"
    private const val KEY_STOPWATCH_GUIDE_SHOWN = "stopwatch_guide_dismissed"
    private const val KEY_STOPWATCH_STATE = "sw_state"
    private const val KEY_STOPWATCH_START_ELAPSED = "sw_start_elapsed"
    private const val KEY_STOPWATCH_ACCUM = "sw_accum_ms"
    private const val KEY_STOPWATCH_LAPS = "sw_laps"
    private const val KEY_TIMER_STATE = "tm_state"
    private const val KEY_TIMER_TOTAL_MS = "tm_total_ms"
    private const val KEY_TIMER_REMAIN_MS = "tm_remain_ms"
    private const val KEY_TIMER_END_WALL = "tm_end_wall"

    const val SETTING_SECOND_HAND_SYNC = "smartiscan_clock_second_hand"

    private fun sp(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isSecondHandSynced(context: Context): Boolean = try {
        Settings.Secure.getInt(context.contentResolver, SETTING_SECOND_HAND_SYNC, 0) != 0
    } catch (_: Exception) {
        false
    }

    fun getLastTab(context: Context): Int = sp(context).getInt(KEY_LAST_TAB, 1) // default Alarm tab
    fun setLastTab(context: Context, tab: Int) {
        sp(context).edit().putInt(KEY_LAST_TAB, tab).apply()
    }

    fun isStopwatchGuideDismissed(context: Context): Boolean =
        sp(context).getBoolean(KEY_STOPWATCH_GUIDE_SHOWN, false)

    fun setStopwatchGuideDismissed(context: Context) {
        sp(context).edit().putBoolean(KEY_STOPWATCH_GUIDE_SHOWN, true).apply()
    }

    // Stopwatch persistence: state 0=idle, 1=running, 2=paused
    fun saveStopwatch(context: Context, state: Int, startElapsed: Long, accumMs: Long, laps: List<Long>) {
        sp(context).edit()
            .putInt(KEY_STOPWATCH_STATE, state)
            .putLong(KEY_STOPWATCH_START_ELAPSED, startElapsed)
            .putLong(KEY_STOPWATCH_ACCUM, accumMs)
            .putString(KEY_STOPWATCH_LAPS, laps.joinToString(","))
            .apply()
    }

    fun loadStopwatch(context: Context): StopwatchSnapshot {
        val p = sp(context)
        val raw = p.getString(KEY_STOPWATCH_LAPS, "") ?: ""
        val laps = if (raw.isBlank()) emptyList() else raw.split(',').mapNotNull { it.toLongOrNull() }
        return StopwatchSnapshot(
            state = p.getInt(KEY_STOPWATCH_STATE, 0),
            startElapsed = p.getLong(KEY_STOPWATCH_START_ELAPSED, 0L),
            accumMs = p.getLong(KEY_STOPWATCH_ACCUM, 0L),
            laps = laps,
        )
    }

    // Timer persistence: state 0=idle, 1=running, 2=paused
    fun saveTimer(context: Context, state: Int, totalMs: Long, remainMs: Long, endWallMs: Long) {
        sp(context).edit()
            .putInt(KEY_TIMER_STATE, state)
            .putLong(KEY_TIMER_TOTAL_MS, totalMs)
            .putLong(KEY_TIMER_REMAIN_MS, remainMs)
            .putLong(KEY_TIMER_END_WALL, endWallMs)
            .apply()
    }

    fun loadTimer(context: Context): TimerSnapshot {
        val p = sp(context)
        return TimerSnapshot(
            state = p.getInt(KEY_TIMER_STATE, 0),
            totalMs = p.getLong(KEY_TIMER_TOTAL_MS, 0L),
            remainMs = p.getLong(KEY_TIMER_REMAIN_MS, 0L),
            endWallMs = p.getLong(KEY_TIMER_END_WALL, 0L),
        )
    }

    fun formatCountdownText(context: Context, targetMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diff = targetMs - nowMs
        val totalMin = diff / 60_000L
        if (totalMin <= 0L) return context.getString(R.string.left_time_lt_1min)
        val hours = (totalMin / 60L).toInt()
        val mins = (totalMin % 60L).toInt()
        return when {
            hours == 0 && mins == 1 -> context.getString(R.string.left_time_less_1hour, mins)
            hours == 0 -> context.getString(R.string.left_time_less_1hours, mins)
            mins == 0 && hours == 1 -> context.getString(R.string.left_time_1hour, hours)
            mins == 0 -> context.getString(R.string.left_time_1hours, hours)
            hours == 1 && mins == 1 -> context.getString(R.string.left_time, hours, mins)
            hours == 1 -> context.getString(R.string.left_times_mins, hours, mins)
            mins == 1 -> context.getString(R.string.left_times_hours, hours, mins)
            else -> context.getString(R.string.left_times, hours, mins)
        }
    }

    fun formatStopwatchTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val centis = (clamped % 1_000L) / 10L
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d.%02d", hours, minutes, seconds, centis)
        } else {
            String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, centis)
        }
    }

    fun formatTimerTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSec = (clamped + 999L) / 1_000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}

data class StopwatchSnapshot(
    val state: Int,
    val startElapsed: Long,
    val accumMs: Long,
    val laps: List<Long>,
)

data class TimerSnapshot(
    val state: Int,
    val totalMs: Long,
    val remainMs: Long,
    val endWallMs: Long,
)

/** Theme sound player for stopwatch clicks and timer ruler ticks. */
object ClockSounds {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private var loadedGen = -1L

    private fun ensure(context: Context) {
        val tm = ThemeManager.from(context)
        val gen = tm.current?.generation ?: 0L
        if (pool != null && loadedGen == gen) return
        pool?.release()
        ids.clear()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        val keys = arrayOf(
            "app.clock.sound.ruler_ring",
            "app.clock.sound.ruler_back",
            "app.clock.sound.stopwatch_mid",
            "app.clock.sound.stopwatch_left_right",
            "app.clock.sound.stopwatch_clear",
        )
        for (k in keys) {
            try {
                tm.openSound(k)?.use { afd ->
                    val sid = sp.load(afd, 1)
                    if (sid > 0) ids[k] = sid
                }
            } catch (_: Exception) {
            }
        }
        pool = sp
        loadedGen = gen
    }

    fun play(context: Context, key: String, volume: Float = 0.5f) {
        ensure(context)
        val sid = ids[key] ?: return
        pool?.play(sid, volume, volume, 1, 0, 1.0f)
    }
}
