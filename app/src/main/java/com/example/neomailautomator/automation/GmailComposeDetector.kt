package com.example.neomailautomator.automation

import android.view.accessibility.AccessibilityNodeInfo

data class ComposeDetectionResult(
    val isComposeScreen: Boolean,
    val hasSendButton: Boolean,
    val sendButtonCandidate: SendButtonCandidate?,
    val reasons: List<String>,
    val interestingViewIds: String,
)

class GmailComposeDetector {
    fun detect(root: AccessibilityNodeInfo?): ComposeDetectionResult {
        if (root == null) {
            return ComposeDetectionResult(
                isComposeScreen = false,
                hasSendButton = false,
                sendButtonCandidate = null,
                reasons = listOf("root node 없음"),
                interestingViewIds = "no-root",
            )
        }

        val isGmail = root.packageName?.toString() == GMAIL_PACKAGE
        val sendButton = AccessibilityNodeFinder.findSendButton(root)
        val hasComposeText = AccessibilityNodeFinder.hasComposeText(root)
        val hasComposeViewId = AccessibilityNodeFinder.hasComposeViewId(root)
        val hasEditableField = AccessibilityNodeFinder.visibleEditTextCount(root) > 0

        val reasons = buildList {
            if (isGmail) add("패키지 Gmail")
            if (sendButton != null) add("전송 버튼 후보")
            if (hasComposeText) add("작성 화면 텍스트/설명")
            if (hasComposeViewId) add("작성 화면 View ID")
            if (hasEditableField) add("입력 필드 존재")
        }

        val composeSignals = listOf(sendButton != null, hasComposeText, hasComposeViewId, hasEditableField)
            .count { it }
        val isCompose = isGmail && composeSignals >= 2 && (sendButton != null || hasEditableField)

        return ComposeDetectionResult(
            isComposeScreen = isCompose,
            hasSendButton = sendButton != null,
            sendButtonCandidate = sendButton,
            reasons = reasons,
            interestingViewIds = AccessibilityNodeFinder.interestingViewIdSummary(root),
        )
    }

    fun looksLikeBlockingOrFailureUi(root: AccessibilityNodeInfo?): Boolean {
        return AccessibilityNodeFinder.containsAnyNonEditableText(
            root = root,
            terms = listOf(
                "choose account",
                "add account",
                "permission",
                "sign in",
                "not sent",
                "couldn't send",
                "failed",
                "계정 선택",
                "계정 추가",
                "권한",
                "로그인",
                "전송하지 못",
                "보내지 못",
                "실패",
                "오류",
                "문제가 발생",
            ),
        )
    }

    companion object {
        const val GMAIL_PACKAGE = "com.google.android.gm"
    }
}
