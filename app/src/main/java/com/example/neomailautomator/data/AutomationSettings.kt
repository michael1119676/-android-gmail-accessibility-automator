package com.example.neomailautomator.data

data class AutomationSettings(
    val automationEnabled: Boolean = false,
    val neoPackageName: String = "",
    val detectionWindowSeconds: Int = 2,
    val retryCount: Int = 1,
    val returnDelayMillis: Long = 4_000L,
    val performBackBeforeReturn: Boolean = false,
    val testMode: Boolean = false,
    val cooldownSeconds: Int = 30,
    val coordinateFallbackEnabled: Boolean = false,
    val fallbackTapX: Int = 0,
    val fallbackTapY: Int = 0,
    val penRecoveryEnabled: Boolean = true,
    val penCoordinateFallbackEnabled: Boolean = true,
    val penRecoveryCooldownSeconds: Int = 60,
    val penConnectTapX: Int = 800,
    val penConnectTapY: Int = 2395,
)
