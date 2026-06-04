package com.example.neomailautomator.automation

import com.example.neomailautomator.data.AutomationSettings

data class SelfTestResult(
    val name: String,
    val passed: Boolean,
    val detail: String,
)

object AutomationSelfTest {
    fun run(): List<SelfTestResult> {
        val oneMinute = 60_000L
        val sessionStart = 1_000L
        val almostTwoHours = sessionStart + AutomationPolicy.MAX_NEO_STUDIO_SESSION_MILLIS - oneMinute
        val expired = sessionStart + AutomationPolicy.MAX_NEO_STUDIO_SESSION_MILLIS + 1L

        return listOf(
            expect(
                name = "Neo 세션은 오래 필기해도 2시간 안이면 유지",
                actual = AutomationPolicy.isNeoSessionActive(
                    armed = true,
                    lastNeoForegroundAt = sessionStart,
                    now = almostTwoHours,
                ),
                expected = true,
            ),
            expect(
                name = "Neo 세션은 2시간을 넘기면 만료",
                actual = AutomationPolicy.isNeoSessionActive(
                    armed = true,
                    lastNeoForegroundAt = sessionStart,
                    now = expired,
                ),
                expected = false,
            ),
            expect(
                name = "다른 앱으로 해제된 세션은 Gmail을 무시",
                actual = AutomationPolicy.isNeoSessionActive(
                    armed = false,
                    lastNeoForegroundAt = sessionStart,
                    now = sessionStart + oneMinute,
                ),
                expected = false,
            ),
            expect(
                name = "메일 처리 후에도 2시간 세션은 유지",
                actual = AutomationPolicy.shouldKeepNeoSessionAfterAutomation(
                    armed = true,
                    lastNeoForegroundAt = sessionStart,
                    completedAt = sessionStart + 30 * oneMinute,
                ),
                expected = true,
            ),
            expect(
                name = "메일 처리 후 만료된 세션은 유지하지 않음",
                actual = AutomationPolicy.shouldKeepNeoSessionAfterAutomation(
                    armed = true,
                    lastNeoForegroundAt = sessionStart,
                    completedAt = expired,
                ),
                expected = false,
            ),
            expectLong(
                name = "Gmail 중복 방지는 30초 설정이어도 2.5초로 제한",
                actual = AutomationPolicy.gmailDuplicateCooldownMillis(
                    AutomationSettings(cooldownSeconds = 30),
                ),
                expected = 2_500L,
            ),
            expectLong(
                name = "허용되지 않은 화면은 10초 안에 복귀 예약",
                actual = AutomationPolicy.FOREIGN_SCREEN_RECOVERY_MILLIS,
                expected = 10_000L,
            ),
            expectLong(
                name = "좌표 fallback ON이면 Gmail root 대기는 최대 1초",
                actual = AutomationPolicy.gmailWaitTimeoutMillis(
                    AutomationSettings(
                        detectionWindowSeconds = 10,
                        coordinateFallbackEnabled = true,
                    ),
                ),
                expected = 1_000L,
            ),
            expectLong(
                name = "좌표 fallback OFF이면 Gmail root 대기는 설정값 사용",
                actual = AutomationPolicy.gmailWaitTimeoutMillis(
                    AutomationSettings(
                        detectionWindowSeconds = 6,
                        coordinateFallbackEnabled = false,
                    ),
                ),
                expected = 6_000L,
            ),
            expectInt(
                name = "재시도 1회 설정이면 좌표 탭은 최대 2번",
                actual = AutomationPolicy.coordinateFallbackAttempts(
                    AutomationSettings(retryCount = 1),
                ),
                expected = 2,
            ),
            expectInt(
                name = "재시도 설정은 최대 3회로 제한",
                actual = AutomationPolicy.coordinateFallbackAttempts(
                    AutomationSettings(retryCount = 99),
                ),
                expected = 4,
            ),
            expectInt(
                name = "가로 화면에서는 Gmail 세로 기준 X 좌표를 확장",
                actual = AutomationPolicy.scaleConfiguredCoordinate(
                    x = 1404,
                    y = 202,
                    displayWidth = 2560,
                    displayHeight = 1600,
                ).x.toInt(),
                expected = 2246,
            ),
            expectInt(
                name = "가로 화면에서는 Gmail 세로 기준 Y 좌표를 축소",
                actual = AutomationPolicy.scaleConfiguredCoordinate(
                    x = 1404,
                    y = 202,
                    displayWidth = 2560,
                    displayHeight = 1600,
                ).y.toInt(),
                expected = 126,
            ),
        )
    }

    private fun expect(name: String, actual: Boolean, expected: Boolean): SelfTestResult {
        return SelfTestResult(
            name = name,
            passed = actual == expected,
            detail = "actual=$actual expected=$expected",
        )
    }

    private fun expectLong(name: String, actual: Long, expected: Long): SelfTestResult {
        return SelfTestResult(
            name = name,
            passed = actual == expected,
            detail = "actual=$actual expected=$expected",
        )
    }

    private fun expectInt(name: String, actual: Int, expected: Int): SelfTestResult {
        return SelfTestResult(
            name = name,
            passed = actual == expected,
            detail = "actual=$actual expected=$expected",
        )
    }
}
