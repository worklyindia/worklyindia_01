package com.worklyindia.aivoice

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap

/**
 * Restricted MCP Streamable HTTP client.
 *
 * Only HTTPS servers explicitly supplied in trustedServers are callable.
 * It implements initialize, tools/list and tools/call JSON-RPC requests.
 * Tool outputs are untrusted data; callers must validate them before use.
 */
class JarvisMcpClient(
    trustedServers: Set<String>,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 15_000,
    private val maxResponseBytes: Int = 1_000_000,
    private val authorizationHeader: ((String) -> String?)? = null
) {
    data class Server(val endpoint: String, val allowedTools: Set<String>)
    data class Tool(val name: String, val description: String, val inputSchema: JSONObject, val readOnlyHint: Boolean = false, val destructiveHint: Boolean = false, val idempotentHint: Boolean = false)
    data class CallResult(val text: List<String>, val isError: Boolean)

    private val trustedEndpoints = trustedServers.map { canonicalEndpoint(it) }.toSet()
    private val ids = AtomicInteger(1)
    private val sessions = ConcurrentHashMap<String, String>()
    private val activeRequests = ConcurrentHashMap<String, HttpURLConnection>()

    init {
        require(connectTimeoutMs in 1_000..30_000)
        require(readTimeoutMs in 1_000..60_000)
        require(maxResponseBytes in 1_024..2_000_000)
    }

    fun initialize(server: Server): JSONObject {
        validate(server)
        val response = request(server, "initialize", JSONObject()
            .put("protocolVersion", "2025-03-26")
            .put("capabilities", JSONObject())
            .put("clientInfo", JSONObject().put("name", "ChatWork-JARVIS").put("version", "1.0")))
        val result = response.optJSONObject("result") ?: error("MCP initialize response has no result.")
        val version = result.optString("protocolVersion")
        require(version.isNotBlank()) { "MCP server did not negotiate a protocol version." }
        requestNotification(server, "notifications/initialized", JSONObject())
        return result
    }

    fun listTools(server: Server, cancellationId: String = UUID.randomUUID().toString()): List<Tool> {
        validate(server)
        val response = request(server, "tools/list", JSONObject(), cancellationId)
        val items = response.optJSONObject("result")?.optJSONArray("tools")
            ?: error("MCP tools/list response is malformed.")
        return (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val name = item.optString("name")
            require(name.matches(Regex("[A-Za-z0-9_.-]{1,128}"))) { "Invalid MCP tool name." }
            val annotations = item.optJSONObject("annotations") ?: JSONObject()
            Tool(
                name,
                item.optString("description").take(500),
                item.optJSONObject("inputSchema") ?: JSONObject(),
                readOnlyHint = annotations.optBoolean("readOnlyHint", false),
                destructiveHint = annotations.optBoolean("destructiveHint", false),
                idempotentHint = annotations.optBoolean("idempotentHint", false)
            )
        }
    }

    fun callTool(server: Server, toolName: String, arguments: JSONObject, cancellationId: String = UUID.randomUUID().toString()): CallResult {
        validate(server)
        require(toolName in server.allowedTools) { "MCP tool is not allow-listed: $toolName" }
        require(arguments.toString().length <= 32_000) { "MCP tool arguments are too large." }
        val descriptor = listTools(server, cancellationId).firstOrNull { it.name == toolName }
            ?: error("MCP server did not advertise the allow-listed tool.")
        validateArguments(descriptor.inputSchema, arguments)
        val response = request(server, "tools/call", JSONObject()
            .put("name", toolName)
            .put("arguments", arguments), cancellationId)
        val result = response.optJSONObject("result") ?: error("MCP tools/call response is malformed.")
        val content = result.optJSONArray("content") ?: JSONArray()
        val text = (0 until content.length()).mapNotNull { i ->
            content.optJSONObject(i)?.takeIf { it.optString("type") == "text" }
                ?.optString("text")?.take(8_000)
        }.take(32)
        return CallResult(text, result.optBoolean("isError", false))
    }


    private fun validateArguments(schema: JSONObject, arguments: JSONObject) {
        val required = schema.optJSONArray("required") ?: JSONArray()
        for (index in 0 until required.length()) {
            val key = required.optString(index)
            require(arguments.has(key) && !arguments.isNull(key)) { "Missing required MCP argument: $key" }
        }
        val properties = schema.optJSONObject("properties") ?: JSONObject()
        if (!schema.optBoolean("additionalProperties", true)) {
            val keys = arguments.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                require(properties.has(key)) { "Unexpected MCP argument: $key" }
            }
        }
        val keys = arguments.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val rule = properties.optJSONObject(key) ?: continue
            val value = arguments.opt(key)
            val type = rule.optString("type")
            val valid = when (type) {
                "string" -> value is String
                "boolean" -> value is Boolean
                "integer" -> value is Int || value is Long
                "number" -> value is Number
                "object" -> value is JSONObject
                "array" -> value is JSONArray
                "", "null" -> true
                else -> false
            }
            require(valid) { "MCP argument '$key' does not match schema type '$type'." }
            val enumValues = rule.optJSONArray("enum")
            if (enumValues != null) {
                require((0 until enumValues.length()).any { enumValues.opt(it).toString() == value.toString() }) {
                    "MCP argument '$key' is not an allowed enum value."
                }
            }
            if (value is String) {
                val maxLength = rule.optInt("maxLength", Int.MAX_VALUE)
                require(value.length <= maxLength) { "MCP argument '$key' is too long." }
            }
        }
    }

    private fun canonicalEndpoint(value: String): String {
        val uri = URI(value).normalize()
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank())
        require(uri.userInfo == null && uri.query == null && uri.fragment == null)
        val host = uri.host.lowercase()
        val port = if (uri.port == 443) -1 else uri.port
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return URI("https", null, host, port, path.ifBlank { "/" }, null, null).toASCIIString().trimEnd('/')
    }

    private fun validate(server: Server) {
        val uri = URI(server.endpoint)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) { "MCP requires an HTTPS hostname." }
        require(uri.userInfo == null && uri.query == null && uri.fragment == null) { "MCP endpoint must not contain credentials, query or fragment." }
        require(canonicalEndpoint(server.endpoint) in trustedEndpoints) { "MCP endpoint is not explicitly trusted." }
        require(server.allowedTools.size <= 100) { "Too many allow-listed MCP tools." }
    }

    fun cancelRequest(cancellationId: String): Boolean = activeRequests.remove(cancellationId)?.let { connection ->
        runCatching { connection.disconnect() }
        true
    } ?: false

    fun cancelAllRequests() {
        activeRequests.keys.toList().forEach(::cancelRequest)
    }

    private fun request(server: Server, method: String, params: JSONObject, cancellationId: String = UUID.randomUUID().toString()): JSONObject {
        val id = ids.getAndIncrement()
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
        val response = post(server, body, cancellationId = cancellationId)
        val error = response.optJSONObject("error")
        if (error != null) error("MCP $method failed: ${error.optString("message").take(300)}")
        require(response.optInt("id", -1) == id) { "MCP response ID mismatch." }
        require(response.optString("jsonrpc") == "2.0") { "Invalid MCP JSON-RPC response." }
        return response
    }

    private fun requestNotification(server: Server, method: String, params: JSONObject) {
        post(server, JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params), expectResponse = false)
    }

    private fun post(server: Server, payload: JSONObject, expectResponse: Boolean = true, cancellationId: String? = null): JSONObject {
        val connection = (URL(server.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json, text/event-stream")
            sessions[server.endpoint]?.let { setRequestProperty("Mcp-Session-Id", it) }
            authorizationHeader?.invoke(server.endpoint)?.takeIf { it.startsWith("Bearer ") && it.length <= 8_192 }
                ?.let { setRequestProperty("Authorization", it) }
        }
        cancellationId?.let { activeRequests[it] = connection }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val session = connection.getHeaderField("Mcp-Session-Id")
            if (!session.isNullOrBlank()) synchronized(sessions) { sessions[server.endpoint] = session }
            require(status in 200..299) { "MCP HTTP $status" }
            if (!expectResponse && (status == 202 || status == 204 || connection.contentLengthLong == 0L)) return JSONObject()
            val stream = connection.inputStream
            val bytes = stream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxResponseBytes) { "MCP response exceeded size limit." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val raw = String(bytes, Charsets.UTF_8).replace("\r\n", "\n").trim()
            if (!expectResponse && raw.isBlank()) return JSONObject()
            val jsonText = if (connection.contentType.orEmpty().contains("text/event-stream", true) || raw.contains("data:")) {
                raw.split("\n\n").asReversed().firstNotNullOfOrNull { block ->
                    val data = block.lineSequence().filter { it.startsWith("data:") }
                        .joinToString("\n") { it.removePrefix("data:").trim() }
                    data.takeIf { it.isNotBlank() && it != "[DONE]" }
                } ?: error("MCP event stream did not contain a JSON-RPC message.")
            } else raw
            return JSONObject(jsonText)
        } finally {
            cancellationId?.let { activeRequests.remove(it, connection) }
            connection.disconnect()
        }
    }
}
