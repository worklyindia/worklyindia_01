package com.worklyindia.aivoice

import org.junit.Assert.*
import org.junit.Test

class JarvisAgentCoreTest {
    @Test fun registryRejectsDuplicateAndUnknownSkills() {
        val registry = JarvisSkillRegistry()
        val skill = JarvisSkillDescriptor("device.open_app", 1, "Open an installed app", setOf("apps.launch"), JarvisSkillRisk.REVERSIBLE)
        registry.register(skill)
        assertTrue(registry.allowed(skill.id, setOf("apps.launch")))
        assertFalse(registry.allowed(skill.id, emptySet()))
        assertNull(registry.find("missing.skill"))
        try { registry.register(skill); fail("duplicate should fail") } catch (_: IllegalArgumentException) { }
    }

    @Test fun sensitiveActionStopsForConfirmation() {
        val registry = JarvisSkillRegistry()
        registry.register(JarvisSkillDescriptor("message.send", 1, "Send a message", risk = JarvisSkillRisk.IRREVERSIBLE))
        val planner = object : JarvisActionPlanner {
            override fun nextAction(userRequest: String, completedEvidence: List<String>) =
                JarvisPlannedAction("message.send", "hello", JarvisActionRisk.IRREVERSIBLE, "send-1")
        }
        val executor = object : JarvisSkillExecutor {
            override fun hasCapabilities(skill: JarvisSkillDescriptor) = true
            override fun execute(skill: JarvisSkillDescriptor, input: String, idempotencyKey: String) = error("must not execute")
            override fun verify(skill: JarvisSkillDescriptor, input: String, result: JarvisActionResult) = error("must not verify")
        }
        val loop = JarvisAgentLoop(registry, planner, executor, object : JarvisConfirmationGate {
            override fun isConfirmed(action: JarvisPlannedAction) = false
        })
        assertEquals(JarvisAgentOutcome.NEEDS_CONFIRMATION, loop.run("send hello").outcome)
    }

    @Test fun loopRequiresVerificationBeforeCompletion() {
        val registry = JarvisSkillRegistry()
        registry.register(JarvisSkillDescriptor("app.open", 1, "Open app", risk = JarvisSkillRisk.REVERSIBLE))
        var planned = false
        val planner = object : JarvisActionPlanner {
            override fun nextAction(userRequest: String, completedEvidence: List<String>): JarvisPlannedAction? {
                if (planned) return null
                planned = true
                return JarvisPlannedAction("app.open", "YouTube", JarvisActionRisk.REVERSIBLE, "open-youtube")
            }
        }
        val executor = object : JarvisSkillExecutor {
            override fun hasCapabilities(skill: JarvisSkillDescriptor) = true
            override fun execute(skill: JarvisSkillDescriptor, input: String, idempotencyKey: String) = JarvisActionResult(true, "launched")
            override fun verify(skill: JarvisSkillDescriptor, input: String, result: JarvisActionResult) = JarvisVerification(true, "YouTube foreground package observed")
        }
        val report = JarvisAgentLoop(registry, planner, executor, object : JarvisConfirmationGate {
            override fun isConfirmed(action: JarvisPlannedAction) = false
        }).run("open YouTube")
        assertEquals(JarvisAgentOutcome.COMPLETED, report.outcome)
        assertEquals(1, report.completedActions)
    }

    @Test fun unverifiedActionIsNeverReportedComplete() {
        val registry = JarvisSkillRegistry()
        registry.register(JarvisSkillDescriptor("file.delete", 1, "Delete file", risk = JarvisSkillRisk.REVERSIBLE))
        val planner = object : JarvisActionPlanner {
            override fun nextAction(userRequest: String, completedEvidence: List<String>) =
                JarvisPlannedAction("file.delete", "x", JarvisActionRisk.REVERSIBLE, "delete-x")
        }
        val executor = object : JarvisSkillExecutor {
            override fun hasCapabilities(skill: JarvisSkillDescriptor) = true
            override fun execute(skill: JarvisSkillDescriptor, input: String, idempotencyKey: String) = JarvisActionResult(true, "queued")
            override fun verify(skill: JarvisSkillDescriptor, input: String, result: JarvisActionResult) = JarvisVerification(false, "file still exists")
        }
        val report = JarvisAgentLoop(registry, planner, executor, object : JarvisConfirmationGate {
            override fun isConfirmed(action: JarvisPlannedAction) = true
        }).run("delete x")
        assertEquals(JarvisAgentOutcome.FAILED, report.outcome)
    }
    @Test fun emptyPlanCannotBeReportedAsCompleted() {
        val registry = JarvisSkillRegistry()
        val planner = object : JarvisActionPlanner {
            override fun nextAction(userRequest: String, completedEvidence: List<String>) = null
        }
        val executor = object : JarvisSkillExecutor {
            override fun hasCapabilities(skill: JarvisSkillDescriptor) = false
            override fun execute(skill: JarvisSkillDescriptor, input: String, idempotencyKey: String) = error("no action expected")
            override fun verify(skill: JarvisSkillDescriptor, input: String, result: JarvisActionResult) = error("no action expected")
        }
        val report = JarvisAgentLoop(registry, planner, executor, object : JarvisConfirmationGate {
            override fun isConfirmed(action: JarvisPlannedAction) = false
        }).run("do something")
        assertEquals(JarvisAgentOutcome.FAILED, report.outcome)
        assertEquals(0, report.completedActions)
    }

}
