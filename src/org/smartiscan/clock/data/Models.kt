/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.data

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateFormat
import org.smartiscan.clock.R
import java.util.Calendar
import java.util.Locale

data class Alarm(
    val id: Long = -1L,
    val hour: Int = 7,
    val minutes: Int = 0,
    /** Bitmask: bit 0 = Mon, bit 1 = Tue, ..., bit 6 = Sun (0 = one-shot). */
    val daysOfWeek: Int = 0,
    val enabled: Boolean = true,
    val vibrate: Boolean = true,
    val label: String = "",
    /** null = default alarm ringtone; "" = silent; otherwise content/file URI or "playlist:<id>". */
    val alertUri: String? = null,
    val followHoliday: Boolean = false,
    val snoozedUntil: Long = 0L,
    /** If > 0, skip the next occurrence on or before this timestamp (turn off once). */
    val skipUntil: Long = 0L,
    val nextFireTime: Long = 0L,
) {
    val isRepeating: Boolean get() = daysOfWeek != 0

    fun isDaySelected(dayIndexMon0: Int): Boolean = (daysOfWeek and (1 shl dayIndexMon0)) != 0

    fun isSnoozed(nowMs: Long = System.currentTimeMillis()): Boolean = snoozedUntil > nowMs

    fun displayLabel(context: Context): String =
        label.ifBlank { context.getString(R.string.alarm_default_label) }

    fun formatTimeParts(context: Context): Pair<String, String> {
        val is24 = DateFormat.is24HourFormat(context)
        if (is24) {
            return String.format(Locale.US, "%02d:%02d", hour, minutes) to ""
        }
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val amPm = if (hour < 12) "AM" else "PM"
        return String.format(Locale.US, "%d:%02d", h12, minutes) to amPm
    }

    fun formatRepeat(context: Context): String {
        if (daysOfWeek == 0) return context.getString(R.string.alarm_never)
        if (followHoliday && daysOfWeek == MASK_WEEKDAYS) {
            return context.getString(R.string.alarm_workdays_holiday)
        }
        if (daysOfWeek == MASK_EVERYDAY) return context.getString(R.string.alarm_everyday)
        if (daysOfWeek == MASK_WEEKDAYS) return context.getString(R.string.alarm_weekdays)
        if (daysOfWeek == MASK_WEEKENDS) return context.getString(R.string.alarm_weekends)
        val names = intArrayOf(
            R.string.day_mon_short,
            R.string.day_tue_short,
            R.string.day_wed_short,
            R.string.day_thu_short,
            R.string.day_fri_short,
            R.string.day_sat_short,
            R.string.day_sun_short,
        )
        val picked = ArrayList<String>(7)
        for (i in 0 until 7) {
            if (isDaySelected(i)) picked.add(context.getString(names[i]))
        }
        return picked.joinToString(" ")
    }

    fun resolvedRingtoneUri(): Uri? = when {
        alertUri == null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        alertUri.isEmpty() -> null
        else -> Uri.parse(alertUri)
    }

    companion object {
        const val MASK_WEEKDAYS = 0x1F // Mon..Fri
        const val MASK_WEEKENDS = 0x60 // Sat..Sun
        const val MASK_EVERYDAY = 0x7F
        const val MAX_ALARMS = 36
        const val DEFAULT_SNOOZE_MINUTES = 9
        const val DEFAULT_TIMEOUT_MINUTES = 10

        fun calendarDayToMon0(calDayOfWeek: Int): Int = when (calDayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
    }
}

data class WorldClockEntry(
    val id: Long = -1L,
    val cityId: String,
    val timeZoneId: String,
    val nameEn: String,
    val nameCn: String,
    val countryEn: String,
    val countryCn: String,
    val sortOrder: Int = 0,
) {
    fun displayName(): String =
        if (Locale.getDefault().language == "zh" && nameCn.isNotBlank()) nameCn else nameEn

    fun displayCountry(): String =
        if (Locale.getDefault().language == "zh" && countryCn.isNotBlank()) countryCn else countryEn

    companion object {
        const val MAX_CITIES = 20
    }
}

data class WorldCity(
    val id: String,
    val timeZoneId: String,
    val nameEn: String,
    val countryEn: String,
    val nameCn: String,
    val countryCn: String,
    val sortCn: String,
    val abbrCn: String,
) {
    fun isZh(): Boolean = Locale.getDefault().language == "zh"

    fun displayName(): String = if (isZh() && nameCn.isNotBlank()) nameCn else nameEn

    fun displayCountry(): String = if (isZh() && countryCn.isNotBlank()) countryCn else countryEn

    fun displayFull(): String {
        val c = displayCountry()
        return if (c.isBlank()) displayName() else if (isZh()) "${displayName()}，$c" else "${displayName()}, $c"
    }

    fun sortKey(): String = (if (isZh() && sortCn.isNotBlank()) sortCn else nameEn).lowercase(Locale.US)

    fun sectionLetter(): Char {
        val k = sortKey()
        val ch = k.firstOrNull { it in 'a'..'z' } ?: return '#'
        return ch.uppercaseChar()
    }
}
