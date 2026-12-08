package br.com.vipdesk.mobile.ui.ticket

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import br.com.vipdesk.mobile.data.model.TicketFilters
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.vipdesk.mobile.data.model.TicketListItem
import br.com.vipdesk.mobile.ui.common.relativeTime
import br.com.vipdesk.mobile.ui.components.VdAvatar
import br.com.vipdesk.mobile.ui.components.VdCard
import br.com.vipdesk.mobile.ui.components.VdEmptyState
import br.com.vipdesk.mobile.ui.components.VdHeaderIcon
import br.com.vipdesk.mobile.ui.components.VdIconButton
import br.com.vipdesk.mobile.ui.components.VdPill
import br.com.vipdesk.mobile.ui.components.VdPillRow
import br.com.vipdesk.mobile.ui.components.VdSearchField
import br.com.vipdesk.mobile.ui.components.VdSubHeader
import br.com.vipdesk.mobile.ui.components.VdTag
import br.com.vipdesk.mobile.ui.components.VdToast
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import br.com.vipdesk.mobile.ui.components.ticketPriorityVisual
import br.com.vipdesk.mobile.ui.components.ticketStatusTint
import br.com.vipdesk.mobile.ui.components.ticketStatusVisual
import br.com.vipdesk.mobile.ui.theme.AppTheme
import br.com.vipdesk.mobile.ui.theme.Tint
import kotlinx.coroutines.delay

/** Lista de tickets (tela 14): DataTable → cards. */
@Composable
fun TicketsScreen(
    onTicketClick: (Int) -> Unit,
    onBack: (() -> Unit)? = null,
    onCreateTicket: () -> Unit = {},
    viewModel: TicketsViewModel = viewModel(factory = TicketsViewModel.Factory)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val c = AppTheme.colors
    var showFilters by remember { mutableStateOf(false) }
    var lastQuery by remember { mutableStateOf(state.query) }

    // Busca com debounce; não refaz a carga inicial nem ao voltar para a tela.
    LaunchedEffect(state.query) {
        if (state.query == lastQuery) return@LaunchedEffect
        delay(400); lastQuery = state.query; viewModel.search()
    }

    if (showFilters) {
        TicketFilterSheet(
            current = state.filters,
            departments = state.departments,
            statuses = state.statuses,
            onApply = { viewModel.applyFilters(it); showFilters = false },
            onDismiss = { showFilters = false }
        )
    }

    var bulkSheet by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = state.selecting) { viewModel.clearSelection() }
    LaunchedEffect(state.message) { if (state.message != null) { delay(3500); viewModel.clearMessage() } }

    when (bulkSheet) {
        "assign" -> AssignSheet(
            count = state.selected.size, agents = state.agents,
            onPick = { bulkSheet = null; viewModel.bulkAssign(it) }, onDismiss = { bulkSheet = null }
        )
        "status" -> BulkStatusSheet(
            count = state.selected.size, statuses = state.statuses,
            onPick = { st, reason -> bulkSheet = null; viewModel.bulkStatus(st, reason) }, onDismiss = { bulkSheet = null }
        )
        "close" -> CloseConfirmSheet(
            count = state.selected.size,
            onConfirm = { bulkSheet = null; viewModel.bulkClose() }, onDismiss = { bulkSheet = null }
        )
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(c.background)) {
        if (state.selecting) {
            SelectionBar(
                count = state.selected.size,
                busy = state.isActing,
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAllLoaded,
                onAssign = { viewModel.loadAgents(); bulkSheet = "assign" },
                onStatus = { viewModel.loadFilterOptions(); bulkSheet = "status" },
                onCloseTickets = { bulkSheet = "close" }
            )
        } else VdSubHeader(
            title = "Tickets",
            subtitle = (state.total ?: state.items.size).let { n -> "Helpdesk › Tickets · $n ${if (n == 1) "resultado" else "resultados"}" },
            onBack = onBack ?: {},
            actions = {
                VdHeaderIcon(Icons.Outlined.AddCircleOutline, "Novo ticket", onCreateTicket, tint = c.primary)
            },
            below = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    VdSearchField(
                        value = state.query,
                        onValueChange = viewModel::onQueryChange,
                        placeholder = "Nº, assunto, contato…",
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        VdIconButton(
                            Icons.Outlined.FilterAlt,
                            onClick = { viewModel.loadFilterOptions(); showFilters = true },
                            active = state.filters.activeCount > 0
                        )
                        if (state.filters.activeCount > 0) {
                            Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp)) {
                                br.com.vipdesk.mobile.ui.components.VdCountBadge(state.filters.activeCount, background = c.primary)
                            }
                        }
                    }
                }
                if (state.filters.activeCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        activeFiltersLabel(state.filters) + " · limpar",
                        fontSize = 12.sp, color = c.primary, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { viewModel.applyFilters(TicketFilters()) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                VdPillRow(contentPaddingStart = 0.dp, modifier = Modifier.padding(end = 0.dp)) {
                    VdPill("Abertos", state.status == "open", { viewModel.setStatus("open") }, soft = true)
                    VdPill("Resolvidos", state.status == "closed", { viewModel.setStatus("closed") }, soft = true)
                    VdPill("Todos", state.status == "all", { viewModel.setStatus("all") }, soft = true)
                }
            }
        )

        br.com.vipdesk.mobile.ui.components.VdPullRefresh(onRefresh = { viewModel.refreshAwait() }) {
        when {
            state.isLoading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.primary)
            }
            // LazyColumn mesmo vazio: sem scroll o "puxar para atualizar" não é capturado
            state.items.isEmpty() -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    if (state.error != null) {
                        VdEmptyState(
                            icon = Icons.Outlined.ConfirmationNumber,
                            title = "Não foi possível carregar",
                            subtitle = state.error ?: "",
                            ctaLabel = "Tentar de novo",
                            onCta = { viewModel.load() }
                        )
                    } else if (state.filters.activeCount > 0) {
                        VdEmptyState(
                            icon = Icons.Outlined.ConfirmationNumber,
                            title = "Nenhum ticket com esses filtros",
                            subtitle = activeFiltersLabel(state.filters),
                            ctaLabel = "Limpar filtros",
                            onCta = { viewModel.applyFilters(TicketFilters()) }
                        )
                    } else {
                        VdEmptyState(
                            icon = Icons.Outlined.ConfirmationNumber,
                            title = "Nenhum ticket aqui",
                            subtitle = "Tente outro filtro ou termo de busca.",
                            ctaLabel = "Criar ticket",
                            onCta = onCreateTicket
                        )
                    }
                }
            }
            else -> {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                // Pede a próxima página quando o último item fica visível
                val nearEnd by remember {
                    derivedStateOf {
                        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        last >= listState.layoutInfo.totalItemsCount - 3
                    }
                }
                LaunchedEffect(nearEnd, state.items.size) { if (nearEnd && state.hasMore) viewModel.loadMore() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp)
                ) {
                    items(state.items, key = { it.id }) { t ->
                        TicketCard(
                            t, selected = t.id in state.selected,
                            onClick = { if (state.selecting) viewModel.toggleSelect(t.id) else onTicketClick(t.id) },
                            onLongClick = { viewModel.toggleSelect(t.id) }
                        )
                    }
                    if (state.isLoadingMore) item("loading-more") {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = c.primary, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
        }
    }
    state.message?.let { msg ->
        VdToast(msg, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp), isError = state.messageIsError)
    }
    }
}

