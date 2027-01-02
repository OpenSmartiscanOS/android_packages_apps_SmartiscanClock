/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.clock.backup
object ClockBackupSchema {
    val alarmFields = listOf("kind", "hour", "minutes", "days_of_week", "enabled", "vibrate", "label", "alert_uri", "follow_holiday")
    val worldFields = listOf("kind", "city_id", "time_zone", "name_en", "name_cn", "country_en", "country_cn", "sort_order")
    fun identity(r: BackupRecord) = when (r.value("kind")) {
        "alarm" -> "alarm:" + listOf("hour", "minutes", "days_of_week", "label").joinToString(":") { r.value(it) }
        "world" -> "world:" + r.value("city_id")
        else -> throw IllegalArgumentException("CLOCK_KIND")
    }
    fun validate(r: BackupRecord): String {
        ensure(r.blobs.isEmpty(), "CLOCK_BLOBS")
        when (r.value("kind")) {
            "alarm" -> {
                ensure(r.fields.keys.all { it in alarmFields }, "ALARM_FIELDS")
                r.int("hour", 0..23); r.int("minutes", 0..59); r.int("days_of_week", 0..127)
                for (k in listOf("enabled", "vibrate", "follow_holiday")) r.int(k, 0..1)
                // Canonical numeric strings keep the identity identical to destination SQLite output.
                for (k in listOf("hour", "minutes", "days_of_week")) ensure(r.number(k).toString() == r.value(k), "ALARM_NUMBER")
            }
            "world" -> {
                ensure(r.fields.keys.all { it in worldFields } && r.value("city_id").isNotBlank(), "WORLD_FIELDS")
                ensure(r.value("time_zone") in java.util.TimeZone.getAvailableIDs().toSet(), "WORLD_ZONE")
            }
            else -> throw IllegalArgumentException("CLOCK_KIND")
        }
        return identity(r)
    }
}
