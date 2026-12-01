package com.worklyindia.aivoice

import org.junit.Assert.*
import org.junit.Test

class JarvisAdvancedCorePolicyTest {
    @Test fun brainRoutesResearchAndReasoningWithLargerBudgets() {
        assertEquals(JarvisAdvancedCorePolicy.TaskClass.RESEARCH,
            JarvisAdvancedCorePolicy.brainDecision("Find latest AI research sources today").taskClass)
        assertEquals(JarvisAdvancedCorePolicy.TaskClass.REASONING,
            JarvisAdvancedCorePolicy.brainDecision("Analyze architecture and debug this multi-step system").taskClass)
        assertTrue(JarvisAdvancedCorePolicy.brainDecision("Plan a security architecture").maxOutputTokens >
            JarvisAdvancedCorePolicy.brainDecision("Hi").maxOutputTokens)
    }

    @Test fun brainRecognizesHindiGujaratiDeviceAndVisualRequests() {
        assertEquals(JarvisAdvancedCorePolicy.TaskClass.DEVICE_ACTION,
            JarvisAdvancedCorePolicy.brainDecision("વોટ્સએપ પર મેસેજ મોકલ").taskClass)
        assertEquals(JarvisAdvancedCorePolicy.TaskClass.VISUAL_ANALYSIS,
            JarvisAdvancedCorePolicy.brainDecision("इस स्क्रीन को पढ़ो").taskClass)
    }

    @Test fun conversationalBrainUsesWarmNaturalMultilingualCompanionStyle() {
        val directive = JarvisAdvancedCorePolicy.brainDecision("Hi").systemDirective
        assertTrue(directive.contains("warm"))
        assertTrue(directive.contains("Hindi, Hinglish, Gujarati or English"))
        assertTrue(directive.contains("never say an action is done"))
        assertTrue(directive.contains("Boss"))
    }

    @Test fun companionOffersDistinctSelectableConversationCharacters() {
        val profiles = JarvisCompanionProfile.profiles
        assertEquals(4, profiles.size)
        assertEquals("companion", profiles.first().id)
        assertTrue(profiles.first().directive.contains("warm"))
        assertTrue(profiles.map { it.id }.distinct().size == profiles.size)
    }

    @Test fun taskUpdatesNotifyOnlyOnMeaningfulMilestones() {
        val now = 1_700_000_000_000L
        val first = JarvisAgentTaskManager.Task(
            "task-1", "Organize my files", JarvisAgentTaskManager.State.RUNNING,
            listOf(
                JarvisAgentTaskManager.Step("Find files", JarvisAgentTaskManager.StepState.PENDING),
                JarvisAgentTaskManager.Step("Organize folders", JarvisAgentTaskManager.StepState.PENDING)
            ), now, now
        )
        assertEquals("JARVIS task started", JarvisTaskUpdatePolicy.event(null, first)?.title)
        assertNull(JarvisTaskUpdatePolicy.event(first, first.copy(updatedAt = now + 5_000)))
        val progressed = first.copy(
            steps = first.steps.toMutableList().also {
                it[0] = it[0].copy(state = JarvisAgentTaskManager.StepState.SUCCEEDED)
            }, updatedAt = now + 10_000
        )
        assertEquals("JARVIS progress · 1/2", JarvisTaskUpdatePolicy.event(first, progressed)?.title)
        val completed = progressed.copy(state = JarvisAgentTaskManager.State.COMPLETED, updatedAt = now + 20_000)
        assertEquals("JARVIS task completed", JarvisTaskUpdatePolicy.event(progressed, completed)?.title)
    }

    @Test fun taskUpdatePolicySurfacesPauseAndFailureButNotIntermediateRunningStep() {
        val now = 1_700_000_000_000L
        val task = JarvisAgentTaskManager.Task(
            "task-2", "Send a message", JarvisAgentTaskManager.State.RUNNING,
            listOf(JarvisAgentTaskManager.Step("Verify recipient")), now, now
        )
        val inFlight = task.copy(steps = listOf(task.steps[0].copy(state = JarvisAgentTaskManager.StepState.RUNNING)))
        assertNull(JarvisTaskUpdatePolicy.event(task, inFlight))
        val paused = task.copy(state = JarvisAgentTaskManager.State.PAUSED, lastError = "Needs review")
        assertEquals("JARVIS task paused", JarvisTaskUpdatePolicy.event(task, paused)?.title)
        val failed = task.copy(state = JarvisAgentTaskManager.State.FAILED, lastError = "Verification failed")
        assertEquals("JARVIS task needs attention", JarvisTaskUpdatePolicy.event(task, failed)?.title)
    }

    @Test fun goalPolicyRejectsBlankOversizedAndControlCharacterGoals() {
        assertNotNull(JarvisAdvancedCorePolicy.validateGoal("  "))
        assertNotNull(JarvisAdvancedCorePolicy.validateGoal("x".repeat(4_001)))
        assertNotNull(JarvisAdvancedCorePolicy.validateGoal("hello\u0000world"))
        assertNull(JarvisAdvancedCorePolicy.validateGoal("Open YouTube\nthen search AI"))
    }

    @Test fun memoryPolicyRejectsCredentialsAndPaymentCardData() {
        assertFalse(JarvisAdvancedCorePolicy.isMemoryContentAllowed("password: secret123"))
        assertFalse(JarvisAdvancedCorePolicy.isMemoryContentAllowed("api_key=sk-example-secret"))
        assertFalse(JarvisAdvancedCorePolicy.isMemoryContentAllowed("Bearer abcdefghijklmnopqrstuvwxyz"))
        assertFalse(JarvisAdvancedCorePolicy.isMemoryContentAllowed("4111 1111 1111 1111"))
        assertTrue(JarvisAdvancedCorePolicy.isMemoryContentAllowed("I prefer Gujarati responses."))
    }

    @Test fun visualPipelineRunsLanguageSpecificModelBeforeLatinFallback() {
        assertEquals(listOf(JarvisAdvancedCorePolicy.OcrEngine.GUJARATI, JarvisAdvancedCorePolicy.OcrEngine.LATIN),
            JarvisAdvancedCorePolicy.visualPipeline("gu-IN"))
        assertEquals(listOf(JarvisAdvancedCorePolicy.OcrEngine.DEVANAGARI, JarvisAdvancedCorePolicy.OcrEngine.LATIN),
            JarvisAdvancedCorePolicy.visualPipeline("hi-IN"))
        assertEquals(listOf(JarvisAdvancedCorePolicy.OcrEngine.GUJARATI, JarvisAdvancedCorePolicy.OcrEngine.DEVANAGARI, JarvisAdvancedCorePolicy.OcrEngine.LATIN),
            JarvisAdvancedCorePolicy.visualPipeline(null))
    }

    @Test fun remoteMcpAnnotationsCannotMakeArbitraryToolsAutoApproved() {
        assertTrue(JarvisAdvancedCorePolicy.isTrustedRemoteReadOnlyTool("pc.get_status", true, false))
        assertTrue(JarvisAdvancedCorePolicy.isTrustedRemoteReadOnlyTool("pc.list_processes", true, false))
        assertFalse(JarvisAdvancedCorePolicy.isTrustedRemoteReadOnlyTool("pc.open_app", true, false))
        assertFalse(JarvisAdvancedCorePolicy.isTrustedRemoteReadOnlyTool("pc.get_status", true, true))
        assertTrue(JarvisAdvancedCorePolicy.remoteToolRequiresApproval("pc.open_app", true, false))
    }
}
