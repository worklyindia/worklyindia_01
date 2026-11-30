package com.worklyindia.aivoice

import android.graphics.Bitmap
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Minimal Android assistant-role integration.
 * Assist data and screenshots are received only for the active system assistant session.
 * This implementation deliberately does not persist or upload screen content.
 */
class ChatWorkVoiceInteractionService : VoiceInteractionService()

class ChatWorkVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        ChatWorkVoiceInteractionSession(this)
}

private class ChatWorkVoiceInteractionSession(
    service: VoiceInteractionSessionService
) : VoiceInteractionSession(service) {
    private var assistTextAvailable = false
    private var screenshotAvailable = false

    override fun onCreateContentView(): View {
        val context = window?.window?.context ?: return TextView(this@ChatWorkVoiceInteractionSession.context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 24, 32, 24)
            setBackgroundColor(0xF01B1B1B.toInt())
            addView(TextView(context).apply {
                text = "JARVIS"
                textSize = 22f
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = "Android assistant is ready. Screen text: ${if (assistTextAvailable) "received" else "not shared"}. Screenshot: ${if (screenshotAvailable) "received" else "not shared"}."
                textSize = 14f
                setTextColor(0xFFE0E0E0.toInt())
                gravity = Gravity.CENTER
                setPadding(0, 12, 0, 0)
            })
        }
    }

    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        // Android supplies this only when the user enables the corresponding assistant access.
        // Keep the data transient: no transcript, URL, or screen text is saved or uploaded.
        assistTextAvailable = structure != null && structure.windowNodeCount > 0
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        // The system-provided bitmap is intentionally not persisted or transmitted.
        screenshotAvailable = screenshot != null && !screenshot.isRecycled
    }
}
