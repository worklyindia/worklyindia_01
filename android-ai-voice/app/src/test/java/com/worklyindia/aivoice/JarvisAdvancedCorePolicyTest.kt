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
