package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.util.Locale

/** User-controlled HTTPS MCP trust, bearer token storage, discovery and allow-list UI. */
class JarvisMcpSettingsActivity : Activity() {
    private lateinit var endpointInput: EditText
    private lateinit var toolsInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var oauthAuthorizationInput: EditText
    private lateinit var oauthTokenEndpointInput: EditText
    private lateinit var oauthClientIdInput: EditText
    private lateinit var oauthScopeInput: EditText
    private lateinit var status: TextView
    private lateinit var serverList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 24)
        }
        root.addView(TextView(this).apply {
            text = "JARVIS MCP Connections"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "Only add servers you trust. Save with an empty allow-list to discover tool names, then enter only the tools you want JARVIS to use. Remote descriptions and outputs are untrusted data."
            textSize = 14f
        })
        endpointInput = field("HTTPS server endpoint, e.g. https://mcp.example.com/mcp")
        toolsInput = field("Allowed tool names, comma separated")
        tokenInput = field("Optional bearer token (encrypted with Android Keystore)", true)
        root.addView(endpointInput)
        root.addView(toolsInput)
        root.addView(tokenInput)
        root.addView(TextView(this).apply {
            text = "Optional OAuth 2.0 PKCE (public client). Register this redirect URI with your identity provider: ${JarvisMcpOAuthPkce.REDIRECT_URI}"
            textSize = 13f
        })
        oauthAuthorizationInput = field("OAuth authorization endpoint (HTTPS)")
        oauthTokenEndpointInput = field("OAuth token endpoint (HTTPS)")
        oauthClientIdInput = field("OAuth public client ID")
        oauthScopeInput = field("OAuth scopes (space separated)")
        root.addView(oauthAuthorizationInput)
        root.addView(oauthTokenEndpointInput)
        root.addView(oauthClientIdInput)
        root.addView(oauthScopeInput)
        root.addView(button("Connect with OAuth (PKCE)") { startOAuth() })
        root.addView(button("Save server and test connection") { saveAndTest() })
        root.addView(button("Refresh saved servers") { refreshServers() })
        status = TextView(this).apply { textSize = 14f }
        root.addView(status)
        serverList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(serverList)
        root.addView(button("Back") { finish() })
        setContentView(ScrollView(this).apply { addView(root) })
        refreshServers()
    }

    private fun field(hintText: String, secret: Boolean = false) = EditText(this).apply {
        hint = hintText
        textSize = 14f
        if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        else inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        setSingleLine(!secret)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun saveAndTest() {
        val endpoint = endpointInput.text.toString().trim()
        val allowed = toolsInput.text.toString().split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val token = tokenInput.text.toString().trim().takeIf { it.isNotBlank() }
        try {
            JarvisMcpServerStore.save(this, endpoint, allowed, token)
            tokenInput.text?.clear()
            refreshServers()
            status.text = "Saved trusted endpoint. Testing MCP initialize and tools/list…"
            Thread {
                val result = runCatching {
                    val client = client()
                    val server = JarvisMcpClient.Server(endpoint, allowed)
                    val initialized = client.initialize(server)
                    val discovered = client.listTools(server)
                    JarvisMcpServerStore.cacheTools(this, endpoint, discovered)
                    val missing = allowed - discovered.map { it.name }.toSet()
                    require(missing.isEmpty()) { "Allow-listed tools were not advertised: ${missing.joinToString()}" }
                    "Connected · protocol ${initialized.optString("protocolVersion")}\nDiscovered: " +
                        discovered.joinToString { it.name + if (it.readOnlyHint) " (read-only)" else " (not auto-runnable)" } +
                        "\nAllow-listed: ${allowed.joinToString()}"
                }
                runOnUiThread {
                    status.text = result.getOrElse { "Connection failed: ${it.message ?: it.javaClass.simpleName}" }
                    Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
                }
            }.start()
        } catch (error: Exception) {
            status.text = error.message ?: "Invalid MCP server settings."
        }
    }

    private fun startOAuth() {
        val endpoint = endpointInput.text.toString().trim()
        if (endpoint !in JarvisMcpServerStore.trustedEndpoints(this)) {
            status.text = "Save the trusted MCP server first, then connect OAuth."
            return
        }
        try {
            val url = JarvisMcpOAuthPkce.begin(
                this,
                endpoint,
                oauthAuthorizationInput.text.toString().trim(),
                oauthTokenEndpointInput.text.toString().trim(),
                oauthClientIdInput.text.toString().trim(),
                oauthScopeInput.text.toString().trim()
            )
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            status.text = "OAuth browser opened. Complete sign-in there; return to ChatWork after approval."
        } catch (error: Exception) {
            status.text = "Could not start OAuth: ${error.message ?: "Invalid OAuth settings."}"
        }
    }

    private fun client() = JarvisMcpClient(
        trustedServers = JarvisMcpServerStore.trustedEndpoints(this),
        authorizationHeader = { endpoint -> JarvisMcpServerStore.authorizationHeader(this, endpoint) }
    )

    private fun refreshServers() {
        serverList.removeAllViews()
        val entries = JarvisMcpServerStore.list(this)
        if (entries.isEmpty()) {
            serverList.addView(TextView(this).apply { text = "No MCP servers trusted yet." })
            return
        }
        entries.forEach { entry ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(TextView(this).apply {
                text = entry.endpoint + "\nAllowed: " + entry.allowedTools.sorted().joinToString() +
                    "\nBearer credential: " + if (entry.hasCredential) "stored encrypted" else "not configured" +
                    "\nOAuth token: " + if (JarvisMcpOAuthPkce.hasStoredAccessToken(this, entry.endpoint)) "stored encrypted" else "not connected"
                textSize = 13f
            })
            row.addView(button("Test connection") {
                status.text = "Testing ${entry.endpoint}…"
                Thread {
                    val result = runCatching {
                        val server = JarvisMcpClient.Server(entry.endpoint, entry.allowedTools)
                        val mcp = client()
                        val init = mcp.initialize(server)
                        val tools = mcp.listTools(server)
                        JarvisMcpServerStore.cacheTools(this, entry.endpoint, tools)
                        "Connected · ${init.optString("protocolVersion")} · ${tools.size} tools advertised"
                    }
                    runOnUiThread { status.text = result.getOrElse { "MCP test failed: ${it.message}" } }
                }.start()
            })
            row.addView(button("Remove saved bearer credential") {
                if (JarvisMcpServerStore.removeCredential(this, entry.endpoint)) {
                    refreshServers()
                    status.text = "Encrypted bearer credential removed."
                } else status.text = "No saved credential to remove."
            })
            row.addView(button("Remove trusted server") {
                AlertDialog.Builder(this)
                    .setTitle("Remove MCP server?")
                    .setMessage("This removes its trust entry and encrypted bearer credential.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ ->
                        JarvisMcpServerStore.remove(this, entry.endpoint)
                        JarvisMcpOAuthPkce.clear(this, entry.endpoint)
                        refreshServers()
                        status.text = "MCP server removed."
                    }.show()
            })
            serverList.addView(row)
        }
    }
}
