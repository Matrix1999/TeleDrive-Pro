package com.drdisagree.teledrive.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Queries only the local index; nothing remote happens while typing. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(
    private val fileRepository: FileRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val settingsRepository: com.drdisagree.teledrive.domain.repository.SettingsRepository
) : ViewModel() {

    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val _clickSelection = MutableStateFlow(false)
    val clickSelection: StateFlow<Boolean> = _clickSelection.asStateFlow()

    private val query = MutableStateFlow("")
    private val filters = MutableStateFlow(SearchFilters())
    private val page = MutableStateFlow(0)
    private data class Request(val text: String, val filters: SearchFilters, val page: Int)
    private data class Results(val request: Request, val files: List<com.drdisagree.teledrive.domain.model.DriveFile>,
        val folders: List<com.drdisagree.teledrive.domain.model.DriveFolder>, val loading: Boolean = false, val failed: Boolean = false)

    private val request = combine(query, filters, page) { text, filter, index ->
        Request(text, filter, index)
    }.distinctUntilChanged()

    // A bounded SQL page (plus one sentinel) rather than fetching every match.
    // Results carry their request so previous-query files never appear under new text.
    private val results = request.flatMapLatest { req ->
        val f = req.filters
        val fileOnly = f.category != null || f.backedUpOnly || f.notBackedUpOnly || f.minSizeMb != null
        if (req.text.isBlank() && !fileOnly) flowOf(Results(req, emptyList(), emptyList()))
        else {
            val fileFlow = fileRepository.observeFiles(FileQuerySpec(
                nameQuery = req.text.takeIf { it.isNotBlank() },
                categories = f.category?.let { listOf(it) } ?: emptyList(),
                remoteOnly = true, backedUpOnly = f.backedUpOnly,
                minSizeBytes = f.minSizeMb?.let { it.toLong() * 1024 * 1024 },
                showArchived = true, sortField = f.sortField, sortDirection = f.sortDirection,
                resultLimit = PAGE_SIZE + 1, resultOffset = req.page * PAGE_SIZE
            ))
            val folderFlow = if (req.page == 0 && req.text.isNotBlank() && !fileOnly)
                fileRepository.searchFolders(req.text, showArchived = true)
            else flowOf(emptyList())
            combine(fileFlow, folderFlow) { files, folders -> Results(req, files, folders) }
                .onStart { emit(Results(req, emptyList(), emptyList(), loading = true)); delay(120) }
                .catch { emit(Results(req, emptyList(), emptyList(), failed = true)) }
        }
    }
    private val base: Flow<SearchUiState> = combine(request, results) { req, result ->
        val current = result.request == req
        SearchUiState(query = req.text, filters = req.filters, page = req.page,
            results = if (current) result.files.take(PAGE_SIZE) else emptyList(),
            folders = if (current) result.folders else emptyList(),
            searching = !current || result.loading,
            searchFailed = current && result.failed,
            searched = req.text.isNotBlank() || req.filters != SearchFilters(),
            hasNextPage = current && result.files.size > PAGE_SIZE)
    }

    val uiState: StateFlow<SearchUiState> = combine(base, selection) { state, selected ->
        // Results change as the query does, so a selection cannot outlive them.
        state.copy(selection = selected.intersect(state.results.map { it.id }.toSet()))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun toggleSelection(id: String) {
        _clickSelection.update { false }
        selection.update { current -> if (id in current) current - id else current + id }
    }

    fun clearSelection() = selection.update { emptySet() }

    fun selectOnly(id: String, byClick: Boolean) {
        _clickSelection.update { byClick }
        selection.update { setOf(id) }
    }

    fun selectRange(ids: List<String>) {
        _clickSelection.update { false }
        selection.update { ids.toSet() }
    }

    fun selectAll() {
        _clickSelection.update { false }
        selection.value = uiState.value.results.map { it.id }.toSet()
    }

    fun downloadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { ids.forEach { transferRepository.enqueueDownload(it) } }
    }

    fun favoriteSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesFavorite(ids, true) }
    }

    fun setSelectedAvailableOffline(available: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { makeAvailableOffline(ids, available = available) }
    }

    fun trashSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            withContext(NonCancellable) { trashRepository.moveFilesToTrash(ids) }
        }
    }

    fun setQuery(value: String) {
        clearSelection()
        page.value = 0
        query.value = value.take(256)
    }

    fun previousPage() { clearSelection(); page.update { (it - 1).coerceAtLeast(0) } }
    fun nextPage() { if (uiState.value.hasNextPage) { clearSelection(); page.update { it + 1 } } }
    fun downloadFile(id: String) {
        if (uiState.value.results.any { it.id == id && it.hasRemoteCopy }) {
            viewModelScope.launch { transferRepository.enqueueDownload(id) }
        }
    }

    companion object { const val PAGE_SIZE = 60 }

    fun setCategory(category: FileCategory?) { clearSelection(); page.value = 0; filters.update { it.copy(category = category) } }

    fun setBackedUpOnly(value: Boolean) {
        clearSelection(); page.value = 0
        filters.update { it.copy(backedUpOnly = value, notBackedUpOnly = if (value) false else it.notBackedUpOnly) }
    }
    fun setNotBackedUpOnly(value: Boolean) {
        clearSelection(); page.value = 0
        filters.update { it.copy(notBackedUpOnly = value, backedUpOnly = if (value) false else it.backedUpOnly) }
    }
    fun setSort(field: FileSortField, direction: SortDirection) {
        clearSelection(); page.value = 0
        filters.update { it.copy(sortField = field, sortDirection = direction) }
    }
}
