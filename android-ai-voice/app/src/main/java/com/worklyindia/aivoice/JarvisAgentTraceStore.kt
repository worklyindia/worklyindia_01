package com.worklyindia.aivoice

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Minimal OpenJarvis-inspired trace primitive for Android.
 *
 * Stores only execution metadata in an app-private SQLite database. It never
 * stores user prompts, action arguments, screen contents, messages, credentials,
 * model output or audio. Recording is opt-in and disabled by default.
 */
data class JarvisAgentTraceEvent(
    val traceId: String,
    val kind: String,
    val skillId: String,
    val status: String,
    val timestampMs: Long
)

fun interface JarvisAgentTraceSink {
    fun record(event: JarvisAgentTraceEvent)

    companion object {
        val NONE = JarvisAgentTraceSink { }
    }
}

class JarvisAgentTraceStore(
    context: Context,
    private val isEnabled: () -> Boolean
) : SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION),
    JarvisAgentTraceSink {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE agent_trace (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                trace_id TEXT NOT NULL,
                kind TEXT NOT NULL,
                skill_id TEXT NOT NULL,
                status TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_agent_trace_time ON agent_trace(timestamp_ms)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Versioned migrations will be added only when the schema changes.
    }

    override fun record(event: JarvisAgentTraceEvent) {
        if (!runCatching(isEnabled).getOrDefault(false)) return
        if (event.traceId.length !in 1..64 ||
            event.kind.length !in 1..40 ||
            event.skillId.length > 80 ||
            event.status.length > 40 ||
            event.timestampMs <= 0L
        ) return

        runCatching {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT INTO agent_trace(trace_id,kind,skill_id,status,timestamp_ms) VALUES(?,?,?,?,?)",
                    arrayOf(event.traceId, event.kind, event.skillId, event.status, event.timestampMs)
                )
                // Keep a strict local bound; old trace metadata is pruned first.
                db.execSQL(
                    "DELETE FROM agent_trace WHERE id NOT IN " +
                        "(SELECT id FROM agent_trace ORDER BY timestamp_ms DESC, id DESC LIMIT ?)",
                    arrayOf(MAX_EVENTS)
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun clear() {
        writableDatabase.delete("agent_trace", null, null)
    }

    fun count(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM agent_trace", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    private companion object {
        const val DATABASE_NAME = "jarvis_agent_traces.db"
        const val DATABASE_VERSION = 1
        const val MAX_EVENTS = 1_000
    }
}
