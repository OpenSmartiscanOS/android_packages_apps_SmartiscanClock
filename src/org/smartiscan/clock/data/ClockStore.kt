/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.smartiscan.clock.R
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Direct-boot-safe SQLite store for alarms and world clocks.
 * Uses Device Protected Storage so alarms can be loaded and fired before first unlock.
 */
class ClockStore private constructor(private val ctx: Context) :
    SQLiteOpenHelper(ctx.createDeviceProtectedStorageContext(), DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE alarms (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                hour INTEGER NOT NULL,
                minutes INTEGER NOT NULL,
                days_of_week INTEGER NOT NULL DEFAULT 0,
                enabled INTEGER NOT NULL DEFAULT 1,
                vibrate INTEGER NOT NULL DEFAULT 1,
                label TEXT NOT NULL DEFAULT '',
                alert_uri TEXT,
                follow_holiday INTEGER NOT NULL DEFAULT 0,
                snoozed_until INTEGER NOT NULL DEFAULT 0,
                skip_until INTEGER NOT NULL DEFAULT 0,
                next_fire_time INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE world_clocks (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                city_id TEXT NOT NULL UNIQUE,
                time_zone TEXT NOT NULL,
                name_en TEXT NOT NULL,
                name_cn TEXT NOT NULL,
                country_en TEXT NOT NULL,
                country_cn TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // --- Alarms ---

    fun getAllAlarms(): List<Alarm> {
        val list = ArrayList<Alarm>()
        readableDatabase.query(
            "alarms",
            null,
            null,
            null,
            null,
            null,
            "hour ASC, minutes ASC, _id ASC",
        ).use { c ->
            while (c.moveToNext()) list.add(readAlarm(c))
        }
        return list
    }

    fun getAlarm(id: Long): Alarm? {
        readableDatabase.query("alarms", null, "_id=?", arrayOf(id.toString()), null, null, null).use { c ->
            return if (c.moveToFirst()) readAlarm(c) else null
        }
    }

    fun getAlarmCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM alarms", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun insertAlarm(alarm: Alarm): Alarm {
        val next = computeAlarmFireTime(alarm)
        val cv = toValues(alarm.copy(nextFireTime = next))
        val id = writableDatabase.insert("alarms", null, cv)
        return alarm.copy(id = id, nextFireTime = next)
    }

    fun updateAlarm(alarm: Alarm): Alarm {
        val next = computeAlarmFireTime(alarm)
        val updated = alarm.copy(nextFireTime = next)
        writableDatabase.update("alarms", toValues(updated), "_id=?", arrayOf(alarm.id.toString()))
        return updated
    }

    fun deleteAlarms(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val placeholders = ids.joinToString(",") { "?" }
        val args = ids.map { it.toString() }.toTypedArray()
        writableDatabase.delete("alarms", "_id IN ($placeholders)", args)
    }

    fun recomputeAllFireTimes(): List<Alarm> {
        val all = getAllAlarms()
        val now = System.currentTimeMillis()
        val out = ArrayList<Alarm>(all.size)
        for (a in all) {
            val cleanedSkip = if (a.skipUntil in 1..now) 0L else a.skipUntil
            val cleanedSnooze = if (a.snoozedUntil in 1..now) 0L else a.snoozedUntil
            val next = if (a.enabled) {
                if (cleanedSnooze > now) cleanedSnooze
                else HolidayCalendar.computeNextFireTime(
                    ctx, a.hour, a.minutes, a.daysOfWeek, a.followHoliday, cleanedSkip, now
                )
            } else 0L
            val na = a.copy(skipUntil = cleanedSkip, snoozedUntil = cleanedSnooze, nextFireTime = next)
            if (na != a) {
                writableDatabase.update("alarms", toValues(na), "_id=?", arrayOf(a.id.toString()))
            }
            out.add(na)
        }
        return out
    }

    private fun computeAlarmFireTime(alarm: Alarm): Long {
        if (!alarm.enabled) return 0L
        val now = System.currentTimeMillis()
        if (alarm.snoozedUntil > now) return alarm.snoozedUntil
        return HolidayCalendar.computeNextFireTime(
            ctx,
            alarm.hour,
            alarm.minutes,
            alarm.daysOfWeek,
            alarm.followHoliday,
            alarm.skipUntil,
            now,
        )
    }

    private fun readAlarm(c: Cursor): Alarm = Alarm(
        id = c.getLong(c.getColumnIndexOrThrow("_id")),
        hour = c.getInt(c.getColumnIndexOrThrow("hour")),
        minutes = c.getInt(c.getColumnIndexOrThrow("minutes")),
        daysOfWeek = c.getInt(c.getColumnIndexOrThrow("days_of_week")),
        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) != 0,
        vibrate = c.getInt(c.getColumnIndexOrThrow("vibrate")) != 0,
        label = c.getString(c.getColumnIndexOrThrow("label")) ?: "",
        alertUri = if (c.isNull(c.getColumnIndexOrThrow("alert_uri"))) null else c.getString(c.getColumnIndexOrThrow("alert_uri")),
        followHoliday = c.getInt(c.getColumnIndexOrThrow("follow_holiday")) != 0,
        snoozedUntil = c.getLong(c.getColumnIndexOrThrow("snoozed_until")),
        skipUntil = c.getLong(c.getColumnIndexOrThrow("skip_until")),
        nextFireTime = c.getLong(c.getColumnIndexOrThrow("next_fire_time")),
    )

    private fun toValues(a: Alarm): ContentValues = ContentValues().apply {
        put("hour", a.hour)
        put("minutes", a.minutes)
        put("days_of_week", a.daysOfWeek)
        put("enabled", if (a.enabled) 1 else 0)
        put("vibrate", if (a.vibrate) 1 else 0)
        put("label", a.label)
        if (a.alertUri == null) putNull("alert_uri") else put("alert_uri", a.alertUri)
        put("follow_holiday", if (a.followHoliday) 1 else 0)
        put("snoozed_until", a.snoozedUntil)
        put("skip_until", a.skipUntil)
        put("next_fire_time", a.nextFireTime)
    }

    // --- World Clocks ---

    fun getWorldClocks(): List<WorldClockEntry> {
        val list = ArrayList<WorldClockEntry>()
        readableDatabase.query("world_clocks", null, null, null, null, null, "sort_order ASC, _id ASC").use { c ->
            while (c.moveToNext()) {
                list.add(
                    WorldClockEntry(
                        id = c.getLong(c.getColumnIndexOrThrow("_id")),
                        cityId = c.getString(c.getColumnIndexOrThrow("city_id")),
                        timeZoneId = c.getString(c.getColumnIndexOrThrow("time_zone")),
                        nameEn = c.getString(c.getColumnIndexOrThrow("name_en")),
                        nameCn = c.getString(c.getColumnIndexOrThrow("name_cn")),
                        countryEn = c.getString(c.getColumnIndexOrThrow("country_en")),
                        countryCn = c.getString(c.getColumnIndexOrThrow("country_cn")),
                        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                    ),
                )
            }
        }
        return list
    }

    fun addWorldClock(city: WorldCity): Boolean {
        val existing = getWorldClocks()
        if (existing.any { it.cityId == city.id }) return true
        val maxSort = existing.maxOfOrNull { it.sortOrder } ?: -1
        val cv = ContentValues().apply {
            put("city_id", city.id)
            put("time_zone", city.timeZoneId)
            put("name_en", city.nameEn)
            put("name_cn", city.nameCn)
            put("country_en", city.countryEn)
            put("country_cn", city.countryCn)
            put("sort_order", maxSort + 1)
        }
        return writableDatabase.insertWithOnConflict("world_clocks", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun deleteWorldClocks(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val placeholders = ids.joinToString(",") { "?" }
        val args = ids.map { it.toString() }.toTypedArray()
        writableDatabase.delete("world_clocks", "_id IN ($placeholders)", args)
    }

    fun saveWorldClockOrder(ordered: List<WorldClockEntry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ordered.forEachIndexed { idx, entry ->
                val cv = ContentValues().apply { put("sort_order", idx) }
                db.update("world_clocks", cv, "_id=?", arrayOf(entry.id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val DB_NAME = "smartiscan_clock.db"
        private const val DB_VERSION = 1

        @Volatile private var instance: ClockStore? = null
        @Volatile private var cachedCities: List<WorldCity>? = null

        fun get(context: Context): ClockStore =
            instance ?: synchronized(this) {
                instance ?: ClockStore(context.applicationContext).also { instance = it }
            }

        fun loadAllCities(context: Context): List<WorldCity> {
            cachedCities?.let { return it }
            val list = ArrayList<WorldCity>(640)
            context.resources.openRawResource(R.raw.world_cities).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val p = line.split('\t')
                        if (p.size >= 8) {
                            list.add(
                                WorldCity(
                                    id = p[0],
                                    timeZoneId = p[1],
                                    nameEn = p[2],
                                    countryEn = p[3],
                                    nameCn = p[4],
                                    countryCn = p[5],
                                    sortCn = p[6],
                                    abbrCn = p[7],
                                ),
                            )
                        }
                    }
                }
            }
            cachedCities = list
            return list
        }
    }
}
