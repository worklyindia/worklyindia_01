package com.worklyindia.aivoice

import java.util.Locale

/**
 * Shared, deterministic policy layer for the five advanced JARVIS systems.
 * It makes decisions only; provider calls, device actions and memory writes
 * remain owned by their existing, separately verified adapters.
 */
object JarvisAdvancedCorePolicy {
    enum class TaskClass { CONVERSATION, REASONING, RESEARCH, DEVICE_ACTION, VISUAL_ANALYSIS }
    enum class OcrEngine { GUJARATI, DEVANAGARI, LATIN }

    data class BrainDecision(
        val taskClass: TaskClass,
        val maxOutputTokens: Int,
        val readTimeoutMs: Int,
        val temperature: Double,
        val systemDirective: String
    )

    fun brainDecision(prompt: String): BrainDecision {
        val text = prompt.lowercase(Locale.ROOT)
        val taskClass = when {
            containsAny(text, "screenshot", "screen par", "image mein", "photo mein", "read this screen", "ocr", "વિડિઓ", "સ્ક્રીન", "स्क्रीन", "तस्वीर", "छवि") ->
                TaskClass.VISUAL_ANALYSIS
            containsAny(text, "whatsapp", "open app", "tap", "click", "send message", "call ", "settings", "bluetooth", "wifi", "फोन", "ऐप खोल", "મેસેજ મોકલ", "એપ ખોલ") ->
                TaskClass.DEVICE_ACTION
            containsAny(text, "latest", "today", "current", "research", "sources", "search web", "compare providers", "news", "આજના", "તાજા", "आज", "नवीनतम", "खोजो") ->
                TaskClass.RESEARCH
            containsAny(text, "analyze", "analyse", "architecture", "debug", "diagnos", "multi-step", "plan", "reason", "strategy", "implement", "refactor", "security", "database", "migration", "detailed", "review", "audit", "વિશ્લેષણ", "યોજના", "विश्लेषण", "योजना", "जटिल") || prompt.length > 1800 ->
                TaskClass.REASONING
            else -> TaskClass.CONVERSATION
        }
        val companionStyle = "Speak as a warm, confident, natural personal companion: friendly and expressive without sounding theatrical or robotic. Match the user's Hindi, Hinglish, Gujarati or English naturally. Keep simple voice replies short, acknowledge requests like a helpful person, and use 'Boss' occasionally when it fits the user's preference rather than in every sentence. Remember relevant context only when permitted. Never pretend to feel human emotions, never imitate a specific creator's exact voice or wording, and never say an action is done until its tool confirms success."
        val directive = when (taskClass) {
            TaskClass.CONVERSATION -> "You are JARVIS, a concise personal assistant. Answer directly, ask one focused question when essential information is missing, and never claim an action succeeded without verified tool evidence."
            TaskClass.REASONING -> "You are JARVIS, a careful reasoning and engineering assistant. Decompose complex work, check assumptions, use available tools only within their permissions, verify outcomes, and report blockers without inventing completion."
            TaskClass.RESEARCH -> "You are JARVIS Research. Separate known facts from assumptions, prefer current authoritative sources when research tools are available, cite evidence through the research adapter, and never invent sources or freshness."
            TaskClass.DEVICE_ACTION -> "You are JARVIS Device Operator. Use only registered allow-listed handlers. Confirm sensitive or irreversible actions, verify the resulting device state, and never repeat an uncertain side effect."
            TaskClass.VISUAL_ANALYSIS -> "You are JARVIS Visual Assistant. Describe only visible evidence, distinguish OCR uncertainty from certainty, respect the selected language, and do not infer hidden screen content."
        }
        val directiveWithPersona = "$companionStyle $directive"
        return when (taskClass) {
            TaskClass.CONVERSATION -> BrainDecision(taskClass, 480, 14_000, 0.5, directiveWithPersona)
            TaskClass.REASONING -> BrainDecision(taskClass, 1_600, 40_000, 0.25, directiveWithPersona)
            TaskClass.RESEARCH -> BrainDecision(taskClass, 1_400, 40_000, 0.2, directiveWithPersona)
            TaskClass.DEVICE_ACTION -> BrainDecision(taskClass, 900, 20_000, 0.15, directiveWithPersona)
            TaskClass.VISUAL_ANALYSIS -> BrainDecision(taskClass, 1_200, 25_000, 0.2, directiveWithPersona)
        }
    }

