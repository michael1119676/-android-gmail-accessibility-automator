package com.example.neomailautomator.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.neomailautomator.automation.AutomationSelfTest
import com.example.neomailautomator.data.LogRepository
import com.example.neomailautomator.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DebugSelfTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_SELF_TEST -> runSelfTest(context)
            ACTION_SET_AUTOMATION -> setAutomation(context, intent.getBooleanExtra(EXTRA_ENABLED, true))
            ACTION_SET_TEST_MODE -> setTestMode(context, intent.getBooleanExtra(EXTRA_ENABLED, true))
        }
    }

    private fun runSelfTest(context: Context) {
        val logRepository = LogRepository.get(context)
        val results = AutomationSelfTest.run()
        val failures = results.filterNot { it.passed }

        logRepository.info("DEBUG self-test 시작: ${results.size}개")
        results.forEach { result ->
            val prefix = if (result.passed) "PASS" else "FAIL"
            val message = "DEBUG self-test $prefix: ${result.name} (${result.detail})"
            if (result.passed) {
                logRepository.info(message)
            } else {
                logRepository.error(message)
            }
        }

        if (failures.isEmpty()) {
            logRepository.info("DEBUG self-test 완료: PASS ${results.size}/${results.size}")
        } else {
            logRepository.error("DEBUG self-test 완료: FAIL ${failures.size}/${results.size}")
        }
    }

    private fun setAutomation(context: Context, enabled: Boolean) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SettingsRepository(context).setAutomationEnabled(enabled)
                LogRepository.get(context).info("DEBUG command: 자동화 ${if (enabled) "ON" else "OFF"}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun setTestMode(context: Context, enabled: Boolean) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SettingsRepository(context).setTestMode(enabled)
                LogRepository.get(context).info("DEBUG command: 테스트 모드 ${if (enabled) "ON" else "OFF"}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val ACTION_SELF_TEST = "com.example.neomailautomator.DEBUG_SELF_TEST"
        private const val ACTION_SET_AUTOMATION = "com.example.neomailautomator.DEBUG_SET_AUTOMATION"
        private const val ACTION_SET_TEST_MODE = "com.example.neomailautomator.DEBUG_SET_TEST_MODE"
        private const val EXTRA_ENABLED = "enabled"
    }
}
