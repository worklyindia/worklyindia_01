package com.worklyindia.aivoice

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Opt-in, read-only UI-tree bridge for explicit JARVIS screen-inspection requests.
 *
 * No events, node text, screenshots or window snapshots are persisted or transmitted.
 * This first phase deliberately exposes no tap/type/gesture API.
 */
class JarvisAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 250L
        }
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally do not retain or process event text. The tree is read only
        // on explicit caller request through readVisibleUiTree().
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Must be called on the main thread and only after an explicit screen-inspection
     * request. Returns bounded, non-editable visible labels; no coordinates or actions.
     */
    fun readVisibleUiTree(): JarvisUiTreeSnapshot {
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            "Accessibility UI tree must be read on the main thread."
        }
        val root = rootInActiveWindow
            ?: return JarvisUiTreeSnapshot(emptyList(), "No active window is available.")
        val entries = ArrayList<JarvisUiNode>(MAX_NODES)
        var truncated = false

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || entries.size >= MAX_NODES) {
                if (entries.size >= MAX_NODES) truncated = true
                return
            }
            if (depth > MAX_DEPTH) {
                truncated = true
                return
            }
            val className = node.className?.toString().orEmpty().take(120)
            val isPassword = node.isPassword
            val isEditable = node.isEditable
            val text = if (!isPassword && !isEditable) {
                (node.text?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() })
                    ?.let(JarvisUiTreePolicy::sanitizeLabel)
            } else null
            if (text != null) {
                entries += JarvisUiNode(
                    className = className,
                    label = text,
                    clickable = node.isClickable,
                    enabled = node.isEnabled
                )
            }
            for (index in 0 until node.childCount) {
                if (entries.size >= MAX_NODES) {
                    truncated = true
                    break
                }
                visit(node.getChild(index), depth + 1)
            }
        }

        try {
            visit(root, 0)
        } finally {
            root.recycle()
        }
        return JarvisUiTreeSnapshot(entries.toList(), if (truncated) "Snapshot was bounded; some nodes were omitted." else "")
    }

    companion object {
        private const val MAX_NODES = 250
        private const val MAX_DEPTH = 12
        @Volatile private var instance: JarvisAccessibilityService? = null

        /** Null means Accessibility is not currently enabled/connected. */
        fun connectedService(): JarvisAccessibilityService? = instance
    }
}

data class JarvisUiNode(
    val className: String,
    val label: String,
    val clickable: Boolean,
    val enabled: Boolean
)

data class JarvisUiTreeSnapshot(
    val nodes: List<JarvisUiNode>,
    val notice: String
)

internal object JarvisUiTreePolicy {
    fun sanitizeLabel(value: String): String? {
        val normalized = value.replace(Regex("[\\p{Cntrl}&&[^\\n\\t]]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(160)
        if (normalized.isBlank()) return null
        return normalized
    }
}