    /** Invalid goals are rejected before the planner can dispatch any action. */
    fun validateGoal(goal: String): String? {
        if (goal.isBlank()) return "Goal is empty."
        if (goal.length > 4_000) return "Goal exceeds the 4,000-character execution limit."
        if (goal.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) {
            return "Goal contains unsupported control characters."
        }
        return null
    }

    /**
     * Secrets and high-risk credentials must never be stored as long-term memory,
     * even when a caller mistakenly passes explicit consent.
     */
    fun isMemoryContentAllowed(content: String): Boolean {
        val text = content.trim()
        if (text.isEmpty() || text.length > 2_000) return false
        val patterns = listOf(
            Regex("(?i)\\b(password|passwd|passcode|one[- ]time password|otp|pin code|cvv|cvc)\\b\\s*[:=]?\\s*\\S+"),
            Regex("(?i)\\b(api[_ -]?key|access[_ -]?token|refresh[_ -]?token|secret[_ -]?key|private[_ -]?key)\\b\\s*[:=]\\s*\\S+"),
            Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]{16,}"),
            Regex("\\b(?:\\d[ -]*?){13,19}\\b")
        )
        return patterns.none { it.containsMatchIn(text) }
    }

    /** Ordered, memory-bounded OCR engines; callers execute them sequentially. */
    fun visualPipeline(language: String?): List<OcrEngine> = when (language?.lowercase(Locale.ROOT)?.substringBefore('-')) {
        "gu" -> listOf(OcrEngine.GUJARATI, OcrEngine.LATIN)
        "hi" -> listOf(OcrEngine.DEVANAGARI, OcrEngine.LATIN)
        "en", "latin" -> listOf(OcrEngine.LATIN)
        else -> listOf(OcrEngine.GUJARATI, OcrEngine.DEVANAGARI, OcrEngine.LATIN)
    }

    /**
     * Remote MCP annotations are untrusted. Only two narrowly defined status
     * tools are auto-read-only; all other remote operations need exact-argument approval.
     */
    fun isTrustedRemoteReadOnlyTool(name: String, readOnlyHint: Boolean, destructiveHint: Boolean): Boolean =
        readOnlyHint && !destructiveHint && name in setOf("pc.get_status", "pc.list_processes")

    fun remoteToolRequiresApproval(name: String, readOnlyHint: Boolean, destructiveHint: Boolean): Boolean =
        !isTrustedRemoteReadOnlyTool(name, readOnlyHint, destructiveHint)

    enum class ModelTier { LOCAL_LIGHT, CLOUD_FAST, CLOUD_REASONING, SPECIALIZED_VISION, SPECIALIZED_SPEECH, LOCAL_EMBEDDING }

    data class RuntimeBudget(
        val availableRamMb: Int,
        val networkAvailable: Boolean,
        val localModelReady: Boolean,
        val offlineOnly: Boolean = false,
        val severeThermalPressure: Boolean = false
    )

    data class ModelRoute(val tier: ModelTier, val reason: String, val fallbackAllowed: Boolean)

    /** Select a model class from task intent and live device constraints, never from model marketing labels. */
    fun selectModel(taskClass: TaskClass, budget: RuntimeBudget): ModelRoute {
        val localSafe = budget.localModelReady && budget.availableRamMb >= 1_200 && !budget.severeThermalPressure
        if (taskClass == TaskClass.VISUAL_ANALYSIS) {
            return if (localSafe) ModelRoute(ModelTier.SPECIALIZED_VISION, "Local visual inference is ready and device headroom is sufficient.", true)
            else if (!budget.offlineOnly && budget.networkAvailable) ModelRoute(ModelTier.CLOUD_REASONING, "Local visual inference is unavailable; use the configured remote visual-capable route.", false)
            else ModelRoute(ModelTier.LOCAL_LIGHT, "Offline or constrained device: use lightweight text/OCR fallback and report reduced visual capability.", false)
        }
        if (taskClass == TaskClass.DEVICE_ACTION) {
            return if (localSafe) ModelRoute(ModelTier.LOCAL_LIGHT, "Keep device-action planning local when a safe local model is available.", true)
            else if (!budget.offlineOnly && budget.networkAvailable) ModelRoute(ModelTier.CLOUD_FAST, "Use the configured fast planner; registered skill and confirmation gates still control execution.", false)
            else ModelRoute(ModelTier.LOCAL_LIGHT, "Offline device-action fallback; only registered local handlers may execute.", false)
        }
        if (taskClass == TaskClass.REASONING || taskClass == TaskClass.RESEARCH) {
            return if (!budget.offlineOnly && budget.networkAvailable) ModelRoute(ModelTier.CLOUD_REASONING, "Use the configured reasoning route for a high-complexity task.", true)
            else if (localSafe) ModelRoute(ModelTier.LOCAL_LIGHT, "Use local reasoning because network access is unavailable or disallowed.", false)
            else ModelRoute(ModelTier.LOCAL_LIGHT, "No capable route is currently ready; use bounded fallback and disclose limitations.", false)
        }
        return if (localSafe) ModelRoute(ModelTier.LOCAL_LIGHT, "Use local inference for routine conversation to reduce latency and network dependence.", true)
        else if (!budget.offlineOnly && budget.networkAvailable) ModelRoute(ModelTier.CLOUD_FAST, "Local model is unavailable or device headroom is low.", false)
        else ModelRoute(ModelTier.LOCAL_LIGHT, "Offline lightweight fallback; keep the response concise.", false)
    }

    /** Learning is allowed only from independently verified, non-sensitive outcomes and when opted in. */
    fun mayLearnFromOutcome(verified: Boolean, optedIn: Boolean, sensitive: Boolean, containsSecret: Boolean): Boolean =
        verified && optedIn && !sensitive && !containsSecret

    /** Never retry an action if an external side effect may already have happened. */
    fun mayRetryAfterFailure(readOnly: Boolean, explicitlyRetryable: Boolean, sideEffectMayHaveOccurred: Boolean): Boolean =
        readOnly && explicitlyRetryable && !sideEffectMayHaveOccurred

    /** Proactive follow-up is notification-only and requires explicit opt-in and an eligible paused task. */
    fun maySendProactiveFollowUp(
        optedIn: Boolean, taskPaused: Boolean, pausedMinutes: Int,
        notificationPermission: Boolean, quietHours: Boolean, alreadyNudged: Boolean
    ): Boolean = optedIn && taskPaused && pausedMinutes >= 30 && notificationPermission && !quietHours && !alreadyNudged

    private fun containsAny(text: String, vararg terms: String): Boolean =
        terms.any { text.contains(it) }
}


/** Bayesian-smoothed confidence for a verified app-selection preference. */
internal fun jarvisPatternConfidence(successes: Int, failures: Int): Float {
    val safeSuccesses = successes.coerceAtLeast(0)
    val safeFailures = failures.coerceAtLeast(0)
    return (safeSuccesses + 1f) / (safeSuccesses + safeFailures + 2f)
}

/** Require repeated verified successes and a clear lead over the next app. */
internal fun shouldSuggestJarvisPattern(
    successes: Int,
    failures: Int,
    runnerUpConfidence: Float? = null
): Boolean {
    if (successes < 3 || failures < 0) return false
    val confidence = jarvisPatternConfidence(successes, failures)
    if (confidence < 0.75f) return false
    return runnerUpConfidence == null || confidence - runnerUpConfidence >= 0.12f
}
