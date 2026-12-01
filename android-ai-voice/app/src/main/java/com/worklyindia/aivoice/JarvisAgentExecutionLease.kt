package com.worklyindia.aivoice

import android.content.Context
import android.provider.Settings
import java.io.RandomAccessFile
import java.util.UUID

/**
 * Process-independent execution lease for the single foreground phone agent.
 * A lease expires after the bounded task window and is invalidated across reboot.
 * It prevents a second voice/resume worker from replaying the same journal.
 */
object JarvisAgentExecutionLease {
    private const val PREFS = "jarvis_agent_execution_lease"
    private const val KEY_TOKEN = "token"
    private const val KEY_OWNER = "owner"
    private const val KEY_EXPIRES_AT = "expires_at"
    private const val KEY_BOOT_COUNT = "boot_count"
    private val lock = Any()

    class Lease internal constructor(
        private val context: Context,
        private val token: String,
        private val leaseDurationMs: Long
    ) {
        /** Extend only the lease owned by this token and only within the same boot. */
        fun renew(): Boolean = synchronized(lock) {
            withCrossProcessLock(context) {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (prefs.getString(KEY_TOKEN, null) != token ||
                    prefs.getInt(KEY_BOOT_COUNT, -1) != currentBootCount(context)
                ) return@withCrossProcessLock false
                prefs.edit()
                    .putLong(KEY_EXPIRES_AT, System.currentTimeMillis() + leaseDurationMs)
                    .commit()
            }
        }

        fun release() {
            synchronized(lock) {
                withCrossProcessLock(context) {
                    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    if (prefs.getString(KEY_TOKEN, null) == token) {
                        prefs.edit().clear().commit()
                    }
                }
            }
        }
    }

    /** Pure lease-expiry decision, also used by JVM tests. */
    internal fun isLeaseAvailable(
        existingToken: String?,
        expiresAtMs: Long,
        storedBootCount: Int,
        nowMs: Long,
        currentBootCount: Int
    ): Boolean = existingToken.isNullOrBlank() || expiresAtMs <= nowMs ||
        storedBootCount != currentBootCount

    fun acquire(
        context: Context,
        owner: String,
        leaseDurationMs: Long = 11 * 60 * 1000L
    ): Lease? {
        require(owner.isNotBlank() && owner.length <= 160)
        require(leaseDurationMs in 1_000L..15 * 60 * 1000L)
        synchronized(lock) {
            val app = context.applicationContext
            return withCrossProcessLock(app) {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val bootCount = currentBootCount(app)
                if (!isLeaseAvailable(
                        prefs.getString(KEY_TOKEN, null),
                        prefs.getLong(KEY_EXPIRES_AT, 0L),
                        prefs.getInt(KEY_BOOT_COUNT, -1),
                        now,
                        bootCount
                    )
                ) return@withCrossProcessLock null

                val token = UUID.randomUUID().toString()
                val expiresAt = now + leaseDurationMs
                val saved = prefs.edit()
                    .putString(KEY_TOKEN, token)
                    .putString(KEY_OWNER, owner.take(160))
                    .putLong(KEY_EXPIRES_AT, expiresAt)
                    .putInt(KEY_BOOT_COUNT, bootCount)
                    .commit()
                if (saved) Lease(app, token, leaseDurationMs) else null
            }
        }
    }

    /** File lock serializes lease read/modify/write across Android app processes. */
    private fun <T> withCrossProcessLock(context: Context, block: () -> T): T {
        val lockFile = java.io.File(context.filesDir, "jarvis-agent-execution.lock")
        RandomAccessFile(lockFile, "rw").use { file ->
            file.channel.lock().use { return block() }
        }
    }

    private fun currentBootCount(context: Context): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)
}
