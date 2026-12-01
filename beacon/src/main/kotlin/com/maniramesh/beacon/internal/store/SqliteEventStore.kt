package com.maniramesh.beacon.internal.store

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.maniramesh.beacon.QueuedEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Plain SQLite rather than Room: an SDK shouldn't force an annotation processor
 * or a specific Room version on the apps that use it.
 *
 * Rows are read in insertion (rowid) order, which keeps events ordered even when
 * several share a timestamp.
 */
internal class SqliteEventStore(
    context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : EventStore {

    private val helper = object : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE (" +
                    "$COL_ID TEXT PRIMARY KEY NOT NULL, " +
                    "$COL_PAYLOAD TEXT NOT NULL, " +
                    "$COL_CREATED_AT INTEGER NOT NULL)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Only one schema version so far. Bump DB_VERSION and migrate here when it changes.
        }
    }

    override suspend fun insert(event: QueuedEvent) {
        withContext(io) {
            val values = ContentValues().apply {
                put(COL_ID, event.id)
                put(COL_PAYLOAD, event.json)
                put(COL_CREATED_AT, event.createdAt)
            }
            helper.writableDatabase.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    override suspend fun peek(limit: Int): List<QueuedEvent> = withContext(io) {
        helper.readableDatabase.query(
            TABLE,
            arrayOf(COL_ID, COL_PAYLOAD, COL_CREATED_AT),
            null,
            null,
            null,
            null,
            "rowid ASC",
            limit.toString(),
        ).use { cursor ->
            buildList(cursor.count) {
                while (cursor.moveToNext()) {
                    add(QueuedEvent(cursor.getString(0), cursor.getString(1), cursor.getLong(2)))
                }
            }
        }
    }

    override suspend fun delete(ids: List<String>) {
        if (ids.isEmpty()) return
        withContext(io) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                // SQLite caps bound parameters per statement, so delete in chunks.
                ids.chunked(MAX_ARGS).forEach { chunk ->
                    val placeholders = chunk.joinToString(",") { "?" }
                    db.delete(TABLE, "$COL_ID IN ($placeholders)", chunk.toTypedArray())
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    override suspend fun count(): Int = withContext(io) {
        DatabaseUtils.queryNumEntries(helper.readableDatabase, TABLE).toInt()
    }

    override suspend fun trimTo(maxSize: Int) {
        withContext(io) {
            helper.writableDatabase.execSQL(
                "DELETE FROM $TABLE WHERE rowid IN " +
                    "(SELECT rowid FROM $TABLE ORDER BY rowid DESC LIMIT -1 OFFSET ?)",
                arrayOf<Any>(maxSize),
            )
        }
    }

    override suspend fun clear() {
        withContext(io) {
            helper.writableDatabase.delete(TABLE, null, null)
        }
    }

    private companion object {
        const val DB_NAME = "beacon_events.db"
        const val DB_VERSION = 1
        const val TABLE = "events"
        const val COL_ID = "id"
        const val COL_PAYLOAD = "payload"
        const val COL_CREATED_AT = "created_at"
        const val MAX_ARGS = 500
    }
}
