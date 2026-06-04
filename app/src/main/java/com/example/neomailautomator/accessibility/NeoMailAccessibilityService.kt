package com.example.neomailautomator.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.example.neomailautomator.automation.AutomationController
import com.example.neomailautomator.data.LogRepository
import com.example.neomailautomator.data.SettingsRepository
import com.example.neomailautomator.notification.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class NeoMailAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var logRepository: LogRepository
    private lateinit var automationController: AutomationController
    private lateinit var notificationHelper: NotificationHelper

    override fun onServiceConnected() {
        super.onServiceConnected()
        settingsRepository = SettingsRepository(this)
        logRepository = LogRepository.get(this)
        notificationHelper = NotificationHelper(this)
        notificationHelper.ensureChannel()
        automationController = AutomationController(
            service = this,
            scope = serviceScope,
            logRepository = logRepository,
            notificationHelper = notificationHelper,
        )

        serviceScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                automationController.updateSettings(settings)
            }
        }

        logRepository.info("AccessibilityService 연결됨")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!::automationController.isInitialized || event == null) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                val packageName = event.packageName?.toString()
                    ?: rootInActiveWindow?.packageName?.toString()
                val eventRoot = event.source ?: rootInActiveWindow
                runCatching {
                    automationController.onForegroundEvent(packageName, eventRoot)
                }.onFailure { throwable ->
                    logRepository.error(
                        "접근성 이벤트 처리 중 예외: ${throwable.message ?: throwable.javaClass.simpleName}",
                        throwable,
                    )
                }
            }
        }
    }

    override fun onInterrupt() {
        if (::logRepository.isInitialized) {
            logRepository.warn("AccessibilityService interrupt")
        }
    }

    override fun onDestroy() {
        if (::logRepository.isInitialized) {
            logRepository.info("AccessibilityService 종료")
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
