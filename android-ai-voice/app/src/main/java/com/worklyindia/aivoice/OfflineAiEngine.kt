package com.worklyindia.aivoice

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.io.File

/**
 * On-device Qwen GGUF inference through the pinned llama.cpp Android native build.
 * Call loadModel/generate from a background executor, never the Android main thread.
 */
class OfflineAiEngine {
    companion object {
        const val MIN_VALID_MODEL_BYTES = 400_000_000L
        const val MIN_RUNTIME_FREE_RAM_BYTES = 512L * 1024L * 1024L
        // The JNI runtime owns one process-wide llama model. Keep Kotlin state and
        // lifecycle operations process-wide too, so a model test cannot leave a
        // different Activity believing that an unloaded native model is still ready.
        private val processLock = Any()
        @Volatile private var loadedModelPath: String? = null
        @Volatile private var runtimeContext: Context? = null
    }

    val isLoaded: Boolean get() = loadedModelPath != null
    private val nativeAvailable = runCatching { System.loadLibrary("worklyllama") }.isSuccess
    @Volatile private var partialResponseListener: ((String) -> Unit)? = null

    @Suppress("unused")
    private fun onNativeToken(value: String) {
        partialResponseListener?.invoke(value)
    }

    fun loadModel(file: File, context: Context? = null): Boolean = synchronized(processLock) {
        check(nativeAvailable) { "The offline AI native engine is not available in this app build." }
        if (!file.isFile || file.length() < MIN_VALID_MODEL_BYTES) {
            throw IllegalStateException("The offline AI model file is missing or incomplete.")
        }
        // Release the E5 ONNX session before loading a multi-GB local LLM.
        // The two runtimes must not compete for memory on 6 GB handsets.
        JarvisSemanticRuntime.close()
        // Drop reclaimable Java/native caches before mapping the multi-GB GGUF.
        // The weights are memory-mapped by llama.cpp (no mlock), so Android may
        // reclaim clean pages under pressure instead of pinning the whole model.
        runCatching { System.gc(); System.runFinalization() }
        if (context != null) {
            val failure = runtimeBudgetFailure(context)
            check(failure == null) { failure ?: "Local model runtime budget is unavailable." }
        }
        val loaded = nativeLoadModel(file.absolutePath)
        loadedModelPath = if (loaded) file.absolutePath else null
        runtimeContext = if (loaded) context?.applicationContext else null
        loaded
    }

    fun generate(prompt: String, onPartial: (String) -> Unit = {}): String = synchronized(processLock) {
        check(loadedModelPath != null) { "Load the offline AI model first." }
        require(prompt.isNotBlank()) { "Enter a message first." }
        runtimeContext?.let { context ->
            val failure = runtimeBudgetFailure(context)
            if (failure != null) {
                // A loaded multi-GB model must not remain resident when Android
                // reports low headroom or severe thermal pressure on a 6 GB phone.
                runCatching { nativeUnloadModel() }
                loadedModelPath = null
                runtimeContext = null
                partialResponseListener = null
                runCatching { System.gc(); System.runFinalization() }
                throw IllegalStateException(
                    "$failure The local Qwen model was unloaded to protect ChatWork and Android."
                )
            }
        }
        partialResponseListener = onPartial
        try {
            // Qwen3-4B needs enough generation room to finish its answer after prompt processing.
            // The native engine uses a 1024-token context and enforces its own prompt bound.
            val result = nativeGenerate(prompt.trim().take(1800), 192).trim()
            check(result.isNotEmpty()) { "The model returned an empty response. Try a shorter message or reload the model." }
            result
        } finally {
            partialResponseListener = null
        }
    }

    fun unload() = synchronized(processLock) {
        if (loadedModelPath != null) nativeUnloadModel()
        loadedModelPath = null
        runtimeContext = null
        // Let Android reclaim memory-mapped pages after the native model is freed.
        runCatching { System.gc() }
    }

    private external fun nativeLoadModel(modelPath: String): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int): String
    private external fun nativeUnloadModel()
}
