package com.mkasberg.nightstand.ui.settings

import com.google.common.truth.Truth.assertThat
import com.mkasberg.nightstand.model.BackgroundSource
import com.mkasberg.nightstand.model.TemperatureUnit
import com.mkasberg.nightstand.testing.ViewModelTestEnv
import com.mkasberg.nightstand.testing.testHttpClient
import com.mkasberg.nightstand.weather.GeocodingClient
import com.mkasberg.nightstand.weather.Place
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule val env = ViewModelTestEnv()

    private val previewing = MutableStateFlow<String?>(null)

    private fun vm() = env.track(
        SettingsViewModel(
            env.settings, GeocodingClient(testHttpClient()), previewing,
            togglePreview = { previewing.value = if (previewing.value == it) null else it },
        ),
    )

    @Test fun updatesAreStoredAndPublished() = env.test {
        val vm = vm()
        runCurrent()
        vm.onSettings { it.copy(temperatureUnit = TemperatureUnit.C, snoozeMinutes = 12) }
        runCurrent()
        assertThat(env.settings.get().snoozeMinutes).isEqualTo(12)
        assertThat(vm.uiState.value.settings.temperatureUnit).isEqualTo(TemperatureUnit.C)
    }

    @Test fun selectingAndClearingAPlace() = env.test {
        val vm = vm()
        vm.onSelectPlace(Place("Denver", "Colorado", 39.74, -104.98))
        runCurrent()
        assertThat(env.settings.get().weatherLocation!!.displayName).isEqualTo("Denver, Colorado")
        vm.onClearLocation()
        runCurrent()
        assertThat(env.settings.get().weatherLocation).isNull()
    }

    @Test fun aSettingChangeKeepsALocationTheUiHasNotSeenYet() = env.test {
        val vm = vm()
        vm.onSelectPlace(Place("Denver", "Colorado", 39.74, -104.98))
        // Same tick: the UI still renders the old snapshot without the location.
        vm.onSettings { it.copy(snoozeMinutes = 12) }
        runCurrent()
        assertThat(env.settings.get().weatherLocation!!.displayName).isEqualTo("Denver, Colorado")
        assertThat(env.settings.get().snoozeMinutes).isEqualTo(12)
    }

    @Test fun folderPickedStoresTheTree() = env.test {
        val vm = vm()
        vm.onFolderPicked("content://tree/x")
        runCurrent()
        assertThat(env.settings.get().background).isEqualTo(BackgroundSource.DeviceFolder("content://tree/x"))
    }

    @Test fun previewTogglesPerSound() = env.test {
        val vm = vm()
        vm.onPreviewSound("marimba")
        runCurrent()
        assertThat(vm.uiState.value.previewingSoundId).isEqualTo("marimba")
        vm.onPreviewSound("marimba")
        runCurrent()
        assertThat(vm.uiState.value.previewingSoundId).isNull()
    }

    @Test fun typingDoesNotAutoSearchOrOverwriteQuery() = env.test {
        val vm = vm()
        vm.onQuery("Den")
        testScheduler.advanceTimeBy(2_000)
        runCurrent()
        assertThat(vm.uiState.value.search.status).isEqualTo(SearchStatus.IDLE)
        assertThat(vm.uiState.value.search.query).isEqualTo("Den")
    }

    @Test fun blankSearchStaysIdle() = env.test {
        val vm = vm()
        vm.onSearch("   ")
        runCurrent()
        assertThat(vm.uiState.value.search.status).isEqualTo(SearchStatus.IDLE)
    }

    @Test fun blankQueryStaysIdle() = env.test {
        val vm = vm()
        vm.onQuery("   ")
        runCurrent()
        assertThat(vm.uiState.value.search.status).isEqualTo(SearchStatus.IDLE)
    }

    @Test fun searchDoesNotOverwriteNewerQuery() = env.test {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(
            okhttp3.mockwebserver.MockResponse().setBody(
                """{"results":[{"name":"Denver","latitude":39.74,"longitude":-104.98,"admin1":"Colorado","country":"United States","country_code":"US"}]}""",
            ),
        )
        server.start()
        try {
            val vm = env.track(
                SettingsViewModel(env.settings, GeocodingClient(testHttpClient(), server.url("/")), previewing),
            )
            vm.onSearch("Den")
            vm.onQuery("Denver")
            // Publish the SEARCHING state to uiState; the combine collector only runs on the test dispatcher.
            runCurrent()
            // Wait for OkHttp MockWebServer response on background IO dispatcher.
            val deadline = System.currentTimeMillis() + 5_000
            while (vm.uiState.value.search.status == SearchStatus.SEARCHING && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
                runCurrent()
            }
            assertThat(vm.uiState.value.search.query).isEqualTo("Denver")
        } finally {
            server.shutdown()
        }
    }
}
