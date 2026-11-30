package com.worklyindia.aivoice

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import java.util.Locale

/**
 * User-enabled on-device UI control. Screen nodes are inspected only in response
 * to a spoken command and are never persisted or transmitted.
 */
class ChatWorkMobileControlService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        MobileControlServiceRegistry.service = this
    }

    override fun onDestroy() {
        if (MobileControlServiceRegistry.service === this) MobileControlServiceRegistry.service = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Do not inspect, retain, log, or transmit background accessibility events.
    }

    override fun onInterrupt() {}

    fun scrollCurrentScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        return try { scrollNode(root, forward) } finally { root.recycle() }
    }

    fun clickVisibleText(target: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return try { clickMatchingNode(root, normalize(target)) } finally { root.recycle() }
    }

    fun setTextInFocusedField(value: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return try { setTextInNode(root, value) } finally { root.recycle() }
    }

    fun tapScreen(xRatio: Float, yRatio: Float): Boolean =
        dispatchScreenGesture(xRatio, yRatio, xRatio, yRatio, 80L)


    /** Returns a bounded, local-only summary of the currently visible UI. */
    fun describeActiveScreen(maxNodes: Int = 90): String {
        val root = rootInActiveWindow ?: return "No active app window is available."
        return try {
            val lines = mutableListOf<String>()
            val windowBounds = Rect()
            root.getBoundsInScreen(windowBounds)
            lines.add("Active window bounds: [${windowBounds.left},${windowBounds.top},${windowBounds.right},${windowBounds.bottom}], size=${windowBounds.width()}x${windowBounds.height()}. Gesture coordinates must be normalized to this window.")
            collectVisibleNodes(root, lines, 0, maxNodes.coerceIn(1, 150))
            if (lines.size <= 1) "The active screen exposes no readable accessibility labels. " + lines.first()
            else lines.joinToString("\n").take(9000)
        } finally { root.recycle() }
    }

    private fun collectVisibleNodes(
        node: AccessibilityNodeInfo,
        lines: MutableList<String>,
        depth: Int,
        maxNodes: Int
    ) {
        if (lines.size >= maxNodes || depth > 18 || !node.isVisibleToUser) return
        val label = listOfNotNull(
            node.text?.toString()?.takeIf { it.isNotBlank() },
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        ).joinToString(" ").replace(Regex("\\s+"), " ").take(180)
        if (label.isNotBlank() && !node.isPassword) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val flags = buildList {
                if (node.isClickable) add("clickable")
                if (node.isEditable && !node.isPassword) add("editable")
                if (node.isScrollable) add("scrollable")
                if (node.isCheckable) add("checkable")
                if (node.isChecked) add("checked")
            }.joinToString(",")
            lines.add("${"  ".repeat(depth.coerceAtMost(8))}${if (flags.isBlank()) "text" else flags}: $label [${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]")
        }
        for (index in 0 until node.childCount) {
            if (lines.size >= maxNodes) break
            val child = node.getChild(index) ?: continue
            try { collectVisibleNodes(child, lines, depth + 1, maxNodes) }
            finally { child.recycle() }
        }
    }

    fun swipeScreen(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long = 350L): Boolean =
        dispatchScreenGesture(fromX, fromY, toX, toY, durationMs.coerceIn(80L, 1500L))

    fun longPressScreen(x: Float, y: Float, durationMs: Long = 750L): Boolean =
        dispatchScreenGesture(x, y, x, y, durationMs.coerceIn(500L, 2000L))

    fun dragScreen(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long = 650L): Boolean =
        dispatchScreenGesture(fromX, fromY, toX, toY, durationMs.coerceIn(250L, 2000L))

    private fun dispatchScreenGesture(
        fromXRatio: Float, fromYRatio: Float, toXRatio: Float, toYRatio: Float, durationMs: Long
    ): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val bounds = Rect()
            root.getBoundsInScreen(bounds)
            if (bounds.width() <= 0 || bounds.height() <= 0) return false
            fun px(ratio: Float, start: Int, size: Int) =
                (start + size * ratio.coerceIn(0f, 1f)).toFloat()
            val startX = px(fromXRatio, bounds.left, bounds.width())
            val startY = px(fromYRatio, bounds.top, bounds.height())
            val endX = px(toXRatio, bounds.left, bounds.width())
            val endY = px(toYRatio, bounds.top, bounds.height())

            // Fail closed when a touch path crosses a visibly labelled high-impact control.
            // This protects coordinate taps/swipes/drags as well as text-based taps.
            for (sample in 0..4) {
                val fraction = sample / 4f
                val sampleX = (startX + (endX - startX) * fraction).toInt()
                val sampleY = (startY + (endY - startY) * fraction).toInt()
                if (hasSensitiveOrUnlabelledControlAt(root, sampleX, sampleY, bounds)) return false
            }

            val path = android.graphics.Path().apply {
                moveTo(startX, startY)
                if (startX == endX && startY == endY) lineTo(startX + 1f, startY + 1f)
                else lineTo(endX, endY)
            }
            val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, durationMs)
            dispatchGesture(
                android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build(),
                null,
                null
            )
        } finally { root.recycle() }
    }

    /**
     * Fail closed for icon-only clickable controls too. If a coordinate gesture
     * intersects a compact clickable node with no trustworthy label, we cannot
     * prove it is harmless, so the user must operate it manually.
     */
    private fun hasSensitiveOrUnlabelledControlAt(
        node: AccessibilityNodeInfo,
        x: Int,
        y: Int,
        windowBounds: Rect
    ): Boolean {
        if (!node.isVisibleToUser) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.contains(x, y)) {
            val label = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
                node.hintText?.toString(),
                node.viewIdResourceName
            ).joinToString(" ").trim()
            val compactControl = bounds.width() < windowBounds.width() * 0.85f &&
                bounds.height() < windowBounds.height() * 0.85f
            if (isSensitiveControlLabel(label)) return true
            if (node.isClickable && label.isBlank() && compactControl) return true
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val blocked = try {
                hasSensitiveOrUnlabelledControlAt(child, x, y, windowBounds)
            } finally { child.recycle() }
            if (blocked) return true
        }
        return false
    }

    private fun hasSensitiveControlAt(
        node: AccessibilityNodeInfo,
        x: Int,
        y: Int
    ): Boolean {
        if (!node.isVisibleToUser) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.contains(x, y)) return false

        val label = listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString(),
            node.hintText?.toString(),
            node.viewIdResourceName
        ).joinToString(" ")
        if (isSensitiveControlLabel(label)) return true

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val blocked = try { hasSensitiveControlAt(child, x, y) } finally { child.recycle() }
            if (blocked) return true
        }
        return false
    }

    private fun isSensitiveControlLabel(value: String): Boolean {
        val label = normalize(value)
        val terms = listOf(
            "send", "submit", "pay", "payment", "purchase", "buy", "transfer", "delete",
            "remove", "confirm", "publish", "post", "share", "install", "uninstall",
            "allow", "grant", "password", "security", "permission", "checkout",
            "withdraw", "place order", "otp", "verification code", "one time password", "pin code",
            "clear all", "clear memory", "erase", "reset", "cancel reminder",
            "भेजें", "भेजो", "हटाएं", "मिटाएं", "खरीदें", "भुगतान", "पुष्टि", "पासवर्ड", "ओटीपी", "पिन",
            "મોકલો", "કાઢી નાખો", "ચુકવણી", "ખરીદો", "મંજૂરી", "પુષ્ટિ", "પાસવર્ડ", "ઓટીપી", "પિન"
        )
        return terms.any { label.contains(normalize(it)) }
    }

    private fun scrollNode(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        if (node.isScrollable) {
            val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (node.performAction(action)) return true
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val did = try { scrollNode(child, forward) } finally { child.recycle() }
            if (did) return true
        }
        return false
    }

    private fun clickMatchingNode(node: AccessibilityNodeInfo, target: String): Boolean {
        val label = normalize(listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).joinToString(" "))
        if (target.isNotBlank() && (label == target || label.contains(target)) &&
            !isSensitiveControlLabel(label)) {
            var candidate: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            while (candidate != null) {
                val candidateLabel = listOfNotNull(
                    candidate.text?.toString(),
                    candidate.contentDescription?.toString(),
                    candidate.hintText?.toString(),
                    candidate.viewIdResourceName
                ).joinToString(" ")
                if (isSensitiveControlLabel(candidateLabel)) {
                    candidate.recycle()
                    return false
                }
                if (candidate.isClickable && candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    candidate.recycle()
                    return true
                }
                val parent = candidate.parent
                candidate.recycle()
                candidate = parent
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val did = try { clickMatchingNode(child, target) } finally { child.recycle() }
            if (did) return true
        }
        return false
    }

    private fun setTextInNode(node: AccessibilityNodeInfo, value: String): Boolean {
        if (node.isFocused && node.isEditable && !node.isPassword) {
            val fieldLabel = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
                node.hintText?.toString(),
                node.viewIdResourceName
            ).joinToString(" ")
            if (isSensitiveControlLabel(fieldLabel)) return false
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
            return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val did = try { setTextInNode(child, value) } finally { child.recycle() }
            if (did) return true
        }
        return false
    }

    private fun normalize(value: String) = value.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    companion object {
        fun enabled(context: android.content.Context): Boolean {
            val enabledServices = android.provider.Settings.Secure.getString(
                context.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val component = context.packageName + "/" + ChatWorkMobileControlService::class.java.name
            return enabledServices.split(':').any { it.equals(component, ignoreCase = true) }
        }
    }
}
