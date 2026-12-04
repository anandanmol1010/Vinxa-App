package com.anmol.vinxa.feature.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anmol.vinxa.core.database.MeetingDao
import com.anmol.vinxa.core.database.MeetingEntity
import com.anmol.vinxa.core.database.SearchHit
import com.anmol.vinxa.core.search.likePattern
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface HomeListState {
    data object Loading : HomeListState
    data class Meetings(val items: List<MeetingEntity>) : HomeListState
    data class Results(val query: String, val hits: List<SearchHit>) : HomeListState
    data class Error(val message: String) : HomeListState
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val dao: MeetingDao,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    val query: StateFlow<String> = savedState.getStateFlow(KEY_QUERY, "")

    val state: StateFlow<HomeListState> = query
        .debounce(150)
        .flatMapLatest { q ->
            val trimmed = q.trim()
            if (trimmed.isEmpty()) {
                dao.observeMeetings().map<List<MeetingEntity>, HomeListState> { HomeListState.Meetings(it) }
            } else {
                dao.search(likePattern(trimmed)).map<List<SearchHit>, HomeListState> { HomeListState.Results(trimmed, it) }
            }
        }
        .catch { emit(HomeListState.Error("Your meetings could not be loaded.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeListState.Loading)

    fun onQueryChange(value: String) {
        savedState[KEY_QUERY] = value.take(200)
    }

    private companion object {
        const val KEY_QUERY = "query"
    }
}
