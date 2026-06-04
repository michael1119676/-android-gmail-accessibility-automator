package com.example.neomailautomator.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(
    val timestampMillis: Long,
    val level: String,
    val message: String,
) {
    fun displayText(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMillis))
        return "$time [$level] $message"
    }
}

class LogRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val _logs = MutableStateFlow(loadLogs())

    val logs: StateFlow<List<LogEntry>> = _logs

    fun info(message: String) {
        append("INFO", message)
        Log.i(TAG, message)
    }

    fun warn(message: String) {
        append("WARN", message)
        Log.w(TAG, message)
    }

    fun error(message: String, throwable: Throwable? = null) {
        append("ERROR", message)
        Log.e(TAG, message, throwable)
    }

    private fun append(level: String, message: String) {
        val cleanMessage = message.replace('\n', ' ').take(700)
        val updated = (listOf(LogEntry(System.currentTimeMillis(), level, cleanMessage)) + _logs.value)
            .take(MAX_LOGS)
        _logs.value = updated
        prefs.edit().putString(KEY_LOGS, serialize(updated)).apply()
    }

    private fun loadLogs(): List<LogEntry> {
        val stored = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return stored.lineSequence()
            .mapNotNull(::deserializeLine)
            .take(MAX_LOGS)
            .toList()
    }

    private fun serialize(entries: List<LogEntry>): String {
        return entries.joinToString("\n") { entry ->
            "${entry.timestampMillis}|${entry.level}|${entry.message.replace("|", "/")}"
        }
    }

    private fun deserializeLine(line: String): LogEntry? {
        val parts = line.split("|", limit = 3)
        if (parts.size != 3) return null
        val timestamp = parts[0].toLongOrNull() ?: return null
        return LogEntry(timestamp, parts[1], parts[2])
    }

    companion object {
        private const val PREF_NAME = "automation_logs"
        private const val KEY_LOGS = "recent_logs"
        private const val MAX_LOGS = 50
        private const val TAG = "NeoMailAutomator"

        @Volatile
        private var instance: LogRepository? = null

        fun get(context: Context): LogRepository {
            return instance ?: synchronized(this) {
                instance ?: LogRepository(context).also { instance = it }
            }
        }
    }
}
