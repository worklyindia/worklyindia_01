package com.worklyindia.aivoice

import android.content.Context

/** Explicit, default-off controls for optional diagnostic metadata sharing. */
object JarvisPrivacyControls {
    private const val PREFS = "chatwork_privacy_controls"
    private const val KEY_DIAGNOSTICS = "share_diagnostic_metadata"
    private const val KEY_API_VAULT_SYNC = "api_vault_cloud_sync_enabled"
    private const val KEY_CLOUD_SCREEN_ANALYSIS = "cloud_screen_analysis_enabled"

    fun isDiagnosticsSharingEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DIAGNOSTICS, false)

    fun setDiagnosticsSharingEnabled(context: Context, enabled: Boolean) {
        check(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DIAGNOSTICS, enabled).commit()
        ) { "Could not save the diagnostics privacy setting." }
    }

    fun isApiVaultSyncEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_API_VAULT_SYNC, false)

    fun setApiVaultSyncEnabled(context: Context, enabled: Boolean) {
        check(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_API_VAULT_SYNC, enabled).commit()
        ) { "Could not save the cloud API vault privacy setting." }
    }

    fun isCloudScreenAnalysisEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CLOUD_SCREEN_ANALYSIS, false)

    fun setCloudScreenAnalysisEnabled(context: Context, enabled: Boolean) {
        check(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_CLOUD_SCREEN_ANALYSIS, enabled).commit()
        ) { "Could not save the cloud screen-analysis privacy setting." }
    }

    /** Pure policy seams for tests and every upload path. */
    fun mayUploadDiagnostics(optedIn: Boolean): Boolean = optedIn
    fun maySyncApiVault(optedIn: Boolean): Boolean = optedIn
    fun maySendScreenEvidenceToCloud(hasScreenEvidence: Boolean, optedIn: Boolean): Boolean =
        hasScreenEvidence && optedIn
    fun mustKeepScreenEvidenceOnDevice(hasScreenEvidence: Boolean, optedIn: Boolean): Boolean =
        hasScreenEvidence && !optedIn
}
