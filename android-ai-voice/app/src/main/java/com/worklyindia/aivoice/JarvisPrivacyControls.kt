package com.worklyindia.aivoice

import android.content.Context

/** Explicit, default-off controls for optional diagnostic metadata sharing. */
object JarvisPrivacyControls {
    private const val PREFS = "chatwork_privacy_controls"
    private const val KEY_DIAGNOSTICS = "share_diagnostic_metadata"

    fun isDiagnosticsSharingEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DIAGNOSTICS, false)

    fun setDiagnosticsSharingEnabled(context: Context, enabled: Boolean) {
        check(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DIAGNOSTICS, enabled).commit()
        ) { "Could not save the diagnostics privacy setting." }
    }

    /** Pure policy seam for tests and every diagnostics upload path. */
    fun mayUploadDiagnostics(optedIn: Boolean): Boolean = optedIn
}