@Composable
private fun TicketCard(t: TicketListItem, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = AppTheme.colors
    val (stLabel, _) = ticketStatusVisual(t.status, t.isOpen)
    val (stBg, stFg) = ticketStatusTint(stLabel)
    val (priLabel, priColor) = ticketPriorityVisual(t.priority)
    val closed = !t.isOpen

    VdCard(onClick = onClick, onLongClick = onLongClick, selected = selected, padding = 10.dp, leftBorder = if (closed) c.border else priColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString { append(t.ticketNumber?.let { "#$it" } ?: "#${t.id}"); append(" · ") },
                fontSize = 11.sp, color = c.muted
            )
            Text(priLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (closed) c.muted else priColor)
            Spacer(Modifier.weight(1f))
            (t.updatedAt ?: t.createdAt)?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Outlined.Timer, null, tint = c.muted, modifier = Modifier.size(12.dp))
                    Text(relativeTime(it), fontSize = 11.sp, color = c.muted)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            t.title ?: "Sem título",
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp
        )
        Text(
            listOfNotNull(t.contactName, t.departmentName).joinToString(" · "),
            fontSize = 12.sp, color = c.textTertiary, modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VdTag(stLabel, color = stFg, background = stBg)
            if (t.slaBreached) VdTag("SLA estourado", color = Color(0xFFB91C1C), background = Color(0xFFFEE2E2))
            Spacer(Modifier.weight(1f))
            if (t.ownerName != null) {
                Text(t.ownerName.split(" ").first(), fontSize = 10.sp, color = c.muted)
                VdAvatar(name = t.ownerName, size = 18.dp, fontSize = 8, agent = true)
            } else {
                Text("sem responsável", fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Tint.amberFg)
            }
        }
    }
}

