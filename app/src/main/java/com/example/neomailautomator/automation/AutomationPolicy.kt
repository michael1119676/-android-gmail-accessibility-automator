package com.example.neomailautomator.automation

import com.example.neomailautomator.data.AutomationSettings

object AutomationPolicy {
    const val MAX_NEO_STUDIO_SESSION_MILLIS = 2 * 60 * 60 * 1_000L
    const val FOREIGN_SCREEN_RECOVERY_MILLIS = 10_000L
    const val GMAIL_DUPLICATE_SUPPRESSION_MILLIS = 2_500L
    const val COORDINATE_FALLBACK_POST_TAP_CHECK_MILLIS = 900L
    const val COORDINATE_FALLBACK_RETRY_DELAY_MILLIS = 250L
    const val BASE_COORDINATE_WIDTH = 1600f
    const val BASE_COORDINATE_HEIGHT = 2560f

    fun isNeoSessionActive(
        armed: Boolean,
        lastNeoForegroundAt: Long,
        now: Long,
    ): Boolean {
        return armed &&
            lastNeoForegroundAt > 0L &&
            now - lastNeoForegroundAt <= MAX_NEO_STUDIO_SESSION_MILLIS
    }

    fun shouldKeepNeoSessionAfterAutomation(
        armed: Boolean,
        lastNeoForegroundAt: Long,
        completedAt: Long,
    ): Boolean {
        return isNeoSessionActive(
            armed = armed,
            lastNeoForegroundAt = lastNeoForegroundAt,
            now = completedAt,
        )
    }

    fun gmailDuplicateCooldownMillis(settings: AutomationSettings): Long {
        return minOf(settings.cooldownSeconds * 1_000L, GMAIL_DUPLICATE_SUPPRESSION_MILLIS)
    }

    fun gmailWaitTimeoutMillis(settings: AutomationSettings): Long {
        val maxSeconds = if (settings.coordinateFallbackEnabled) 1 else 8
        return settings.detectionWindowSeconds.coerceIn(1, maxSeconds) * 1_000L
    }

    fun coordinateFallbackAttempts(settings: AutomationSettings): Int {
        return settings.retryCount.coerceIn(0, 3) + 1
    }

    fun scaleConfiguredCoordinate(
        x: Int,
        y: Int,
        displayWidth: Int,
        displayHeight: Int,
    ): ScaledCoordinate {
        val safeWidth = displayWidth.coerceAtLeast(1)
        val safeHeight = displayHeight.coerceAtLeast(1)
        val scaledX = x * (safeWidth / BASE_COORDINATE_WIDTH)
        val scaledY = y * (safeHeight / BASE_COORDINATE_HEIGHT)

        return ScaledCoordinate(
            x = scaledX.coerceIn(1f, (safeWidth - 1).toFloat()),
            y = scaledY.coerceIn(1f, (safeHeight - 1).toFloat()),
        )
    }
}

data class ScaledCoordinate(
    val x: Float,
    val y: Float,
)
