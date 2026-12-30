package com.mkasberg.nightstand.apps

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppListRepositoryTest {
    private val sampleV1 = listOf(
        LaunchableApp("Alpha", "com.example.alpha", "Main", null),
    )
    private val sampleV2 = listOf(
        LaunchableApp("Alpha", "com.example.alpha", "Main", null),
        LaunchableApp("Beta", "com.example.beta", "Main", null),
    )

    @Test fun preloadLoadsOnceAndCaches() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var calls = 0
        val repo = AppListRepository(this, dispatcher) {
            calls++
            sampleV1
        }

        repo.preload()
        advanceUntilIdle()
        assertThat(calls).isEqualTo(1)
        assertThat(repo.hasLoaded.value).isTrue()
        assertThat(repo.apps.value).isEqualTo(sampleV1)
        assertThat(repo.isRefreshing.value).isFalse()

        repo.preload()
        advanceUntilIdle()
        assertThat(calls).isEqualTo(1)
    }

    @Test fun refreshUpdatesCachedListAndKeepsExistingWhileRefreshing() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var calls = 0
        val repo = AppListRepository(this, dispatcher) {
            calls++
            if (calls == 1) sampleV1 else sampleV2
        }

        repo.preload()
        advanceUntilIdle()
        assertThat(repo.apps.value).isEqualTo(sampleV1)

        repo.refresh()
        assertThat(repo.isRefreshing.value).isTrue()
        assertThat(repo.apps.value).isEqualTo(sampleV1)

        advanceUntilIdle()
        assertThat(calls).isEqualTo(2)
        assertThat(repo.isRefreshing.value).isFalse()
        assertThat(repo.apps.value).isEqualTo(sampleV2)
    }
}
