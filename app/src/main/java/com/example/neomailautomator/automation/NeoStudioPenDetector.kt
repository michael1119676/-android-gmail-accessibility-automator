package com.example.neomailautomator.automation

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

data class PenNodeCandidate(
    val node: AccessibilityNodeInfo,
    val summary: String,
)

data class NeoStudioPenState(
    val connected: Boolean,
    val disconnectedNotice: Boolean,
    val searching: Boolean,
    val penUiVisible: Boolean,
    val statusButton: PenNodeCandidate?,
    val connectButton: PenNodeCandidate?,
    val registerButton: PenNodeCandidate?,
    val summary: String,
) {
    val needsRecovery: Boolean
        get() = disconnectedNotice || searching || connectButton != null || (registerButton != null && !connected)
}

class NeoStudioPenDetector {
    fun detect(root: AccessibilityNodeInfo?): NeoStudioPenState {
        val nodes = AccessibilityNodeFinder.flatten(root).filter { it.isVisibleToUser }

        if (nodes.isEmpty()) {
            return NeoStudioPenState(
                connected = false,
                disconnectedNotice = false,
                searching = false,
                penUiVisible = false,
                statusButton = null,
                connectButton = null,
                registerButton = null,
                summary = "root 없음",
            )
        }

        val disconnectedNotice = nodes.any { node ->
            val text = textualContent(node)
            text.contains("펜 연결이 끊어") ||
                text.contains("연결이 끊어졌") ||
                text.contains("pen disconnected")
        }
        val searching = nodes.any { node ->
            val text = textualContent(node)
            text.contains("스마트펜 검색 중") ||
                text.contains("스마트펜을 검색 중") ||
                (text.contains("smart") && text.contains("search"))
        }
        val penUiVisible = disconnectedNotice || searching || nodes.any { node ->
            val text = textualContent(node)
            text.contains("펜 등록") ||
                text.contains("스마트펜") ||
                text.contains("smartpen") ||
                text.contains("smart pen")
        }

        val connected = nodes.any { node ->
            val text = visibleText(node)
            val bounds = boundsOf(node)
            bounds.top in 80..360 &&
                bounds.left < 380 &&
                (text == "1" || text == "1/1" || text.contains("1/1"))
        }

        val statusButton = findStatusButton(nodes)
        val connectButton = findActionButton(nodes, primaryText = "연결", englishText = "connect")
        val registerButton = if (penUiVisible && !searching) {
            findActionButton(nodes, primaryText = "등록", englishText = "register")
        } else {
            null
        }

        val summary = buildList {
            add("connected=$connected")
            add("disconnected=$disconnectedNotice")
            add("searching=$searching")
            add("penUi=$penUiVisible")
            if (statusButton != null) add("status=${statusButton.summary}")
            if (connectButton != null) add("connect=${connectButton.summary}")
            if (registerButton != null) add("register=${registerButton.summary}")
        }.joinToString(" / ")

        return NeoStudioPenState(
            connected = connected,
            disconnectedNotice = disconnectedNotice,
            searching = searching,
            penUiVisible = penUiVisible,
            statusButton = statusButton,
            connectButton = connectButton,
            registerButton = registerButton,
            summary = summary,
        )
    }

    private fun findStatusButton(nodes: List<AccessibilityNodeInfo>): PenNodeCandidate? {
        return nodes
            .mapNotNull { node ->
                val text = textualContent(node)
                val bounds = boundsOf(node)
                val explicitStatusButton = text.contains("discoverpens") ||
                    text.contains("connected pen count")
                val topLeftButton = bounds.top in 80..360 &&
                    bounds.left < 360 &&
                    node.isClickable &&
                    AccessibilityNodeFinder.isButtonLike(node)

                val score = when {
                    explicitStatusButton && node.isClickable -> 20
                    explicitStatusButton -> 16
                    topLeftButton -> 8
                    else -> 0
                }
                if (score == 0) {
                    null
                } else {
                    clickableCandidate(node)?.let { target ->
                        score to PenNodeCandidate(target, safePenSummary(target))
                    }
                }
            }
            .sortedWith(compareByDescending<Pair<Int, PenNodeCandidate>> { it.first })
            .firstOrNull()
            ?.second
    }

    private fun findActionButton(
        nodes: List<AccessibilityNodeInfo>,
        primaryText: String,
        englishText: String,
    ): PenNodeCandidate? {
        return nodes
            .mapNotNull { node ->
                val text = visibleText(node)
                val allText = textualContent(node)
                val bounds = boundsOf(node)

                if (text == "취소" || allText == "cancel") return@mapNotNull null
                if (allText.contains("연결이 끊어")) return@mapNotNull null

                val exact = text == primaryText || allText == englishText
                val directLabel = allText == primaryText.lowercase(Locale.KOREA) ||
                    allText == englishText.lowercase(Locale.US)
                val weakEnglish = englishText == "connect" &&
                    allText.contains("connect") &&
                    !allText.contains("connected")

                val score = buildScore(
                    exact = exact || directLabel,
                    weakMatch = weakEnglish,
                    buttonLike = AccessibilityNodeFinder.isButtonLike(node),
                    clickable = node.isClickable || node.parent?.isClickable == true,
                    bottomHalf = bounds.top > 1_200,
                )

                if (score < 9) {
                    null
                } else {
                    clickableCandidate(node)?.let { target ->
                        score to PenNodeCandidate(target, safePenSummary(target))
                    }
                }
            }
            .sortedWith(
                compareByDescending<Pair<Int, PenNodeCandidate>> { it.first }
                    .thenByDescending { boundsOf(it.second.node).top }
            )
            .firstOrNull()
            ?.second
    }

    private fun buildScore(
        exact: Boolean,
        weakMatch: Boolean,
        buttonLike: Boolean,
        clickable: Boolean,
        bottomHalf: Boolean,
    ): Int {
        var score = 0
        if (exact) score += 10
        if (weakMatch) score += 5
        if (buttonLike) score += 3
        if (clickable) score += 3
        if (bottomHalf) score += 2
        return score
    }

    private fun clickableCandidate(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(8) {
            val candidate = current ?: return null
            if (candidate.isEnabled && candidate.isVisibleToUser && candidate.isClickable) {
                return candidate
            }
            current = candidate.parent
        }
        return null
    }

    private fun safePenSummary(node: AccessibilityNodeInfo): String {
        val className = node.className?.toString()?.substringAfterLast('.') ?: "View"
        val text = visibleText(node)
        val safeText = when (text) {
            "연결", "등록", "discoverPens", "Connected pen count" -> text
            else -> if (text.matches(Regex("""\d(/\d)?"""))) text else "redacted"
        }
        return "class=$className text=$safeText clickable=${node.isClickable} bounds=${AccessibilityNodeFinder.boundsSummary(node)}"
    }

    private fun visibleText(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString()?.trim().orEmpty()
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        return text.ifBlank { description }
    }

    private fun textualContent(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        return "$text $description".trim().lowercase(Locale.US)
    }

    private fun boundsOf(node: AccessibilityNodeInfo): Rect {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect
    }
}
