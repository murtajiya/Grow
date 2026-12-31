package com.example.data.repository

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SyncDiagnosticsSnapshot(
    val lastPushText: String = "—",
    val lastPullText: String = "—",
    val screenerCount: Int = 0,
    val localScreenerCount: Int = 0,
    val cloudScreenerCount: Int = -1,
    val mqActiveCount: Int = 0
) {
    fun formatCompactLine(): String {
        val cloudLabel = if (cloudScreenerCount >= 0) cloudScreenerCount.toString() else "—"
        val localLabel = if (localScreenerCount > 0 || cloudScreenerCount >= 0) localScreenerCount else screenerCount
        return "Local: $localLabel • Cloud: $cloudLabel • Push: $lastPushText • Pull: $lastPullText • MQ: $mqActiveCount"
    }
}

/**
 * Lightweight in-memory diagnostics store for Firestore cross-device sync debugging.
 * Logs every push/pull under logcat tag [TAG] and feeds a single compact status line
 * in Settings → Cloud Sync.
 */
object SyncDiagnosticsStore {
    const val TAG = "GROW_SYNC"

    private val _snapshot = MutableStateFlow(SyncDiagnosticsSnapshot())
    val snapshot: StateFlow<SyncDiagnosticsSnapshot> = _snapshot.asStateFlow()

    private fun formatClock(millis: Long = System.currentTimeMillis()): String {
        return try {
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            fmt.format(Date(millis))
        } catch (_: Exception) {
            millis.toString()
        }
    }

    fun updateCounts(
        screenerCount: Int? = null,
        mqActiveCount: Int? = null,
        localScreenerCount: Int? = null,
        cloudScreenerCount: Int? = null
    ) {
        _snapshot.update { cur ->
            cur.copy(
                screenerCount = screenerCount ?: cur.screenerCount,
                localScreenerCount = localScreenerCount ?: screenerCount ?: cur.localScreenerCount,
                cloudScreenerCount = cloudScreenerCount ?: cur.cloudScreenerCount,
                mqActiveCount = mqActiveCount ?: cur.mqActiveCount
            )
        }
    }

    fun logPushOk(
        uid: String,
        path: String,
        screenerId: String,
        conditionCount: Int,
        updatedAt: Long,
        mqActiveCount: Int? = null
    ) {
        val time = formatClock()
        Log.d(
            TAG,
            "PUSH_OK uid=$uid path=$path screenerId=$screenerId conditionCount=$conditionCount updatedAt=$updatedAt"
        )
        _snapshot.update { cur ->
            cur.copy(
                lastPushText = "$time OK",
                mqActiveCount = mqActiveCount ?: cur.mqActiveCount
            )
        }
    }

    fun logPushFail(
        uid: String,
        path: String,
        screenerId: String,
        conditionCount: Int,
        updatedAt: Long,
        error: Throwable?
    ) {
        val time = formatClock()
        val msg = error?.message?.takeIf { it.isNotBlank() } ?: error?.javaClass?.simpleName ?: "unknown error"
        Log.e(
            TAG,
            "PUSH_FAIL: $msg uid=$uid path=$path screenerId=$screenerId conditionCount=$conditionCount updatedAt=$updatedAt",
            error
        )
        _snapshot.update { cur ->
            cur.copy(lastPushText = "$time FAIL")
        }
    }

    fun logPushSkip(
        uid: String,
        path: String,
        screenerId: String,
        reason: String
    ) {
        Log.w(TAG, "PUSH_SKIP reason=$reason uid=$uid path=$path screenerId=$screenerId")
    }

    fun logPullOk(
        path: String,
        docCount: Int,
        remoteUpdatedAt: Long,
        localUpdatedAt: Long,
        action: String,
        screenerCount: Int? = null,
        mqActiveCount: Int? = null
    ) {
        val time = formatClock()
        Log.d(
            TAG,
            "PULL_OK path=$path docCount=$docCount remote.updatedAt=$remoteUpdatedAt local.updatedAt=$localUpdatedAt action=$action"
        )
        _snapshot.update { cur ->
            cur.copy(
                lastPullText = "$time OK",
                screenerCount = screenerCount ?: cur.screenerCount,
                mqActiveCount = mqActiveCount ?: cur.mqActiveCount
            )
        }
    }

    fun logPullFail(path: String, error: Throwable?) {
        val time = formatClock()
        val msg = error?.message?.takeIf { it.isNotBlank() } ?: error?.javaClass?.simpleName ?: "unknown error"
        Log.e(TAG, "PULL_FAIL: $msg path=$path", error)
        _snapshot.update { cur ->
            cur.copy(lastPullText = "$time FAIL")
        }
    }

    fun logWarn(message: String, error: Throwable? = null) {
        if (error != null) {
            Log.w(TAG, message, error)
        } else {
            Log.w(TAG, message)
        }
    }
}
