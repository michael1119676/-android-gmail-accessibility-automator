package com.example.neomailautomator.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Path
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import com.example.neomailautomator.data.AutomationSettings
import com.example.neomailautomator.data.LogRepository
import com.example.neomailautomator.notification.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AutomationController(
    private val service: AccessibilityService,
    private val scope: CoroutineScope,
    private val logRepository: LogRepository,
    private val notificationHelper: NotificationHelper,
) {
    private val detector = GmailComposeDetector()
    private val penDetector = NeoStudioPenDetector()

    private var settings = AutomationSettings()
    private var lastForegroundPackage: String? = null
    private var lastNeoForegroundAt = 0L
    private var lastCompletedAt = 0L
    private var armedByNeoStudio = false
    private var inFlight = false
    private var gmailWatcherActive = false
    private var foregroundRecoveryActive = false
    private var penRecoveryInFlight = false
    private var lastPenRecoveryAt = 0L
    private var lastPenStatusLogAt = 0L
    private var lastIgnoreLogAt = 0L
    private var lastNeoLogAt = 0L
    private var lastGmailNodeCandidate: AccessibilityNodeInfo? = null

    fun updateSettings(newSettings: AutomationSettings) {
        val oldNeoPackage = settings.neoPackageName
        settings = newSettings
        if (oldNeoPackage != newSettings.neoPackageName) {
            lastNeoForegroundAt = 0L
            logRepository.info("Neo Studio 패키지 설정 변경: ${newSettings.neoPackageName.ifBlank { "비어 있음" }}")
        }
        val neoPackage = newSettings.neoPackageName.trim()
        if (newSettings.automationEnabled && neoPackage.isNotBlank() && isForegroundPackage(neoPackage)) {
            armNeoSession(SystemClock.elapsedRealtime(), "설정 갱신 중 Neo Studio foreground 확인")
            startGmailWatcherIfNeeded()
        }
    }

    fun onForegroundEvent(packageName: String?, root: AccessibilityNodeInfo?) {
        val now = SystemClock.elapsedRealtime()
        if (packageName.isNullOrBlank()) return

        if (!isTransientSystemPackage(packageName) && lastForegroundPackage != packageName) {
            lastForegroundPackage = packageName
            logRepository.info("foreground 앱 변경: $packageName")
        }

        if (!settings.automationEnabled) {
            throttledIgnore(now, "자동화 OFF")
            return
        }

        val neoPackage = settings.neoPackageName.trim()
        if (neoPackage.isBlank()) {
            throttledIgnore(now, "Neo Studio 패키지명이 비어 있어 무시")
            return
        }

        if (packageName == neoPackage) {
            armNeoSession(now, "Neo Studio foreground 이벤트")
            if (now - lastNeoLogAt > 5_000L) {
                lastNeoLogAt = now
                logRepository.info("Neo Studio 감지됨. Gmail 대기 모드 armed: $packageName")
            }
            observeNeoStudioPen(rootForPackage(neoPackage, root))
            startGmailWatcherIfNeeded()
            return
        }

        if (isNeoSessionActive(now) && shouldRecoverFromForegroundPackage(packageName, neoPackage)) {
            scheduleForegroundRecoveryIfNeeded(packageName)
            return
        }

        if (shouldDisarmForPackage(packageName, neoPackage)) {
            if (armedByNeoStudio) {
                logRepository.info("다른 앱 foreground로 Neo Studio armed 해제: $packageName")
            }
            disarmNeoSession()
            return
        }

        if (packageName != GmailComposeDetector.GMAIL_PACKAGE && !hasGmailWindow()) return

        if (root?.packageName?.toString() == GmailComposeDetector.GMAIL_PACKAGE) {
            lastGmailNodeCandidate = root
        }

        if (!isNeoSessionActive(now)) {
            throttledIgnore(now, "Gmail 감지됐지만 Neo Studio 대기 모드가 아니어서 무시")
            return
        }
        armedByNeoStudio = true

        if (inFlight) return

        val cooldownMillis = AutomationPolicy.gmailDuplicateCooldownMillis(settings)
        if (now - lastCompletedAt < cooldownMillis) {
            throttledIgnore(now, "짧은 중복 방지 중이라 Gmail 이벤트 무시")
            return
        }

        inFlight = true
        val detection = detector.detect(rootForPackage(GmailComposeDetector.GMAIL_PACKAGE, root))
        if (detection.isComposeScreen) {
            logRepository.info("Gmail 작성 화면 후보 감지: ${detection.reasons.joinToString()} / ids=${detection.interestingViewIds}")
        } else {
            logRepository.info("Gmail 감지됨. 화면 트리 준비 대기 시작: ${detection.reasons.joinToString()}")
        }
        scope.launch {
            runAutomation()
        }
    }

    private fun scheduleForegroundRecoveryIfNeeded(packageName: String) {
        if (foregroundRecoveryActive || inFlight) return

        foregroundRecoveryActive = true
        logRepository.warn("허용되지 않은 화면 감지. 10초 후 Neo Studio 복귀 예약: $packageName")
        scope.launch {
            try {
                delay(AutomationPolicy.FOREIGN_SCREEN_RECOVERY_MILLIS)
                val currentPackage = lastForegroundPackage.orEmpty()
                if (
                    settings.automationEnabled &&
                    isNeoSessionActive(SystemClock.elapsedRealtime()) &&
                    !inFlight &&
                    !hasGmailWindow() &&
                    shouldRecoverFromForegroundPackage(currentPackage, settings.neoPackageName.trim())
                ) {
                    returnToNeo("허용되지 않은 화면 10초 초과: $currentPackage")
                }
            } finally {
                foregroundRecoveryActive = false
            }
        }
    }

    private fun startGmailWatcherIfNeeded() {
        if (gmailWatcherActive || inFlight) return

        gmailWatcherActive = true
        scope.launch {
            try {
                while (isNeoSessionActive(SystemClock.elapsedRealtime())) {
                    if (!settings.automationEnabled || inFlight) return@launch

                    if (hasGmailWindow()) {
                        logRepository.info("Neo Studio armed 상태에서 Gmail 창 polling 감지")
                        onForegroundEvent(GmailComposeDetector.GMAIL_PACKAGE, rootForPackage(GmailComposeDetector.GMAIL_PACKAGE))
                        return@launch
                    }

                    delay(1_000L)
                }
                logRepository.info("Neo Studio Gmail 대기 모드 시간 초과")
                disarmNeoSession()
            } finally {
                gmailWatcherActive = false
            }
        }
    }

    private fun observeNeoStudioPen(root: AccessibilityNodeInfo?) {
        val activeSettings = settings
        if (!activeSettings.penRecoveryEnabled || inFlight) return

        val now = SystemClock.elapsedRealtime()
        val state = penDetector.detect(root)

        if (
            state.connected &&
            !state.disconnectedNotice &&
            !state.searching &&
            now - lastPenStatusLogAt > PEN_STATUS_LOG_INTERVAL_MILLIS
        ) {
            lastPenStatusLogAt = now
            logRepository.info("펜 연결 상태 정상 감지")
        }

        if (!state.needsRecovery) return
        if (penRecoveryInFlight) return

        val cooldownMillis = activeSettings.penRecoveryCooldownSeconds * 1_000L
        if (now - lastPenRecoveryAt < cooldownMillis) {
            throttledIgnore(now, "펜 복구 쿨다운 중: ${state.summary}")
            return
        }

        penRecoveryInFlight = true
        lastPenRecoveryAt = now
        logRepository.warn("펜 연결 복구 조건 감지: ${state.summary}")
        scope.launch {
            try {
                recoverPenConnection()
            } finally {
                penRecoveryInFlight = false
            }
        }
    }

    private suspend fun recoverPenConnection() {
        val activeSettings = settings
        val neoPackage = activeSettings.neoPackageName.trim()
        if (neoPackage.isBlank()) {
            logRepository.warn("펜 복구 중단: Neo Studio 패키지명이 비어 있음")
            return
        }

        if (activeSettings.testMode) {
            logRepository.info("테스트 모드: 펜 복구 클릭 없이 감지만 기록")
            return
        }

        logRepository.warn("펜 자동 복구 시작")
        repeat(PEN_RECOVERY_ATTEMPTS) { index ->
            val attempt = index + 1
            val root = rootForPackage(neoPackage)
            val state = penDetector.detect(root)
            logRepository.info("펜 복구 상태 확인 $attempt/$PEN_RECOVERY_ATTEMPTS: ${state.summary}")

            if (
                state.connected &&
                !state.disconnectedNotice &&
                !state.searching &&
                state.connectButton == null
            ) {
                logRepository.info("펜 연결 복구 완료로 판단")
                return
            }

            if (state.searching) {
                delay(PEN_SEARCH_POLL_MILLIS)
                return@repeat
            }

            val connectButton = state.connectButton
            if (connectButton != null) {
                val clicked = AccessibilityNodeFinder.performClickOnNodeOrClickableParent(connectButton.node)
                if (clicked) {
                    logRepository.info("펜 연결 버튼 클릭 성공: ${connectButton.summary}")
                    delay(PEN_CONNECT_SETTLE_MILLIS)
                    return@repeat
                }

                logRepository.warn("펜 연결 버튼 노드 클릭 실패: ${connectButton.summary}")
                if (tryPenConnectCoordinateFallback(activeSettings, "연결 버튼 노드 클릭 실패")) {
                    delay(PEN_CONNECT_SETTLE_MILLIS)
                    return@repeat
                }
            }

            val registerButton = state.registerButton
            if (registerButton != null) {
                val clicked = AccessibilityNodeFinder.performClickOnNodeOrClickableParent(registerButton.node)
                if (clicked) {
                    logRepository.info("펜 등록/검색 버튼 클릭 성공: ${registerButton.summary}")
                    delay(PEN_SEARCH_POLL_MILLIS)
                    return@repeat
                }
                logRepository.warn("펜 등록/검색 버튼 노드 클릭 실패: ${registerButton.summary}")
            }

            val statusButton = state.statusButton
            if (statusButton != null) {
                val clicked = AccessibilityNodeFinder.performClickOnNodeOrClickableParent(statusButton.node)
                if (clicked) {
                    logRepository.info("펜 상태 버튼 클릭 성공: ${statusButton.summary}")
                    delay(PEN_PANEL_OPEN_DELAY_MILLIS)
                    return@repeat
                }
                logRepository.warn("펜 상태 버튼 노드 클릭 실패: ${statusButton.summary}")
            }

            if (state.penUiVisible) {
                if (tryPenConnectCoordinateFallback(activeSettings, "펜 UI는 보이나 연결 버튼 노드 없음")) {
                    delay(PEN_CONNECT_SETTLE_MILLIS)
                    return@repeat
                }
            } else if (tryPenStatusCoordinateFallback(activeSettings, "펜 상태 버튼 노드 없음")) {
                delay(PEN_PANEL_OPEN_DELAY_MILLIS)
                return@repeat
            }

            delay(PEN_SEARCH_POLL_MILLIS)
        }

        val finalState = penDetector.detect(rootForPackage(neoPackage))
        if (finalState.connected && !finalState.disconnectedNotice && !finalState.searching) {
            logRepository.info("펜 연결 복구 완료로 판단")
            return
        }

        val message = "펜 자동 복구 실패. Neo Studio 화면 확인 필요"
        logRepository.warn("$message: ${finalState.summary}")
        notificationHelper.notifyFailure(message)
    }

    private suspend fun runAutomation() {
        val activeSettings = settings
        try {
            val maxAttempts = AutomationPolicy.coordinateFallbackAttempts(activeSettings)
            var detection = waitForComposeScreen(activeSettings.gmailWaitTimeoutMillis())
            if (detection == null) {
                if (!tryCoordinateFallback(activeSettings, "Gmail 작성 화면 접근성 root 없음")) {
                    failAndReturn("Gmail 작성 화면을 제한 시간 안에 감지하지 못함")
                }
                return
            }

            for (attempt in 1..maxAttempts) {
                val root = rootForPackage(GmailComposeDetector.GMAIL_PACKAGE)
                detection = detector.detect(root)

                if (detector.looksLikeBlockingOrFailureUi(root)) {
                    failAndReturn("Gmail 오류/계정/권한 화면으로 보이는 UI 감지")
                    return
                }

                if (!detection.isComposeScreen) {
                    logRepository.info("작성 화면이 사라짐. 전송 성공으로 간주")
                    completeAfterSendGesture("작성 화면 사라짐")
                    return
                }

                val candidate = detection.sendButtonCandidate
                if (candidate == null) {
                    if (attempt < maxAttempts) {
                        logRepository.warn("전송 버튼을 찾지 못함. 재시도 $attempt/$maxAttempts")
                        delay(700L)
                        detection = waitForComposeScreen(activeSettings.gmailWaitTimeoutMillis()) ?: detection
                        continue
                    }
                    if (!tryCoordinateFallback(activeSettings, "전송 버튼 노드 탐색 실패")) {
                        failAndReturn("Gmail 작성 화면은 감지됐지만 전송 버튼을 찾지 못함")
                    }
                    return
                }

                logRepository.info("전송 버튼 후보 발견: score=${candidate.score}, ${candidate.summary}")

                if (activeSettings.testMode) {
                    logRepository.info("테스트 모드: 실제 클릭 없이 전송 버튼 감지만 기록")
                    resetAutomationState()
                    return
                }

                val clicked = AccessibilityNodeFinder.performClickOnNodeOrClickableParent(candidate.node)
                if (!clicked) {
                    if (attempt < maxAttempts) {
                        logRepository.warn("전송 클릭 실패. 재시도 $attempt/$maxAttempts")
                        delay(700L)
                        continue
                    }
                    failAndReturn("전송 버튼 클릭 액션이 실패 반환")
                    return
                }

                logRepository.info("전송 클릭 성공. ${activeSettings.returnDelayMillis / 1_000}s 후 상태 확인")
                delay(activeSettings.returnDelayMillis)

                val afterRoot = rootForPackage(GmailComposeDetector.GMAIL_PACKAGE)
                val afterDetection = detector.detect(afterRoot)
                if (detector.looksLikeBlockingOrFailureUi(afterRoot)) {
                    failAndReturn("전송 후 Gmail 오류/계정/권한 화면 감지")
                    return
                }

                if (afterDetection.isComposeScreen && afterDetection.hasSendButton) {
                    if (attempt < maxAttempts) {
                        logRepository.warn("전송 후에도 전송 버튼이 남아 있어 재시도 $attempt/$maxAttempts")
                        delay(700L)
                        continue
                    }
                    failAndReturn("전송 후에도 Gmail 작성 화면과 전송 버튼이 남아 있음")
                    return
                }

                logRepository.info("전송 성공으로 판단")
                completeAfterSendGesture("전송 성공 추정")
                return
            }
        } catch (throwable: Throwable) {
            logRepository.error("자동화 중 예외 발생: ${throwable.message ?: throwable.javaClass.simpleName}", throwable)
            failAndReturn("자동화 중 예외 발생")
        }
    }

    private suspend fun failAndReturn(reason: String) {
        logRepository.warn("실패 처리: $reason")
        notificationHelper.notifyFailure(reason)
        returnToNeo("실패 후 복귀: $reason")
    }

    private suspend fun returnToNeo(reason: String) {
        val packageName = settings.neoPackageName.trim()
        if (packageName.isBlank()) {
            logRepository.warn("Neo Studio 패키지명이 없어 복귀할 수 없음")
            resetAutomationState()
            return
        }

        val launchIntent = service.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            val message = "Neo Studio launch intent 없음: $packageName"
            logRepository.warn(message)
            notificationHelper.notifyFailure(message)
            resetAutomationState()
            return
        }

        try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            service.startActivity(launchIntent)
            logRepository.info("Neo Studio 복귀 성공: $packageName ($reason)")
        } catch (exception: ActivityNotFoundException) {
            val message = "Neo Studio 실행 실패: ${exception.message ?: packageName}"
            logRepository.error(message, exception)
            notificationHelper.notifyFailure(message)
        } catch (exception: SecurityException) {
            val message = "Neo Studio 실행 권한 실패: ${exception.message ?: packageName}"
            logRepository.error(message, exception)
            notificationHelper.notifyFailure(message)
        } finally {
            resetAutomationState()
        }
    }

    private suspend fun completeAfterSendGesture(reason: String) {
        val neoPackage = settings.neoPackageName.trim()

        if (neoPackage.isNotBlank() && isForegroundPackage(neoPackage)) {
            logRepository.info("이미 Neo Studio foreground. 추가 복귀 동작 생략 ($reason)")
            resetAutomationState()
            return
        }

        if (!hasGmailWindow()) {
            logRepository.info("Gmail 창이 사라짐. 추가 복귀 동작 생략 ($reason)")
            resetAutomationState()
            return
        }

        logRepository.info("Gmail 창이 아직 남아 있어 Neo Studio launch 복귀 ($reason)")
        returnToNeo(reason)
    }

    private fun resetAutomationState() {
        lastCompletedAt = SystemClock.elapsedRealtime()
        inFlight = false
        gmailWatcherActive = false
        foregroundRecoveryActive = false
        lastGmailNodeCandidate = null

        val neoPackage = settings.neoPackageName.trim()
        if (neoPackage.isNotBlank() && isNeoSessionActive(lastCompletedAt)) {
            armedByNeoStudio = true
            if (isForegroundPackage(neoPackage)) {
                lastNeoForegroundAt = lastCompletedAt
                startGmailWatcherIfNeeded()
            }
            return
        }

        disarmNeoSession()
    }

    private suspend fun tryCoordinateFallback(
        activeSettings: AutomationSettings,
        reason: String,
    ): Boolean {
        if (!activeSettings.coordinateFallbackEnabled) {
            logRepository.warn("좌표 fallback 비활성화: $reason")
            return false
        }

        val x = activeSettings.fallbackTapX
        val y = activeSettings.fallbackTapY
        if (x <= 0 || y <= 0) {
            logRepository.warn("좌표 fallback 좌표 미설정: x=$x, y=$y")
            return false
        }

        val maxAttempts = AutomationPolicy.coordinateFallbackAttempts(activeSettings)
        val tapPoint = resolveConfiguredTapPoint(x, y)
        logRepository.warn(
            "좌표 fallback 사용: saved=$x,$y tap=${tapPoint.x.toInt()},${tapPoint.y.toInt()} " +
                "display=${tapPoint.displayWidth}x${tapPoint.displayHeight}, attempts=$maxAttempts ($reason)",
        )

        if (activeSettings.testMode) {
            logRepository.info("테스트 모드: 실제 좌표 탭 없이 fallback 감지만 기록")
            resetAutomationState()
            return true
        }

        repeat(maxAttempts) { index ->
            val attempt = index + 1

            if (!hasGmailWindow()) {
                logRepository.info("좌표 fallback 전 Gmail 창이 사라짐. 추가 탭 생략")
                resetAutomationState()
                return true
            }

            val tapped = dispatchTap(tapPoint.x, tapPoint.y)
            if (!tapped) {
                logRepository.warn("좌표 fallback 탭 실패: $attempt/$maxAttempts")
                if (attempt == maxAttempts) return false
                delay(AutomationPolicy.COORDINATE_FALLBACK_RETRY_DELAY_MILLIS)
                return@repeat
            }

            logRepository.info("좌표 fallback 탭 성공: $attempt/$maxAttempts")
            delay(AutomationPolicy.COORDINATE_FALLBACK_POST_TAP_CHECK_MILLIS)

            if (isForegroundPackage(activeSettings.neoPackageName.trim())) {
                logRepository.info("좌표 fallback 후 Neo Studio foreground 확인. 추가 복귀 생략")
                resetAutomationState()
                return true
            }

            if (!hasGmailWindow()) {
                logRepository.info("좌표 fallback 후 Gmail 창 사라짐. 추가 복귀 생략")
                resetAutomationState()
                return true
            }

            if (attempt < maxAttempts) {
                logRepository.warn("좌표 fallback 후에도 Gmail 창이 남아 있어 재탭 예정: $attempt/$maxAttempts")
                delay(AutomationPolicy.COORDINATE_FALLBACK_RETRY_DELAY_MILLIS)
            }
        }

        logRepository.warn("좌표 fallback 재시도 후에도 Gmail 창이 남아 있어 Neo Studio로 빠르게 복귀")
        returnToNeo("좌표 fallback 후 Gmail 잔류")
        return true
    }

    private suspend fun tryPenConnectCoordinateFallback(
        activeSettings: AutomationSettings,
        reason: String,
    ): Boolean {
        if (!activeSettings.penCoordinateFallbackEnabled) {
            logRepository.warn("펜 연결 좌표 fallback 비활성화: $reason")
            return false
        }

        val x = activeSettings.penConnectTapX
        val y = activeSettings.penConnectTapY
        if (x <= 0 || y <= 0) {
            logRepository.warn("펜 연결 좌표 fallback 좌표 미설정: x=$x, y=$y")
            return false
        }

        val tapPoint = resolveConfiguredTapPoint(x, y)
        logRepository.warn(
            "펜 연결 좌표 fallback 사용: saved=$x,$y tap=${tapPoint.x.toInt()},${tapPoint.y.toInt()} " +
                "display=${tapPoint.displayWidth}x${tapPoint.displayHeight} ($reason)",
        )
        val tapped = dispatchTap(tapPoint.x, tapPoint.y)
        logRepository.info("펜 연결 좌표 fallback 결과: ${if (tapped) "성공" else "실패"}")
        return tapped
    }

    private suspend fun tryPenStatusCoordinateFallback(
        activeSettings: AutomationSettings,
        reason: String,
    ): Boolean {
        if (!activeSettings.penCoordinateFallbackEnabled) {
            logRepository.warn("펜 상태 좌표 fallback 비활성화: $reason")
            return false
        }

        val tapPoint = resolveConfiguredTapPoint(PEN_STATUS_FALLBACK_X, PEN_STATUS_FALLBACK_Y)
        logRepository.warn(
            "펜 상태 좌표 fallback 사용: saved=$PEN_STATUS_FALLBACK_X,$PEN_STATUS_FALLBACK_Y " +
                "tap=${tapPoint.x.toInt()},${tapPoint.y.toInt()} display=${tapPoint.displayWidth}x${tapPoint.displayHeight} ($reason)",
        )
        val tapped = dispatchTap(tapPoint.x, tapPoint.y)
        logRepository.info("펜 상태 좌표 fallback 결과: ${if (tapped) "성공" else "실패"}")
        return tapped
    }

    @Suppress("DEPRECATION")
    private fun resolveConfiguredTapPoint(x: Int, y: Int): TapPoint {
        val metrics = DisplayMetrics()
        val windowManager = service.getSystemService(WindowManager::class.java)
        if (windowManager != null) {
            windowManager.defaultDisplay.getRealMetrics(metrics)
        } else {
            val resourceMetrics = service.resources.displayMetrics
            metrics.widthPixels = resourceMetrics.widthPixels
            metrics.heightPixels = resourceMetrics.heightPixels
        }

        val displayWidth = metrics.widthPixels.coerceAtLeast(1)
        val displayHeight = metrics.heightPixels.coerceAtLeast(1)
        val scaledCoordinate = AutomationPolicy.scaleConfiguredCoordinate(
            x = x,
            y = y,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
        )

        return TapPoint(
            x = scaledCoordinate.x,
            y = scaledCoordinate.y,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
        )
    }

    private suspend fun dispatchTap(x: Float, y: Float): Boolean = suspendCancellableCoroutine { continuation ->
        val path = Path().apply {
            moveTo(x, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
            .build()

        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (continuation.isActive) continuation.resume(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (continuation.isActive) continuation.resume(false)
            }
        }

        val accepted = service.dispatchGesture(gesture, callback, null)
        if (!accepted && continuation.isActive) {
            continuation.resume(false)
        }
    }

    private suspend fun waitForComposeScreen(timeoutMillis: Long = 6_000L): ComposeDetectionResult? {
        val startedAt = SystemClock.elapsedRealtime()
        var lastDetection: ComposeDetectionResult? = null

        while (SystemClock.elapsedRealtime() - startedAt <= timeoutMillis) {
            val root = rootForPackage(GmailComposeDetector.GMAIL_PACKAGE)
            if (detector.looksLikeBlockingOrFailureUi(root)) {
                logRepository.warn("Gmail 대기 중 오류/계정/권한 화면 감지")
                return detector.detect(root)
            }

            val detection = detector.detect(root)
            lastDetection = detection
            if (detection.isComposeScreen) {
                logRepository.info("Gmail 작성 화면 후보 감지: ${detection.reasons.joinToString()} / ids=${detection.interestingViewIds}")
                return detection
            }
            delay(300L)
        }

        logRepository.warn("Gmail 작성 화면 대기 시간 초과: ${lastDetection?.reasons?.joinToString() ?: "감지 결과 없음"}")
        logRepository.warn("접근성 창 상태: ${windowSnapshot()}")
        return null
    }

    private fun rootForPackage(
        packageName: String,
        preferredRoot: AccessibilityNodeInfo? = null,
    ): AccessibilityNodeInfo? {
        if (preferredRoot?.packageName?.toString() == packageName) {
            return preferredRoot
        }

        val activeRoot = service.rootInActiveWindow
        if (activeRoot?.packageName?.toString() == packageName) {
            return activeRoot
        }

        if (lastGmailNodeCandidate?.packageName?.toString() == packageName) {
            return lastGmailNodeCandidate
        }

        return runCatching {
            service.windows
                .asSequence()
                .mapNotNull { it.root }
                .firstOrNull { it.packageName?.toString() == packageName }
        }.getOrNull() ?: preferredRoot ?: activeRoot
    }

    private fun hasGmailWindow(): Boolean {
        return runCatching {
            service.windows.any { window ->
                window.root?.packageName?.toString() == GmailComposeDetector.GMAIL_PACKAGE ||
                    window.title?.toString()?.contains("Gmail", ignoreCase = true) == true
            }
        }.getOrDefault(false)
    }

    private fun isForegroundPackage(packageName: String): Boolean {
        return runCatching {
            service.windows.any { window ->
                window.isActive &&
                    window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    (window.root?.packageName?.toString() == packageName ||
                        window.title?.toString()?.contains("Neo Studio", ignoreCase = true) == true)
            }
        }.getOrDefault(false)
    }

    private fun shouldDisarmForPackage(packageName: String, neoPackage: String): Boolean {
        if (packageName == neoPackage || packageName == GmailComposeDetector.GMAIL_PACKAGE) return false
        if (packageName == service.packageName) return false
        if (isTransientSystemPackage(packageName)) return false
        if (isHomeOrLauncherPackage(packageName)) return false
        if (packageName.contains("keyboard", ignoreCase = true)) return false
        if (packageName.contains("inputmethod", ignoreCase = true)) return false
        if (packageName == "com.navercorp.android.smartboard") return false
        return true
    }

    private fun shouldRecoverFromForegroundPackage(packageName: String, neoPackage: String): Boolean {
        if (packageName.isBlank()) return false
        if (packageName == neoPackage || packageName == GmailComposeDetector.GMAIL_PACKAGE) return false
        if (packageName == service.packageName) return false
        if (isTransientSystemPackage(packageName)) return false
        if (packageName.contains("keyboard", ignoreCase = true)) return false
        if (packageName.contains("inputmethod", ignoreCase = true)) return false
        if (packageName == "com.navercorp.android.smartboard") return false
        return true
    }

    private fun isTransientSystemPackage(packageName: String): Boolean {
        return packageName == "android" || packageName.startsWith("com.android.systemui")
    }

    private fun armNeoSession(now: Long, reason: String) {
        lastNeoForegroundAt = now
        armedByNeoStudio = true
        if (now - lastNeoLogAt > 30_000L) {
            lastNeoLogAt = now
            logRepository.info("Neo Studio 세션 유지: $reason")
        }
    }

    private fun disarmNeoSession() {
        armedByNeoStudio = false
        lastNeoForegroundAt = 0L
    }

    private fun isNeoSessionActive(now: Long): Boolean {
        return AutomationPolicy.isNeoSessionActive(
            armed = armedByNeoStudio,
            lastNeoForegroundAt = lastNeoForegroundAt,
            now = now,
        )
    }

    private fun AutomationSettings.gmailWaitTimeoutMillis(): Long {
        return AutomationPolicy.gmailWaitTimeoutMillis(this)
    }

    private fun isHomeOrLauncherPackage(packageName: String): Boolean {
        return packageName.contains("launcher", ignoreCase = true) ||
            packageName == "com.zui.launcher"
    }

    private fun windowSnapshot(): String {
        return runCatching {
            service.windows.joinToString(limit = 8) { window ->
                val title = window.title?.toString() ?: "no-title"
                val rootPackage = window.root?.packageName?.toString() ?: "no-root"
                "type=${window.type}, active=${window.isActive}, focused=${window.isFocused}, title=$title, root=$rootPackage"
            }
        }.getOrElse { throwable ->
            "창 정보 읽기 실패: ${throwable.message ?: throwable.javaClass.simpleName}"
        }
    }

    private fun throttledIgnore(now: Long, reason: String) {
        if (now - lastIgnoreLogAt > 5_000L) {
            lastIgnoreLogAt = now
            logRepository.info("자동화 무시 사유: $reason")
        }
    }

    companion object {
        private const val PEN_RECOVERY_ATTEMPTS = 6
        private const val PEN_SEARCH_POLL_MILLIS = 3_000L
        private const val PEN_CONNECT_SETTLE_MILLIS = 5_000L
        private const val PEN_PANEL_OPEN_DELAY_MILLIS = 1_000L
        private const val PEN_STATUS_LOG_INTERVAL_MILLIS = 60_000L
        private const val PEN_STATUS_FALLBACK_X = 96
        private const val PEN_STATUS_FALLBACK_Y = 185
    }
}

private data class TapPoint(
    val x: Float,
    val y: Float,
    val displayWidth: Int,
    val displayHeight: Int,
)
