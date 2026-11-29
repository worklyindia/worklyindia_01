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

    fun tapScreen(xRatio: Float, yRatio: Float): Boolean {
        val bounds = android.graphics.Rect()
        val root = rootInActiveWindow ?: return false
        return try {
            root.getBoundsInScreen(bounds)
            if (bounds.width() <= 0 || bounds.height() <= 0) return false
            val x = bounds.left + (bounds.width() * xRatio.coerceIn(0f, 1f)).toInt()
            val y = bounds.top + (bounds.height() * yRatio.coerceIn(0f, 1f)).toInt()
            val path = android.graphics.Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            val gesture = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 80))
                .build()
            dispatchGesture(gesture, null, null)
        } finally { root.recycle() }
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
        if (target.isNotBlank() && (label == target || label.contains(target))) {
            var candidate: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            while (candidate != null) {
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