private val PRIORITY_OPTIONS = listOf("low" to "Baixa", "medium" to "Média", "high" to "Alta", "very_high" to "Urgente")

/** Resumo dos filtros ativos, ex.: "Meus · Suporte · Alta". */
private fun activeFiltersLabel(f: TicketFilters): String = listOfNotNull(
    when (f.owner) {
        TicketFilters.Owner.ME -> "Meus"
        TicketFilters.Owner.NONE -> "Sem responsável"
        TicketFilters.Owner.ANY -> null
    },
    f.departmentName,
    f.priority?.let { p -> PRIORITY_OPTIONS.firstOrNull { it.first == p }?.second },
    f.statusName
).joinToString(" · ")

/** Sheet de filtros (tela 14): Responsável, Departamento, Prioridade e Status. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TicketFilterSheet(
    current: TicketFilters,
    departments: List<br.com.vipdesk.mobile.data.model.Department>?,
    statuses: List<br.com.vipdesk.mobile.data.model.TicketStatusOption>?,
    onApply: (TicketFilters) -> Unit,
    onDismiss: () -> Unit
) {
    val c = AppTheme.colors
    var draft by remember { mutableStateOf(current) }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface, dragHandle = { br.com.vipdesk.mobile.ui.components.VdSheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Filtrar tickets", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f))
                if (draft.activeCount > 0) {
                    Text("Limpar", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.primary,
                        modifier = Modifier.clickable { draft = TicketFilters() }.padding(6.dp))
                }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(Modifier.height(2.dp))
                FilterGroup("Responsável") {
                    VdPill("Todos", draft.owner == TicketFilters.Owner.ANY, { draft = draft.copy(owner = TicketFilters.Owner.ANY) })
                    VdPill("Meus", draft.owner == TicketFilters.Owner.ME, { draft = draft.copy(owner = TicketFilters.Owner.ME) })
                    VdPill("Sem responsável", draft.owner == TicketFilters.Owner.NONE, { draft = draft.copy(owner = TicketFilters.Owner.NONE) })
                }
                FilterGroup("Prioridade") {
                    VdPill("Todas", draft.priority == null, { draft = draft.copy(priority = null) })
                    PRIORITY_OPTIONS.forEach { (value, label) ->
                        VdPill(label, draft.priority == value, { draft = draft.copy(priority = value) }, dotColor = ticketPriorityVisual(value).second)
                    }
                }
                FilterGroup("Departamento") {
                    if (departments == null) LoadingChip()
                    else {
                        VdPill("Todos", draft.departmentId == null, { draft = draft.copy(departmentId = null, departmentName = null) })
                        departments.forEach { d ->
                            VdPill(d.name, draft.departmentId == d.id, { draft = draft.copy(departmentId = d.id, departmentName = d.name) })
                        }
                    }
                }
                FilterGroup("Status") {
                    if (statuses == null) LoadingChip()
                    else {
                        VdPill("Todos", draft.statusId == null, { draft = draft.copy(statusId = null, statusName = null) })
                        statuses.forEach { s ->
                            val name = s.description ?: "#${s.id}"
                            VdPill(name, draft.statusId == s.id, { draft = draft.copy(statusId = s.id, statusName = name) })
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                br.com.vipdesk.mobile.ui.components.VdButton("Cancelar", onClick = onDismiss,
                    style = br.com.vipdesk.mobile.ui.components.VdButtonStyle.Secondary, modifier = Modifier.weight(1f))
                br.com.vipdesk.mobile.ui.components.VdButton("Aplicar", onClick = { onApply(draft) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        br.com.vipdesk.mobile.ui.components.VdSectionLabel(title)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) { content() }
    }
}

@Composable
private fun LoadingChip() {
    CircularProgressIndicator(color = AppTheme.colors.primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
}

/** Barra de seleção em massa (tela 14): fundo primary, contador e ações. */
@Composable
private fun SelectionBar(
    count: Int, busy: Boolean,
    onClose: () -> Unit, onSelectAll: () -> Unit,
    onAssign: () -> Unit, onStatus: () -> Unit, onCloseTickets: () -> Unit
) {
    val c = AppTheme.colors
    Column(Modifier.fillMaxWidth().background(c.primary).statusBarsPadding().padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 8.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.Close, "Sair da seleção", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Text(
                "$count ${if (count == 1) "selecionado" else "selecionados"}",
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f)
            )
            if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            else Text("Selecionar todos", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White,
                modifier = Modifier.clickable(onClick = onSelectAll).padding(8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BulkAction(Icons.Outlined.PersonAdd, "Atribuir", !busy, onAssign, Modifier.weight(1f))
            BulkAction(Icons.Outlined.Flag, "Status", !busy, onStatus, Modifier.weight(1f))
            BulkAction(Icons.Outlined.TaskAlt, "Fechar", !busy, onCloseTickets, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BulkAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .background(Color.White.copy(alpha = 0.16f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(6.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SheetFrame(title: String, subtitle: String?, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val c = AppTheme.colors
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface, dragHandle = { br.com.vipdesk.mobile.ui.components.VdSheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            subtitle?.let { Text(it, fontSize = 12.sp, color = c.muted, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)) }
            content()
        }
    }
}

@Composable
private fun AssignSheet(count: Int, agents: List<br.com.vipdesk.mobile.data.model.User>?, onPick: (br.com.vipdesk.mobile.data.model.User) -> Unit, onDismiss: () -> Unit) {
    val c = AppTheme.colors
    var q by remember { mutableStateOf("") }
    SheetFrame("Atribuir $count ${if (count == 1) "ticket" else "tickets"}", "Escolha o responsável.", onDismiss) {
        VdSearchField(value = q, onValueChange = { q = it }, placeholder = "Buscar atendente…")
        Spacer(Modifier.height(6.dp))
        if (agents == null) {
            Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary, modifier = Modifier.size(22.dp)) }
        } else {
            val list = agents.filter { q.isBlank() || it.name.contains(q.trim(), true) }
            LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                items(list, key = { it.id }) { u ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(u) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        VdAvatar(name = u.name, size = 32.dp, fontSize = 12, agent = true)
                        Column(Modifier.weight(1f)) {
                            Text(u.name, fontSize = 14.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(u.email, fontSize = 11.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (list.isEmpty()) item { Text("Nenhum atendente encontrado.", fontSize = 13.sp, color = c.muted, modifier = Modifier.padding(vertical = 12.dp)) }
            }
        }
    }
}

@Composable
private fun BulkStatusSheet(count: Int, statuses: List<br.com.vipdesk.mobile.data.model.TicketStatusOption>?, onPick: (br.com.vipdesk.mobile.data.model.TicketStatusOption, String?) -> Unit, onDismiss: () -> Unit) {
    val c = AppTheme.colors
    var pending by remember { mutableStateOf<br.com.vipdesk.mobile.data.model.TicketStatusOption?>(null) }
    var reason by remember { mutableStateOf("") }
    SheetFrame("Status de $count ${if (count == 1) "ticket" else "tickets"}", "O novo status vale para todos os selecionados.", onDismiss) {
        val p = pending
        when {
            statuses == null -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary, modifier = Modifier.size(22.dp)) }
            p != null -> {
                // Status que pausa o SLA exige o motivo da pendência (regra do backend)
                Text("\"${p.description}\" pausa o SLA. Informe o motivo da pendência.", fontSize = 13.sp, color = c.text)
                Spacer(Modifier.height(8.dp))
                br.com.vipdesk.mobile.ui.components.VdInput(label = "Motivo", value = reason, onValueChange = { reason = it }, placeholder = "Ex.: aguardando retorno do cliente")
                Spacer(Modifier.height(12.dp))
                br.com.vipdesk.mobile.ui.components.VdButton("Aplicar", onClick = { if (reason.isNotBlank()) onPick(p, reason.trim()) }, modifier = Modifier.fillMaxWidth())
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                statuses.forEach { st ->
                    Row(
                        Modifier.fillMaxWidth().clickable { if (st.pauseSla == true) pending = st else onPick(st, null) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val (bg, fg) = ticketStatusTint(st.description ?: "")
                        VdTag(st.description ?: "#${st.id}", color = fg, background = bg)
                        Spacer(Modifier.weight(1f))
                        Text("${st.progressPercentage ?: 0}%", fontSize = 12.sp, color = c.muted)
                    }
                    androidx.compose.material3.HorizontalDivider(color = c.divider)
                }
            }
        }
    }
}

@Composable
private fun CloseConfirmSheet(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    SheetFrame(
        "Fechar $count ${if (count == 1) "ticket" else "tickets"}?",
        "Eles vão para o status de finalização da empresa. Tickets sem os campos obrigatórios para finalizar ficam de fora e o motivo aparece em seguida.",
        onDismiss
    ) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            br.com.vipdesk.mobile.ui.components.VdButton("Cancelar", onClick = onDismiss, style = br.com.vipdesk.mobile.ui.components.VdButtonStyle.Secondary, modifier = Modifier.weight(1f))
            br.com.vipdesk.mobile.ui.components.VdButton("Fechar", onClick = onConfirm, style = br.com.vipdesk.mobile.ui.components.VdButtonStyle.Success, modifier = Modifier.weight(1f))
        }
    }
}
