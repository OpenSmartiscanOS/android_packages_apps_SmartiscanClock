/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.clock.backup
import android.content.*
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.media.RingtoneManager
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.alarm.AlarmScheduler
import java.util.UUID
/** A11 Clock settings backup, with destination scheduling and no exported DB file. */
class ClockBackupProvider : ContentProvider() {
    private val ctx get() = requireNotNull(context)
    private val io by lazy { BackupIo(ctx) }
    private val store get() = ClockStore.get(ctx)
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        io.enforce()
        return when (method) {
            "estimate_v1" -> {
                var count = 0L; var size = 0L
                records { count++; size += it.bytes().size + 1 }
                Bundle().apply { putLong("count", count); putLong("bytes", size) }
            }
            "contains_v1" -> Bundle().apply { putBoolean("exists", contains(requireNotNull(arg))) }
            "import_v1" -> io.import(extras) { input ->
                val r = BackupWire.read(input) { _, _, _ -> throw IllegalArgumentException("CLOCK_BLOBS") }
                val identity = ClockBackupSchema.validate(r)
                require(identity == arg) { "RECORD_IDENTITY" }
                val db = store.writableDatabase
                var result = "unchanged"
                db.beginTransaction()
                var transactionReady = false
                try {
                    if (!contains(identity)) {
                        val f = r.fields
                        val values = ContentValues()
                        val table: String
                        if (r.value("kind") == "alarm") {
                            table = "alarms"
                            for (k in ClockBackupSchema.alarmFields) if (k != "kind") values.put(k, f[k].orEmpty())
                            values.put("alert_uri", localAlert(r.value("alert_uri")))
                        } else {
                            table = "world_clocks"
                            for (k in ClockBackupSchema.worldFields) if (k !in setOf("kind", "sort_order")) values.put(k, f[k].orEmpty())
                            val last = db.rawQuery("SELECT COALESCE(MAX(sort_order),-1) FROM world_clocks", null).use { it.moveToFirst(); it.getLong(0) }
                            values.put("sort_order", last + 1)
                        }
                        check(!Thread.currentThread().isInterrupted) { "BACKUP_TIMEOUT" }
                        db.insertOrThrow(table, null, values)
                        result = "inserted"
                    }
                    // Recompute future times using this device's timezone/holiday service, even on retry.
                    AlarmScheduler.scheduleNextAlarm(ctx)
                    db.setTransactionSuccessful()
                    transactionReady = true
                } finally {
                    try { db.endTransaction() }
                    catch (failure: RuntimeException) {
                        runCatching { AlarmScheduler.scheduleNextAlarm(ctx) }
                        throw failure
                    }
                    if (!transactionReady) runCatching { AlarmScheduler.scheduleNextAlarm(ctx) }
                }
                Bundle().apply { putString("result", result) }
            }
            else -> throw IllegalArgumentException("BACKUP_METHOD")
        }
    }
    private fun localAlert(value: String): String {
        if (value.isEmpty()) return value // Explicit silence is a preference, not an unreadable URI.
        if (value.isNotEmpty()) runCatching {
            val uri = Uri.parse(value)
            if (uri.scheme == "content" || uri.scheme == "android.resource")
                ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { return value }
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM).toString()
    }
    private fun contains(identity: String): Boolean {
        val table: String
        val where: String
        val args: Array<String>
        if (identity.startsWith("world:")) {
            table = "world_clocks"; where = "city_id=?"; args = arrayOf(identity.removePrefix("world:"))
        } else {
            val parts = identity.split(':', limit = 5)
            require(parts.size == 5 && parts[0] == "alarm") { "CLOCK_IDENTITY" }
            table = "alarms"; where = "hour=? AND minutes=? AND days_of_week=? AND label=?"
            args = parts.drop(1).toTypedArray()
        }
        return store.readableDatabase.query(table, arrayOf("_id"), where, args, null, null, null, "1").use { it.moveToFirst() }
    }
    private fun records(accept: (BackupRecord) -> Unit) {
        for ((table, fields) in listOf("alarms" to ClockBackupSchema.alarmFields, "world_clocks" to ClockBackupSchema.worldFields)) {
            val kind = if (table == "alarms") "alarm" else "world"
            store.readableDatabase.query(table, fields.filter { it != "kind" }.toTypedArray(), null, null, null, null, "_id ASC").use { c ->
                while (c.moveToNext()) {
                    val values = linkedMapOf("kind" to kind)
                    for (i in 0 until c.columnCount) values[c.getColumnName(i)] = if (c.isNull(i)) { if (c.getColumnName(i) == "alert_uri") RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM).toString() else "" } else c.getString(i)
                    val draft = BackupRecord("clock", values)
                    val uid = UUID.nameUUIDFromBytes(ClockBackupSchema.identity(draft).toByteArray(Charsets.UTF_8)).toString()
                    accept(draft.copy(uid = uid))
                }
            }
        }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        io.enforce()
        require(uri.authority == "org.smartiscan.clock.backup" && uri.path == "/v1/records" && mode == "r")
        return io.pipe { out -> records { r -> out.write(r.bytes()); out.write(10) } }
    }
    override fun getType(uri: Uri): String { io.enforce(); return "application/x-ndjson" }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? { io.enforce(); throw UnsupportedOperationException() }
    override fun insert(uri: Uri, values: ContentValues?): Uri? { io.enforce(); throw UnsupportedOperationException() }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int { io.enforce(); throw UnsupportedOperationException() }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int { io.enforce(); throw UnsupportedOperationException() }
}
