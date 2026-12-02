package com.worklyindia.aivoice

import org.junit.Assert.*
import org.junit.Test

class JarvisMemoryMaintenancePolicyTest {
    @Test fun onlyStandaloneLowValueUtterancesAreEligibleForCleanup() {
        listOf("hello", "thanks", "okay", "open youtube", "good morning")
            .forEach { assertTrue("$it should be classified as low value", JarvisPersonalMemoryStore.isClearlyLowValue(it)) }
    }

    @Test fun meaningfulSentencesAreNeverDeletedByPrefixMatching() {
        listOf(
            "Okay, my birthday is 12 May.",
            "Thanks, I went to Ahmedabad today.",
            "Yes, I prefer Gujarati replies.",
            "Open YouTube after my meeting tomorrow.",
            "My Workly project deadline is Friday."
        ).forEach { assertFalse("$it must be preserved", JarvisPersonalMemoryStore.isClearlyLowValue(it)) }
    }

    @Test fun datedEpisodesAndLongTermFactsAreProtectedRegardlessOfAge() {
        assertFalse(JarvisPersonalMemoryStore.isClearlyLowValue("JARVIS_EPISODE|2026-11-22|User went to Ahmedabad."))
        assertFalse(JarvisPersonalMemoryStore.isClearlyLowValue("My birthday is 12 May."))
        assertFalse(JarvisPersonalMemoryStore.isClearlyLowValue("I prefer concise answers."))
    }

    @Test fun blankAndUnusuallyLongEntriesAreNotAssumedToBeJunk() {
        assertFalse(JarvisPersonalMemoryStore.isClearlyLowValue(""))
        assertFalse(JarvisPersonalMemoryStore.isClearlyLowValue("hello ".repeat(40)))
    }
}
