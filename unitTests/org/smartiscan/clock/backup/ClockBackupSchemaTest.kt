/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.clock.backup
import org.junit.Assert.*
import org.junit.Test
class ClockBackupSchemaTest {
    private val alarm = BackupRecord("id", mapOf("kind" to "alarm", "hour" to "7", "minutes" to "5", "days_of_week" to "127", "enabled" to "1", "vibrate" to "0", "follow_holiday" to "1", "label" to "醒来"))
    @Test fun identityDoesNotUseSourceId() { assertEquals("alarm:7:5:127:醒来",ClockBackupSchema.validate(alarm)); assertEquals(ClockBackupSchema.identity(alarm),ClockBackupSchema.identity(alarm.copy(uid="other"))) }
    @Test fun labelColonRemainsUnambiguous() { assertEquals("alarm:7:5:127:a:b",ClockBackupSchema.validate(alarm.copy(fields=alarm.fields+("label" to "a:b")))) }
    @Test fun validWorldZonePreserved() { val r=BackupRecord("id",mapOf("kind" to "world","city_id" to "custom","time_zone" to "Asia/Shanghai")); assertEquals("world:custom",ClockBackupSchema.validate(r)) }
    @Test fun invalidZoneRejected() { try { ClockBackupSchema.validate(BackupRecord("id",mapOf("kind" to "world","city_id" to "x","time_zone" to "not/zone"))); fail() } catch (_: java.io.IOException) { } }
    @Test fun hourRangeEnforced() { try { ClockBackupSchema.validate(alarm.copy(fields=alarm.fields+("hour" to "24"))); fail() } catch (_: java.io.IOException) { } }
    @Test fun zeroPaddedNumbersCannotCreateDuplicateIdentity() { try { ClockBackupSchema.validate(alarm.copy(fields=alarm.fields+("hour" to "07"))); fail() } catch (_: java.io.IOException) { } }
    @Test fun destinationRuntimeIsNeverAcceptedAsPreference() { assertFalse("next_fire_time" in ClockBackupSchema.alarmFields); assertFalse("skip_until" in ClockBackupSchema.alarmFields) }
}
