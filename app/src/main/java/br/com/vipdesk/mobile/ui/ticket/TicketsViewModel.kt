package br.com.vipdesk.mobile.ui.ticket

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.vipdesk.mobile.data.model.Department
import br.com.vipdesk.mobile.data.model.TicketFilters
import br.com.vipdesk.mobile.data.model.TicketListItem
import br.com.vipdesk.mobile.data.model.TicketStatusOption
import br.com.vipdesk.mobile.data.repository.MobileRepository
import br.com.vipdesk.mobile.di.AppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TicketsUiState(
    val items: List<TicketListItem> = emptyList(),
    val status: String = "open",
    val query: String = "",
    val filters: TicketFilters = TicketFilters(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val total: Int? = null,
    val error: String? = null,
    // Opções da sheet de filtro (carregadas na primeira abertura)
    val departments: List<Department>? = null,
    val statuses: List<TicketStatusOption>? = null
) {
    val hasMore: Boolean get() = total != null && items.size < total
}

class TicketsViewModel(
    private val mobileRepository: MobileRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TicketsUiState())
    val uiState: StateFlow<TicketsUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        // Só a busca mais recente pinta a lista (troca rápida de filtro/termo).
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            fetch()
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }

    /** Puxar para atualizar. */
    suspend fun refreshAwait() = fetch()

    fun setStatus(status: String) {
        if (_uiState.value.status == status) return
        _uiState.value = _uiState.value.copy(status = status, items = emptyList(), total = null)
        load()
    }

    fun onQueryChange(q: String) {
        _uiState.value = _uiState.value.copy(query = q)
    }

    fun search() = load()

    fun applyFilters(filters: TicketFilters) {
        if (filters == _uiState.value.filters) return
        _uiState.value = _uiState.value.copy(filters = filters, items = emptyList(), total = null)
        load()
    }

    fun loadFilterOptions() {
        val st = _uiState.value
        if (st.departments != null && st.statuses != null) return
        viewModelScope.launch {
            val deps = runCatching { AppContainer.apiService.getDepartments() }.getOrNull()
                ?.takeIf { it.isSuccessful }?.body()?.data.orEmpty().sortedBy { it.name.lowercase() }
            val sts = runCatching { AppContainer.apiService.getTicketStatuses() }.getOrNull()
                ?.takeIf { it.isSuccessful }?.body()?.data.orEmpty()
                .filter { (it.active ?: 1) != 0 }.sortedBy { it.menuOrder ?: Int.MAX_VALUE }
            _uiState.value = _uiState.value.copy(departments = deps, statuses = sts)
        }
    }

    private suspend fun fetch() {
        val st = _uiState.value
        mobileRepository.listTickets(st.status, st.query, st.filters).fold(
            onSuccess = { _uiState.value = _uiState.value.copy(items = it.items, total = it.total, error = null) },
            onFailure = { _uiState.value = _uiState.value.copy(error = it.message) }
        )
    }

    /** Scroll infinito: próxima página com skip = itens já carregados. */
    fun loadMore() {
        val st = _uiState.value
        if (st.isLoading || st.isLoadingMore || !st.hasMore) return
        viewModelScope.launch {
            _uiState.value = st.copy(isLoadingMore = true)
            mobileRepository.listTickets(st.status, st.query, st.filters, skip = st.items.size).fold(
                onSuccess = { page ->
                    val known = st.items.map { it.id }.toSet()
                    _uiState.value = _uiState.value.copy(
                        items = st.items + page.items.filter { it.id !in known },
                        total = page.total ?: _uiState.value.total,
                        isLoadingMore = false
                    )
                },
                onFailure = { _uiState.value = _uiState.value.copy(isLoadingMore = false, error = it.message) }
            )
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return TicketsViewModel(AppContainer.mobileRepository) as T
            }
        }
    }
}
