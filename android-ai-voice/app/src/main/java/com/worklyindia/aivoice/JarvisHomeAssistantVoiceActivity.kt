package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.TextView
import org.json.JSONObject

/**
 * Voice-launched Home Assistant action confirmation.
 * The user sees the exact entity and service before any external write occurs.
 */
class JarvisHomeAssistantVoiceActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply {
            textSize = 17f
            setPadding(28, 36, 28, 36)
            text = "Reviewing Home Assistant command…"
        }
        setContentView(status)

        val domain = intent.getStringExtra(EXTRA_DOMAIN).orEmpty()
        val service = intent.getStringExtra(EXTRA_SERVICE).orEmpty()
        val entityId = intent.getStringExtra(EXTRA_ENTITY).orEmpty()
        if (!domain.matches(ID) || !service.matches(ID) || !entityId.matches(ENTITY_ID) ||
            entityId.substringBefore('.') != domain
        ) {
            status.text = "Home Assistant command is invalid. No action was performed."
            return
        }
        val connection = JarvisHomeAssistantStore.load(this)
        if (connection == null) {
            status.text = "Home Assistant is not paired. Open Assistant Tools → Home Assistant first."
            return
        }
        if ("$domain.$service" !in connection.allowedServices) {
            status.text = "The service $domain.$service is not in your Home Assistant allow-list. No action was performed."
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Confirm Smart Home action")
            .setMessage("Run Home Assistant service $domain.$service for $entityId?")
            .setNegativeButton("Cancel") { _, _ ->
                status.text = "Cancelled. No Home Assistant action was performed."
                finishAfterDelay()
            }
            .setPositiveButton("Confirm and run") { _, _ -> runConfirmed(connection, domain, service, entityId) }
            .setOnCancelListener {
                status.text = "Cancelled. No Home Assistant action was performed."
                finishAfterDelay()
            }
            .show()
    }

    private fun runConfirmed(
        connection: JarvisHomeAssistantStore.Connection,
        domain: String,
        service: String,
        entityId: String
    ) {
        status.text = "Running $domain.$service for $entityId…"
        Thread({
            val result = runCatching {
                JarvisHomeAssistantClient(
                    baseEndpoint = connection.endpoint,
                    accessToken = { connection.token },
                    allowedServices = connection.allowedServices,
                    confirmSensitiveWrite = { _, _, _ -> true }
                ).callService(domain, service, JSONObject().put("entity_id", entityId))
            }
            runOnUiThread {
                status.text = result.fold(
                    { "Home Assistant accepted $domain.$service for $entityId (HTTP " + it.statusCode + ")." },
                    { "Home Assistant action failed: " + (it.message ?: "Unknown error") }
                )
            }
        }, "JARVIS-home-assistant-write").start()
    }

    private fun finishAfterDelay() {
        status.postDelayed({ finish() }, 900L)
    }

    companion object {
        const val EXTRA_DOMAIN = "jarvis_ha_domain"
        const val EXTRA_SERVICE = "jarvis_ha_service"
        const val EXTRA_ENTITY = "jarvis_ha_entity"
        private val ID = Regex("[a-z][a-z0-9_]{0,63}")
        private val ENTITY_ID = Regex("[a-z][a-z0-9_]{0,63}\\.[a-z0-9_]{1,128}")
    }
}
