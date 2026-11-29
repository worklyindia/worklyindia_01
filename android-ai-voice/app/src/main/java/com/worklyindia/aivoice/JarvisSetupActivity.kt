package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** JARVIS configuration screen. Voice activation remains gated until its cloud pipeline is validated. */
class JarvisSetupActivity : Activity() {
    private lateinit var provider: Spinner
    private lateinit var apiKey: EditText
    private lateinit var keyStatus: TextView
    private lateinit var ttsModel: Spinner
    private lateinit var sttModel: Spinner
    private lateinit var ttsStatus: TextView
    private lateinit var sttStatus: TextView

    private val ink = 0xFFE6EDF7.toInt()
    private val muted = 0xFFAAB8CC.toInt()
    private val pageBackgroundColor = 0xFF1B293B.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF101827.toInt()
        window.navigationBarColor = 0xFF101827.toInt()
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::ttsModel.isInitialized) refreshModels()
    }

    private fun render() {
        val saved = JarvisSettingsStore.read(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackgroundColor)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        header.addView(TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(ink)
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(48)))
        header.addView(TextView(this).apply {
            text = "JARVIS Active · Setup"
            textSize = 19f
            setTextColor(ink)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(header)

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(section("1. AI Reply"))
        content.addView(hint("Local Qwen is disabled for JARVIS. Choose Groq or Google AI Studio · Gemini and save your own API key."))
        provider = Spinner(this).apply {
            adapter = ArrayAdapter(this@JarvisSetupActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Groq", "Google AI Studio · Gemini"))
            setSelection(if (saved.provider == "gemini") 1 else 0)
        }
        content.addView(provider, match())
        apiKey = EditText(this).apply {
            hint = if (saved.apiKey.isBlank()) "Enter API key" else "Enter a new API key"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(muted)
        }
        content.addView(apiKey, match())
        keyStatus = hint(if (saved.apiKey.isBlank()) "No API key saved." else "API key saved securely · ${saved.provider.uppercase()} · ••••••••••••")
        content.addView(keyStatus)
        content.addView(hint("Saved keys stay encrypted in Android Keystore. Leave the field blank to keep the saved key; enter a new key to replace it."))
        content.addView(button("Save AI settings") { saveKey() }, match())

        content.addView(section("2. Text To Voice"))
        content.addView(hint("Choose a downloaded JARVIS-compatible model: iTantra VITS, Indic Tiny TTS or Kokoro-82M."))
        ttsModel = Spinner(this)
        content.addView(ttsModel, match())
        ttsStatus = hint("Downloaded languages for the selected model will appear here.")
        content.addView(ttsStatus)
        content.addView(button("Select downloaded Text To Voice languages") {
            showDownloadedLanguages(isStt = false)
        }, match())

        content.addView(section("3. Voice To Text"))
        content.addView(hint("Select the downloaded speech recognition model."))
        sttModel = Spinner(this)
        content.addView(sttModel, match())
        sttStatus = hint("Downloaded languages for the selected model will appear here.")
        content.addView(sttStatus)
        content.addView(button("Select downloaded Voice To Text languages") {
            showDownloadedLanguages(isStt = true)
        }, match())

        content.addView(section("4. JARVIS status"))
        content.addView(hint("JARVIS home screen and setup have been restored. Background voice activation is kept disabled until the cloud AI and downloaded speech-model pipeline is integrated and device-tested."))
        content.addView(button("Active JARVIS") {
            AlertDialog.Builder(this)
                .setTitle("JARVIS activation unavailable")
                .setMessage("The home screen and setup are restored. Voice activation will be enabled after the JARVIS service is safely integrated and tested on your phone.")
                .setPositiveButton("OK", null)
                .show()
        }, match())

        content.addView(section("5. AI Voice Call"))
        content.addView(hint("Open the existing Workly India AI Voice Call page. Sign in to your Workly India account if asked. This opens the website call page; it does not enable background Hey ChatWork listening."))
        content.addView(button("Open AI Voice Call") {
            val callUri = android.net.Uri.parse("https://worklyindia.devs.surf/ai-voice-call")
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, callUri))
            }.onFailure {
                Toast.makeText(this, "Could not open the AI Voice Call page.", Toast.LENGTH_LONG).show()
            }
        }, match())
        setContentView(root)
        refreshModels()
    }

    private fun refreshModels() {
        val manager = SpeechPackDownloadManager(this)
        val ttsChoices = listOf(
            "iTantra VITS · Gujarati" to SpeechModelCatalog.itantraVits("gu"),
            "iTantra VITS · Hindi" to SpeechModelCatalog.itantraVits("hi"),
            "iTantra VITS · English" to SpeechModelCatalog.itantraVits("en"),
            "Indic Tiny TTS · Gujarati" to SpeechModelCatalog.indicTinyTts("gu"),
            "Indic Tiny TTS · Hindi" to SpeechModelCatalog.indicTinyTts("hi"),
            "Indic Tiny TTS · English" to SpeechModelCatalog.indicTinyTts("en"),
            "Kokoro-82M · Hindi & English" to SpeechModelCatalog.kokoro82m()
        ).filter { runCatching { manager.snapshot(it.second).state == SpeechPackDownloadManager.State.COMPLETE }.getOrDefault(false) }
        val sttChoices = listOf(
            "IndicConformer · Gujarati" to SpeechModelCatalog.indicConformer("gu"),
            "IndicConformer · Hindi" to SpeechModelCatalog.indicConformer("hi"),
            "IndicConformer · English" to SpeechModelCatalog.indicConformer("en")
        ).filter { runCatching { manager.snapshot(it.second).state == SpeechPackDownloadManager.State.COMPLETE }.getOrDefault(false) }

        ttsModel.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            if (ttsChoices.isEmpty()) listOf("No downloaded TTS model") else ttsChoices.map { it.first })
        ttsModel.isEnabled = ttsChoices.isNotEmpty()
        sttModel.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            if (sttChoices.isEmpty()) listOf("No downloaded model available") else sttChoices.map { it.first })
        sttModel.isEnabled = sttChoices.isNotEmpty()
        ttsStatus.text = if (ttsChoices.isEmpty()) "No complete downloaded language pack found for the selected TTS model." else
            "Downloaded: " + ttsChoices.joinToString { it.first }
        sttStatus.text = if (sttChoices.isEmpty()) "No complete downloaded IndicConformer language packs found." else
            "Downloaded: " + sttChoices.joinToString { it.first }
    }

    private fun showDownloadedLanguages(isStt: Boolean) {
        val choices = if (isStt) {
            listOf("Gujarati" to SpeechModelCatalog.indicConformer("gu"), "Hindi" to SpeechModelCatalog.indicConformer("hi"),
                "English" to SpeechModelCatalog.indicConformer("en"))
        } else {
            listOf("Gujarati" to SpeechModelCatalog.itantraVits("gu"), "Hindi" to SpeechModelCatalog.itantraVits("hi"),
                "English" to SpeechModelCatalog.itantraVits("en"))
        }
        val manager = SpeechPackDownloadManager(this)
        val ready = choices.filter { runCatching { manager.snapshot(it.second).state == SpeechPackDownloadManager.State.COMPLETE }.getOrDefault(false) }
        if (ready.isEmpty()) {
            Toast.makeText(this, "No complete downloaded language pack found. Open AI Model Downloads first.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this).setTitle(if (isStt) "Downloaded Voice To Text languages" else "Downloaded Text To Voice languages")
            .setItems(ready.map { it.first }.toTypedArray(), null).setPositiveButton("OK", null).show()
    }

    private fun saveKey() {
        val selected = if (provider.selectedItemPosition == 1) "gemini" else "groq"
        runCatching { JarvisSettingsStore.save(this, selected, apiKey.text?.toString().orEmpty()) }
            .onSuccess {
                apiKey.setText("")
                val config = JarvisSettingsStore.read(this)
                keyStatus.text = if (config.apiKey.isBlank()) "No API key saved." else
                    "API key saved securely · ${config.provider.uppercase()} · ••••••••••••"
                Toast.makeText(this, "JARVIS AI settings saved.", Toast.LENGTH_SHORT).show()
            }
            .onFailure { Toast.makeText(this, it.message ?: "Could not save settings.", Toast.LENGTH_LONG).show() }
    }

    private fun section(value: String) = TextView(this).apply {
        text = value; textSize = 17f; setTextColor(ink)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(8))
    }
    private fun hint(value: String) = TextView(this).apply {
        text = value; textSize = 13f; setTextColor(muted); setPadding(0, dp(4), 0, dp(8))
    }
    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; setOnClickListener { action() }
    }
    private fun match() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
