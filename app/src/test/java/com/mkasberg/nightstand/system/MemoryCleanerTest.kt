package com.mkasberg.nightstand.system

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MemoryCleanerTest {
    @Test fun filterKillablePackagesExcludesSelfAndBlanks() {
        val filtered = filterKillablePackages(
            listOf("com.mkasberg.nightstand", "com.example.one", "", "  ", "com.example.two", "com.example.one"),
            selfPackage = "com.mkasberg.nightstand",
        )
        assertThat(filtered).containsExactly("com.example.one", "com.example.two").inOrder()
    }

    @Test fun formatMessagePrefersFreedMbWhenPositive() {
        val msg = formatClearRamMessage(ClearRamResult(appsTargeted = 5, freedBytes = 42L * 1024L * 1024L))
        assertThat(msg).isEqualTo("Freed 42 MB")
    }

    @Test fun formatMessageFallsBackToTargetedCount() {
        val msg = formatClearRamMessage(ClearRamResult(appsTargeted = 7, freedBytes = 0L))
        assertThat(msg).isEqualTo("Cleared 7 apps")
    }

    @Test fun formatMessageHandlesEmptyResult() {
        val msg = formatClearRamMessage(ClearRamResult(appsTargeted = 0, freedBytes = 0L))
        assertThat(msg).isEqualTo("Memory clear")
    }
}
