package com.worklyindia.aivoice

/**
 * Bounded plan/execute/verify coordinator.
 *
 * Platform adapters supply planning, permission checks, execution and verification.
 * The loop itself has no Android or network privileges and never treats an
 * executor's "started" response as proof of completion.
 */
enum class JarvisActionRisk { READ_ONLY, REVERSIBLE, SENSITIVE, IRREVERSIBLE }
enum class JarvisAgentOutcome { COMPLETED, NEEDS_CONFIRMATION, BLOCKED, FAILED, MAX_STEPS_REACHED }

data class JarvisPlannedAction(
    val skillId: String,
    val input: String,
    val risk: JarvisActionRisk,
    val idempotencyKey: String
)

data class JarvisActionResult(
    val accepted: Boolean,
    val detail: String,
    val sideEffectMayHaveOccurred: Boolean = false
)

data class JarvisVerification(
    val verified: Boolean,
    val evidence: String
)

data class JarvisAgentReport(
    val outcome: JarvisAgentOutcome,
    val completedActions: Int,
    val detail: String
)

interface JarvisActionPlanner {
    fun nextAction(userRequest: String, completedEvidence: List<String>): JarvisPlannedAction?
}

interface JarvisSkillExecutor {
    fun hasCapabilities(skill: JarvisSkillDescriptor): Boolean
    fun execute(skill: JarvisSkillDescriptor, input: String, idempotencyKey: String): JarvisActionResult
    fun verify(skill: JarvisSkillDescriptor, input: String, result: JarvisActionResult): JarvisVerification
}

interface JarvisConfirmationGate {
    fun isConfirmed(action: JarvisPlannedAction): Boolean
}

class JarvisAgentLoop(
    private val registry: JarvisSkillRegistry,
    private val planner: JarvisActionPlanner,
    private val executor: JarvisSkillExecutor,
    private val confirmation: JarvisConfirmationGate,
    private val maxActions: Int = 8
) {
    init {
        require(maxActions in 1..20) { "Agent loop must be bounded to 1..20 actions." }
    }

    fun run(userRequest: String): JarvisAgentReport {
        if (userRequest.isBlank()) return JarvisAgentReport(JarvisAgentOutcome.FAILED, 0, "Empty request.")
        val evidence = mutableListOf<String>()
        val seenKeys = mutableSetOf<String>()
        var completed = 0

        repeat(maxActions) {
            val action = try {
                planner.nextAction(userRequest, evidence.toList())
            } catch (error: Exception) {
                return JarvisAgentReport(JarvisAgentOutcome.FAILED, completed, "Planner failed: ${error.javaClass.simpleName}")
            } ?: return if (completed > 0) {
                JarvisAgentReport(JarvisAgentOutcome.COMPLETED, completed, "Plan finished; all executed actions were verified.")
            } else {
                JarvisAgentReport(JarvisAgentOutcome.FAILED, 0, "Planner produced no executable actions; task was not started.")
            }

            if (action.skillId.isBlank() || action.input.length > 4_000 ||
                action.idempotencyKey.isBlank() || action.idempotencyKey.length > 160 ||
                action.idempotencyKey.any { it.isISOControl() }) {
                return JarvisAgentReport(JarvisAgentOutcome.BLOCKED, completed, "Planner produced an invalid action.")
            }
            if (!seenKeys.add(action.idempotencyKey)) {
                return JarvisAgentReport(JarvisAgentOutcome.BLOCKED, completed, "Duplicate action blocked to prevent repeated side effects.")
            }
            val skill = registry.find(action.skillId)
                ?: return JarvisAgentReport(JarvisAgentOutcome.BLOCKED, completed, "Skill is not registered: ${action.skillId}")
            if (!executor.hasCapabilities(skill)) {
                return JarvisAgentReport(JarvisAgentOutcome.BLOCKED, completed, "Required capability is unavailable.")
            }
            val sensitive = action.risk == JarvisActionRisk.SENSITIVE || action.risk == JarvisActionRisk.IRREVERSIBLE ||
                skill.requiresConfirmation || skill.risk == JarvisSkillRisk.SENSITIVE || skill.risk == JarvisSkillRisk.IRREVERSIBLE
            if (sensitive && !confirmation.isConfirmed(action)) {
                return JarvisAgentReport(JarvisAgentOutcome.NEEDS_CONFIRMATION, completed, "User confirmation is required before this action.")
            }

            val result = try {
                executor.execute(skill, action.input, action.idempotencyKey)
            } catch (error: Exception) {
                return JarvisAgentReport(JarvisAgentOutcome.FAILED, completed, "Action failed: ${error.javaClass.simpleName}")
            }
            if (!result.accepted) {
                val suffix = if (result.sideEffectMayHaveOccurred) " Side effect is uncertain; do not retry blindly." else ""
                return JarvisAgentReport(JarvisAgentOutcome.FAILED, completed, result.detail.take(300) + suffix)
            }
            val verified = try {
                executor.verify(skill, action.input, result)
            } catch (error: Exception) {
                return JarvisAgentReport(JarvisAgentOutcome.FAILED, completed, "Verification failed: ${error.javaClass.simpleName}")
            }
            if (!verified.verified) {
                return JarvisAgentReport(JarvisAgentOutcome.FAILED, completed, "Action was not verified. " + verified.evidence.take(300))
            }
            completed++
            evidence += verified.evidence.take(500)
        }
        return JarvisAgentReport(JarvisAgentOutcome.MAX_STEPS_REACHED, completed, "Action budget reached; task is not declared complete.")
    }
}
