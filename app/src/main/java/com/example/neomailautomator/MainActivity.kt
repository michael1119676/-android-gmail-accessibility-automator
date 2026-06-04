package com.example.neomailautomator

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.example.neomailautomator.accessibility.NeoMailAccessibilityService
import com.example.neomailautomator.data.AutomationSettings
import com.example.neomailautomator.data.LogRepository
import com.example.neomailautomator.data.SettingsRepository
import com.example.neomailautomator.notification.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var logRepository: LogRepository

    private lateinit var automationSwitch: Switch
    private lateinit var testModeSwitch: Switch
    private lateinit var backBeforeReturnSwitch: Switch
    private lateinit var coordinateFallbackSwitch: Switch
    private lateinit var penRecoverySwitch: Switch
    private lateinit var penCoordinateFallbackSwitch: Switch
    private lateinit var neoPackageInput: EditText
    private lateinit var detectionWindowInput: EditText
    private lateinit var retryCountInput: EditText
    private lateinit var returnDelayInput: EditText
    private lateinit var cooldownInput: EditText
    private lateinit var fallbackTapXInput: EditText
    private lateinit var fallbackTapYInput: EditText
    private lateinit var penRecoveryCooldownInput: EditText
    private lateinit var penConnectTapXInput: EditText
    private lateinit var penConnectTapYInput: EditText
    private lateinit var logsText: TextView
    private lateinit var serviceStatusText: TextView

    private var applyingSettings = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsRepository = SettingsRepository(this)
        logRepository = LogRepository.get(this)
        NotificationHelper(this).ensureChannel()
        requestNotificationPermissionIfNeeded()

        setContentView(buildContentView())
        bindEvents()

        activityScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                renderSettings(settings)
            }
        }
        activityScope.launch {
            logRepository.logs.collect { entries ->
                logsText.text = entries.joinToString("\n") { it.displayText() }
                    .ifBlank { "아직 로그가 없습니다." }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
    }

    override fun onDestroy() {
        activityScope.cancel()
        super.onDestroy()
    }

    private fun buildContentView(): View {
        val scrollView = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(32))
        }
        scrollView.addView(root)

        root.addView(TextView(this).apply {
            text = "Neo Mail Automator"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        })

        root.addView(TextView(this).apply {
            text = "Neo Studio에서 Gmail 작성 화면으로 넘어온 직후에만 전송 버튼을 자동으로 누릅니다."
            textSize = 14f
            setPadding(0, dp(8), 0, dp(16))
        })

        serviceStatusText = TextView(this).apply {
            textSize = 14f
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(serviceStatusText)

        root.addView(Button(this).apply {
            text = "AccessibilityService 권한 열기"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        })

        root.addView(Button(this).apply {
            text = "앱 정보/배터리 설정 열기"
            setOnClickListener {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        })

        automationSwitch = addSwitch(root, "자동화 ON/OFF")
        testModeSwitch = addSwitch(root, "테스트 모드")
        backBeforeReturnSwitch = addSwitch(root, "실험용 Back 수행 (권장 OFF)")
        coordinateFallbackSwitch = addSwitch(root, "좌표 fallback 사용")
        penRecoverySwitch = addSwitch(root, "펜 연결 감시/복구")
        penCoordinateFallbackSwitch = addSwitch(root, "펜 복구 좌표 fallback 사용")

        neoPackageInput = addInput(root, "Neo Studio 패키지명", "예: com.neolab...")
        detectionWindowInput = addNumberInput(root, "Gmail 버튼 대기 시간(초)", "2")
        retryCountInput = addNumberInput(root, "재시도 횟수", "1")
        returnDelayInput = addNumberInput(root, "전송 후 복귀 지연(초)", "4")
        cooldownInput = addNumberInput(root, "쿨다운(초)", "30")
        fallbackTapXInput = addNumberInput(root, "좌표 fallback X", "0")
        fallbackTapYInput = addNumberInput(root, "좌표 fallback Y", "0")
        penRecoveryCooldownInput = addNumberInput(root, "펜 복구 쿨다운(초)", "60")
        penConnectTapXInput = addNumberInput(root, "펜 연결 버튼 fallback X", "800")
        penConnectTapYInput = addNumberInput(root, "펜 연결 버튼 fallback Y", "2395")

        root.addView(Button(this).apply {
            text = "설정 저장"
            setOnClickListener { saveConfigFromInputs() }
        })

        root.addView(TextView(this).apply {
            text = "최근 로그"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(24), 0, dp(8))
        })

        logsText = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0xFFEFF3F0.toInt())
        }
        root.addView(logsText)

        return scrollView
    }

    private fun bindEvents() {
        automationSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (!applyingSettings) {
                activityScope.launch {
                    settingsRepository.setAutomationEnabled(checked)
                    logRepository.info("UI: 자동화 ${if (checked) "ON" else "OFF"}")
                }
            }
        }
        testModeSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (!applyingSettings) {
                activityScope.launch {
                    settingsRepository.setTestMode(checked)
                    logRepository.info("UI: 테스트 모드 ${if (checked) "ON" else "OFF"}")
                }
            }
        }
        backBeforeReturnSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (!applyingSettings) {
                activityScope.launch {
                    settingsRepository.setPerformBackBeforeReturn(checked)
                    logRepository.info("UI: 복귀 전 Back ${if (checked) "ON" else "OFF"}")
                }
            }
        }
        coordinateFallbackSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (!applyingSettings) {
                activityScope.launch {
                    settingsRepository.setCoordinateFallbackEnabled(checked)
                    logRepository.info("UI: 좌표 fallback ${if (checked) "ON" else "OFF"}")
                }
            }
        }
        penRecoverySwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (!applyingSettings) {
                activityScope.launch {
                    settingsRepository.setPenRecoveryEnabled(checked)
                    logRepository.info("UI: 펜 연결 감시/복구 ${if (checked) "ON" else "OFF"}")
                }
            }
        }
        penCoordinateFallbackSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (!applyingSettings) {
                activityScope.launch {
                    settingsRepository.setPenCoordinateFallbackEnabled(checked)
                    logRepository.info("UI: 펜 복구 좌표 fallback ${if (checked) "ON" else "OFF"}")
                }
            }
        }
    }

    private fun renderSettings(settings: AutomationSettings) {
        applyingSettings = true
        automationSwitch.isChecked = settings.automationEnabled
        testModeSwitch.isChecked = settings.testMode
        backBeforeReturnSwitch.isChecked = settings.performBackBeforeReturn
        coordinateFallbackSwitch.isChecked = settings.coordinateFallbackEnabled
        penRecoverySwitch.isChecked = settings.penRecoveryEnabled
        penCoordinateFallbackSwitch.isChecked = settings.penCoordinateFallbackEnabled
        setTextIfNotFocused(neoPackageInput, settings.neoPackageName)
        setTextIfNotFocused(detectionWindowInput, settings.detectionWindowSeconds.toString())
        setTextIfNotFocused(retryCountInput, settings.retryCount.toString())
        setTextIfNotFocused(returnDelayInput, (settings.returnDelayMillis / 1_000L).toString())
        setTextIfNotFocused(cooldownInput, settings.cooldownSeconds.toString())
        setTextIfNotFocused(fallbackTapXInput, settings.fallbackTapX.toString())
        setTextIfNotFocused(fallbackTapYInput, settings.fallbackTapY.toString())
        setTextIfNotFocused(penRecoveryCooldownInput, settings.penRecoveryCooldownSeconds.toString())
        setTextIfNotFocused(penConnectTapXInput, settings.penConnectTapX.toString())
        setTextIfNotFocused(penConnectTapYInput, settings.penConnectTapY.toString())
        applyingSettings = false
    }

    private fun saveConfigFromInputs() {
        val neoPackage = neoPackageInput.text.toString().trim()
        val detectionWindowSeconds = detectionWindowInput.intValueOr(30)
        val retryCount = retryCountInput.intValueOr(1)
        val returnDelaySeconds = returnDelayInput.intValueOr(4)
        val cooldownSeconds = cooldownInput.intValueOr(30)
        val fallbackTapX = fallbackTapXInput.intValueOr(0)
        val fallbackTapY = fallbackTapYInput.intValueOr(0)
        val penRecoveryCooldownSeconds = penRecoveryCooldownInput.intValueOr(60)
        val penConnectTapX = penConnectTapXInput.intValueOr(800)
        val penConnectTapY = penConnectTapYInput.intValueOr(2395)

        activityScope.launch {
            settingsRepository.saveConfig(
                neoPackageName = neoPackage,
                detectionWindowSeconds = detectionWindowSeconds,
                retryCount = retryCount,
                returnDelaySeconds = returnDelaySeconds,
                cooldownSeconds = cooldownSeconds,
                fallbackTapX = fallbackTapX,
                fallbackTapY = fallbackTapY,
                penRecoveryCooldownSeconds = penRecoveryCooldownSeconds,
                penConnectTapX = penConnectTapX,
                penConnectTapY = penConnectTapY,
            )
            logRepository.info("UI: 설정 저장 완료")
            Toast.makeText(this@MainActivity, "설정 저장 완료", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addSwitch(root: LinearLayout, label: String): Switch {
        return Switch(this).apply {
            text = label
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
            root.addView(this)
        }
    }

    private fun addInput(root: LinearLayout, label: String, hintText: String): EditText {
        root.addView(fieldLabel(label))
        return EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            root.addView(this)
        }
    }

    private fun addNumberInput(root: LinearLayout, label: String, hintText: String): EditText {
        root.addView(fieldLabel(label))
        return EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            root.addView(this)
        }
    }

    private fun fieldLabel(textValue: String): TextView {
        return TextView(this).apply {
            text = textValue
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(16), 0, 0)
        }
    }

    private fun updateServiceStatus() {
        serviceStatusText.text = if (isAccessibilityServiceEnabled()) {
            "접근성 서비스 상태: ON"
        } else {
            "접근성 서비스 상태: OFF"
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val expected = ComponentName(this, NeoMailAccessibilityService::class.java)
        return enabledServices.split(':').any { flattened ->
            val component = ComponentName.unflattenFromString(flattened)
            component?.packageName == expected.packageName && component.className == expected.className
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    private fun setTextIfNotFocused(editText: EditText, value: String) {
        if (!editText.hasFocus() && editText.text.toString() != value) {
            editText.setText(value)
        }
    }

    private fun EditText.intValueOr(defaultValue: Int): Int {
        return text.toString().trim().toIntOrNull() ?: defaultValue
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
