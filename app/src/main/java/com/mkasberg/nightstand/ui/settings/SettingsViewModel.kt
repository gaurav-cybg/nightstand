package com.mkasberg.nightstand.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mkasberg.nightstand.AppContainer
import com.mkasberg.nightstand.data.SettingsRepository
import com.mkasberg.nightstand.model.BackgroundSource
import com.mkasberg.nightstand.model.Settings
import com.mkasberg.nightstand.weather.GeocodingClient
import com.mkasberg.nightstand.weather.Place
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val geocodingClient: GeocodingClient,
    /** Id of the sound being previewed; the player is the source of truth since a preview ends by itself. */
    private val previewing: StateFlow<String?> = MutableStateFlow(null),
    private val togglePreview: (String) -> Unit = {},
) : ViewModel() {
    constructor(c: AppContainer) : this(
        c.settingsRepository, c.geocodingClient, c.soundPreview.playing, c.soundPreview::toggle,
    )

    private val search = MutableStateFlow(WeatherSearchUi())
    private var searchJob: Job? = null

    val uiState: StateFlow<SettingsUiState> = combine(settingsRepository.settings, search, previewing) { s, q, p ->
        SettingsUiState(settings = s, search = q, previewingSoundId = p)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState(Settings()))

    /**
     * Records the query text without firing a network search while the user is typing.
     * Clears previous results when the text is cleared.
     */
    fun onQuery(text: String) {
        if (text.isBlank()) {
            searchJob?.cancel()
            search.value = WeatherSearchUi(query = text)
        } else {
            search.update { it.copy(query = text) }
        }
    }

    /**
     * Executes a global city search for [query] (defaults to the current stored query).
     * Never overwrites the query field with stale results so typing cursor state is never disrupted.
     */
    fun onSearch(query: String = search.value.query) {
        searchJob?.cancel()
        if (query.isBlank()) {
            search.value = WeatherSearchUi(query = query)
            return
        }
        search.update { it.copy(query = query, status = SearchStatus.SEARCHING) }
        searchJob = viewModelScope.launch {
            val result = geocodingClient.search(query)
            search.update { cur ->
                result.fold(
                    { cur.copy(results = it, status = SearchStatus.DONE) },
                    { cur.copy(results = emptyList(), status = SearchStatus.FAILED) },
                )
            }
        }
    }

    /**
     * Applies [transform] to the stored settings. Takes a transform, not a whole [Settings], so a stale UI
     * snapshot (e.g. the default shown before the store loads) can never overwrite other fields such as
     * the weather location.
     */
    fun onSettings(transform: (Settings) -> Settings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    fun onSelectPlace(place: Place) {
        viewModelScope.launch { settingsRepository.update { it.copy(weatherLocation = place.toLocation()) } }
    }

    fun onClearLocation() {
        viewModelScope.launch { settingsRepository.update { it.copy(weatherLocation = null) } }
    }

    /** Call with the tree URI the system folder picker returned. */
    fun onFolderPicked(treeUri: String) {
        viewModelScope.launch { settingsRepository.update { it.copy(background = BackgroundSource.DeviceFolder(treeUri)) } }
    }

    /** Starts the preview of sound [id], or stops it when it is already playing. */
    fun onPreviewSound(id: String) = togglePreview(id)
}
