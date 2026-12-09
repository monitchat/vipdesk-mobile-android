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
    val statuses: List<TicketStatusOption>? = null,
    // Seleção em massa (long-press): ids marcados; vazio = fora do modo seleção
    val selected: Set<Int> = emptySet(),
    val agents: List<br.com.vipdesk.mobile.data.model.User>? = null,
    val isActing: Boolean = false,
    val message: String? = null,
    val messageIsError: Boolean = false
) {
    val hasMore: Boolean get() = total != null && items.size < total
    val selecting: Boolean get() = selected.isNotEmpty()
}

class TicketsViewModel(
    private val mobileRepository: MobileRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TicketsUiState())
    val uiState: StateFlow<TicketsUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        load()
    }

    fun load() {
        // Só a busca mais recente pinta a lista (troca rápida de filtro/termo).
        loadJob?.cancel()
        loadMoreJob?.cancel()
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
        _uiState.value = _uiState.value.copy(status = status, items = emptyList(), total = null, selected = emptySet())
        load()
    }

    fun onQueryChange(q: String) {
        _uiState.value = _uiState.value.copy(query = q)
    }

    fun search() = load()

    fun applyFilters(filters: TicketFilters) {
        if (filters == _uiState.value.filters) return
        _uiState.value = _uiState.value.copy(filters = filters, items = emptyList(), total = null, selected = emptySet())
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

    // ---------- Seleção em massa (tela 14) ----------

    fun toggleSelect(id: Int) {
        val s = _uiState.value.selected
        _uiState.value = _uiState.value.copy(selected = if (id in s) s - id else s + id)
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selected = emptySet())
    }

    fun selectAllLoaded() {
        _uiState.value = _uiState.value.copy(selected = _uiState.value.items.map { it.id }.toSet())
    }

    fun loadAgents() {
        if (_uiState.value.agents != null) return
        viewModelScope.launch {
            mobileRepository.getAgents().fold(
                onSuccess = { list -> _uiState.value = _uiState.value.copy(agents = list.sortedBy { it.name.lowercase() }) },
                onFailure = { _uiState.value = _uiState.value.copy(agents = emptyList(), message = it.message, messageIsError = true) }
            )
        }
    }

    fun bulkAssign(user: br.com.vipdesk.mobile.data.model.User) = runBulk("Atribuído a ${user.name.split(" ").first()}") { ids ->
        mobileRepository.setTicketsOwner(ids, user.id)
    }

    fun bulkStatus(status: TicketStatusOption, pendingReason: String?) = runBulk("Status: ${status.description ?: ""}") { ids ->
        mobileRepository.setTicketsStatus(ids, status.id, pendingReason)
    }

    /** "Fechar" = status de finalização da empresa (progresso 100, que não seja arquivamento). */
    fun bulkClose() {
        viewModelScope.launch {
            if (_uiState.value.statuses == null) loadFilterOptionsNow()
            val finals = _uiState.value.statuses.orEmpty().filter { (it.progressPercentage ?: 0) >= 100 }
            val target = finals.firstOrNull { it.description?.contains("finaliz", true) == true }
                ?: finals.firstOrNull { it.description?.contains("arquiv", true) != true }
                ?: finals.firstOrNull()
            if (target == null) {
                _uiState.value = _uiState.value.copy(message = "A empresa não tem status de finalização", messageIsError = true)
                return@launch
            }
            runBulk("Fechados") { ids -> mobileRepository.setTicketsStatus(ids, target.id) }
        }
    }

    private suspend fun loadFilterOptionsNow() {
        val sts = runCatching { AppContainer.apiService.getTicketStatuses() }.getOrNull()
            ?.takeIf { it.isSuccessful }?.body()?.data.orEmpty()
            .filter { (it.active ?: 1) != 0 }.sortedBy { it.menuOrder ?: Int.MAX_VALUE }
        _uiState.value = _uiState.value.copy(statuses = sts)
    }

    private fun runBulk(successLabel: String, op: suspend (Set<Int>) -> Result<Unit>) {
        val ids = _uiState.value.selected
        if (ids.isEmpty() || _uiState.value.isActing) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isActing = true)
            op(ids).fold(
                onSuccess = {
                    val n = ids.size
                    _uiState.value = _uiState.value.copy(
                        isActing = false, selected = emptySet(),
                        message = "$successLabel · $n ${if (n == 1) "ticket" else "tickets"}", messageIsError = false
                    )
                    fetch()
                },
                onFailure = { _uiState.value = _uiState.value.copy(isActing = false, message = it.message, messageIsError = true) }
            )
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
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
        loadMoreJob = viewModelScope.launch {
            _uiState.value = st.copy(isLoadingMore = true)
            mobileRepository.listTickets(st.status, st.query, st.filters, skip = st.items.size).fold(
                onSuccess = { page ->
                    val now = _uiState.value
                    if (now.status != st.status || now.query != st.query || now.filters != st.filters) return@fold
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
