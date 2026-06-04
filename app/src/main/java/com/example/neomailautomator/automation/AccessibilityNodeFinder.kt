package com.example.neomailautomator.automation

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

object AccessibilityNodeFinder {
    private val sendTerms = listOf("send", "보내기", "전송")
    private val excludedSendPhrases = listOf("send feedback", "feedback", "의견")

    fun findSendButton(root: AccessibilityNodeInfo?): SendButtonCandidate? {
        if (root == null) return null

        return flatten(root)
            .mapNotNull { node ->
                val score = scoreSendCandidate(node)
                if (score >= 7) SendButtonCandidate(node, score, safeNodeSummary(node)) else null
            }
            .sortedWith(
                compareByDescending<SendButtonCandidate> { it.score }
                    .thenByDescending { it.node.isClickable }
                    .thenByDescending { isButtonLike(it.node) }
            )
            .firstOrNull()
    }

    fun flatten(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (root == null) return emptyList()
        val result = ArrayList<AccessibilityNodeInfo>(64)
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            result.add(node)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(stack::add)
            }
        }
        return result
    }

    fun hasComposeText(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        return flatten(root).any { node ->
            val text = textualContent(node)
            text.contains("받는사람") ||
                text.contains("수신") ||
                text.contains("제목") ||
                text.contains("본문") ||
                text.contains("메일 작성") ||
                text.contains("compose") ||
                text.contains("subject") ||
                text == "to" ||
                text == "cc" ||
                text == "bcc" ||
                text.startsWith("to ") ||
                text.startsWith("cc ") ||
                text.startsWith("bcc ")
        }
    }

    fun hasComposeViewId(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        val idTerms = listOf("compose", "subject", "to", "recipient", "body", "send")
        return flatten(root).any { node ->
            val viewId = node.viewIdResourceName?.lowercase(Locale.US).orEmpty()
            idTerms.any { term -> viewId.contains(term) }
        }
    }

    fun visibleEditTextCount(root: AccessibilityNodeInfo?): Int {
        if (root == null) return 0
        return flatten(root).count { node ->
            node.isVisibleToUser && node.className?.toString()?.contains("EditText") == true
        }
    }

    fun performClickOnNodeOrClickableParent(node: AccessibilityNodeInfo?): Boolean {
        var current = node
        repeat(8) {
            if (current == null) return false
            if (current?.isEnabled == true && current?.isVisibleToUser == true && current?.isClickable == true) {
                return current?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            current = current?.parent
        }
        return false
    }

    fun interestingViewIdSummary(root: AccessibilityNodeInfo?, limit: Int = 20): String {
        if (root == null) return "no-root"
        return flatten(root)
            .mapNotNull { node ->
                val viewId = node.viewIdResourceName ?: return@mapNotNull null
                "${viewId.substringAfterLast('/')}:${node.className?.toString()?.substringAfterLast('.') ?: "View"}"
            }
            .distinct()
            .take(limit)
            .joinToString(", ")
            .ifBlank { "no-view-ids" }
    }

    fun containsAnyNonEditableText(root: AccessibilityNodeInfo?, terms: List<String>): Boolean {
        if (root == null) return false
        val normalizedTerms = terms.map { it.lowercase(Locale.US) }
        return flatten(root).any { node ->
            val className = node.className?.toString().orEmpty()
            val text = textualContent(node)
            node.isVisibleToUser &&
                !className.contains("EditText") &&
                normalizedTerms.any { text.contains(it) }
        }
    }

    private fun scoreSendCandidate(node: AccessibilityNodeInfo): Int {
        if (!node.isVisibleToUser || !node.isEnabled) return 0

        val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
        val description = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
        val combined = "$text $description".trim()
        val viewId = node.viewIdResourceName?.lowercase(Locale.US).orEmpty()

        if (excludedSendPhrases.any { combined.contains(it) }) return 0

        var score = 0
        if (sendTerms.any { combined == it }) score += 8
        if (sendTerms.any { combined.contains(it) }) score += 5
        if (viewId.endsWith(":id/send") || viewId.endsWith("/send")) score += 10
        if (viewId.contains("send")) score += 6
        if (isButtonLike(node)) score += 3
        if (node.isClickable) score += 3
        if (node.parent?.isClickable == true) score += 1
        return score
    }

    fun isButtonLike(node: AccessibilityNodeInfo): Boolean {
        val className = node.className?.toString().orEmpty()
        return className.contains("Button") || className.contains("ImageButton")
    }

    fun safeNodeSummary(node: AccessibilityNodeInfo): String {
        val viewId = node.viewIdResourceName ?: "no-id"
        val className = node.className?.toString()?.substringAfterLast('.') ?: "View"
        val description = node.contentDescription?.toString()?.trim()?.take(32)
        val safeDescription = when {
            description == null -> "no-desc"
            sendTerms.any { description.lowercase(Locale.US).contains(it) } -> description
            description.equals("discoverPens", ignoreCase = true) -> description
            description.equals("Connected pen count", ignoreCase = true) -> description
            else -> "redacted-desc"
        }
        return "id=$viewId class=$className clickable=${node.isClickable} bounds=${boundsSummary(node)} desc=$safeDescription"
    }

    fun boundsSummary(node: AccessibilityNodeInfo): String {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return "[${rect.left},${rect.top}][${rect.right},${rect.bottom}]"
    }

    private fun textualContent(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        return "$text $description".trim().lowercase(Locale.US)
    }
}

data class SendButtonCandidate(
    val node: AccessibilityNodeInfo,
    val score: Int,
    val summary: String,
)
