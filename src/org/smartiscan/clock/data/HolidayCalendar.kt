/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.data

import android.content.Context
import android.net.Uri
import java.util.Calendar
import java.util.TimeZone

/**
 * Chinese statutory holiday / make-up workday resolver (ClockSmartisan-03).
 *
 * Queries the Smartiscan Calendar holiday provider first
 * (`content://org.smartiscan.calendar.holidays/julianday/<julianDay>`), falling back to a
 * built-in 2025–2027 Chinese statutory holiday & adjusted workday table.
 */
object HolidayCalendar {
    private const val CALENDAR_HOLIDAY_AUTHORITY = "org.smartiscan.calendar.holidays"

    /** Holiday status for a calendar day. */
    enum class DayType { NORMAL, HOLIDAY, MAKEUP_WORKDAY }

    // Format: YYYYMMDD -> DayType (China State Council statutory schedules 2025-2027)
    private val STATIC_SCHEDULE: Map<Int, DayType> = buildMap {
        fun addRange(year: Int, month: Int, startDay: Int, endDay: Int, type: DayType) {
            for (d in startDay..endDay) put(year * 10000 + month * 100 + d, type)
        }
        fun addDays(type: DayType, vararg ymd: Int) {
            for (v in ymd) put(v, type)
        }

        // 2025
        addDays(DayType.HOLIDAY, 20250101)
        addRange(2025, 1, 28, 31, DayType.HOLIDAY)
        addRange(2025, 2, 1, 4, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20250126, 20250208)
        addRange(2025, 4, 4, 6, DayType.HOLIDAY)
        addRange(2025, 5, 1, 5, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20250427)
        addRange(2025, 5, 31, 31, DayType.HOLIDAY)
        addRange(2025, 6, 1, 2, DayType.HOLIDAY)
        addRange(2025, 10, 1, 8, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20250928, 20251011)

        // 2026
        addRange(2026, 1, 1, 3, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20260104)
        addRange(2026, 2, 15, 23, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20260214, 20260228)
        addRange(2026, 4, 4, 6, DayType.HOLIDAY)
        addRange(2026, 5, 1, 5, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20260509)
        addRange(2026, 6, 19, 21, DayType.HOLIDAY)
        addRange(2026, 9, 25, 27, DayType.HOLIDAY)
        addRange(2026, 10, 1, 7, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20260920, 20261010)

        // 2027, State Council General Office notice of 2026-11-05.
        addRange(2027, 1, 1, 3, DayType.HOLIDAY)
        addRange(2027, 2, 5, 13, DayType.HOLIDAY)
        addDays(DayType.MAKEUP_WORKDAY, 20270131, 20270214, 20270508, 20270926, 20271009)
        addRange(2027, 4, 3, 5, DayType.HOLIDAY)
        addRange(2027, 5, 1, 5, DayType.HOLIDAY)
        addRange(2027, 6, 9, 9, DayType.HOLIDAY)
        addRange(2027, 9, 15, 15, DayType.HOLIDAY)
        addRange(2027, 10, 1, 7, DayType.HOLIDAY)
    }

    fun getDayType(context: Context, cal: Calendar): DayType {
        queryCalendarProvider(context, cal)?.let { return it }
        val ymd = cal.get(Calendar.YEAR) * 10000 +
            (cal.get(Calendar.MONTH) + 1) * 100 +
            cal.get(Calendar.DAY_OF_MONTH)
        return STATIC_SCHEDULE[ymd] ?: DayType.NORMAL
    }

    /**
     * Checks whether an alarm with [daysOfWeek] and [followHoliday]=true should fire on [cal].
     * - Statutory holiday -> skip (do not ring)
     * - Adjusted make-up workday -> ring if any weekday (Mon..Fri) is selected
     * - Regular day -> follow [daysOfWeek] bitmask
     */
    fun shouldFireOnDay(context: Context, cal: Calendar, daysOfWeek: Int, followHoliday: Boolean): Boolean {
        val mon0 = Alarm.calendarDayToMon0(cal.get(Calendar.DAY_OF_WEEK))
        val regularMatch = (daysOfWeek and (1 shl mon0)) != 0
        if (!followHoliday || daysOfWeek == 0) return regularMatch
        return when (getDayType(context, cal)) {
            DayType.HOLIDAY -> false
            DayType.MAKEUP_WORKDAY -> (daysOfWeek and Alarm.MASK_WEEKDAYS) != 0
            DayType.NORMAL -> regularMatch
        }
    }

    private fun queryCalendarProvider(context: Context, cal: Calendar): DayType? {
        return try {
            val julianDay = toJulianDay(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
            val uri = Uri.parse("content://$CALENDAR_HOLIDAY_AUTHORITY/julianday/$julianDay")
            context.contentResolver.query(
                uri,
                arrayOf("isHoliday", "holidayType"),
                null,
                null,
                null,
            )?.use { c ->
                if (!c.moveToFirst()) return null
                val isHoliday = c.getInt(0)
                val holidayType = c.getInt(1)
                when {
                    isHoliday == 1 && holidayType == 1 -> DayType.HOLIDAY
                    isHoliday == 1 && holidayType == 2 -> DayType.MAKEUP_WORKDAY
                    isHoliday == 0 && holidayType == 0 -> DayType.NORMAL
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun toJulianDay(year: Int, month: Int, day: Int): Int {
        val a = (14 - month) / 12
        val y = year + 4800 - a
        val m = month + 12 * a - 3
        return day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    }

    /** Compute the next fire timestamp (millis) for [alarm] after [nowMs]. */
    fun computeNextFireTime(
        context: Context,
        hour: Int,
        minutes: Int,
        daysOfWeek: Int,
        followHoliday: Boolean,
        skipUntil: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        val baseNow = maxOf(nowMs, skipUntil)
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = baseNow
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minutes)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= baseNow) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        if (daysOfWeek == 0) {
            return cal.timeInMillis
        }
        for (offset in 0 until 366) {
            if (shouldFireOnDay(context, cal, daysOfWeek, followHoliday)) {
                return cal.timeInMillis
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }
}
