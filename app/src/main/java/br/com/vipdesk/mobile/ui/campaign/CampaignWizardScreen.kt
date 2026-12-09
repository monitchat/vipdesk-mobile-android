package br.com.vipdesk.mobile.ui.campaign

import br.com.vipdesk.mobile.ui.theme.Tint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.vipdesk.mobile.di.AppContainer
import br.com.vipdesk.mobile.ui.components.VdButton
import br.com.vipdesk.mobile.ui.components.VdButtonStyle
import br.com.vipdesk.mobile.ui.components.VdInput
import br.com.vipdesk.mobile.ui.components.VdPill
import br.com.vipdesk.mobile.ui.components.VdSearchField
import br.com.vipdesk.mobile.ui.components.VdSectionLabel
import br.com.vipdesk.mobile.ui.components.VdSubHeader
import br.com.vipdesk.mobile.ui.modules.apiError
import br.com.vipdesk.mobile.ui.modules.apiGet
import br.com.vipdesk.mobile.ui.modules.arr
import br.com.vipdesk.mobile.ui.modules.bool
import br.com.vipdesk.mobile.ui.modules.int
import br.com.vipdesk.mobile.ui.modules.objects
import br.com.vipdesk.mobile.ui.modules.rows
import br.com.vipdesk.mobile.ui.modules.str
import br.com.vipdesk.mobile.ui.theme.AppTheme
import com.google.gson.JsonObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class AccountOpt(val id: Int, val phone: String, val official: Boolean, val canSpam: Boolean, val connected: Boolean)
private data class GroupOpt(val id: Int, val name: String, val contactIds: Set<Int>)
private data class SegmentOpt(val id: Int, val name: String, val count: Int?)
private data class ContactOpt(val id: Int, val name: String, val phone: String?)

private val STEPS = listOf("Público", "Mensagem", "Agendamento", "Revisão")

/**
 * Wizard de campanha (telas 26–27): Público · Mensagem · Agendamento · Revisão.
 * Cria por POST campaing com o mesmo payload do web. As regras do web valem:
 * só números com envio em massa liberado; template só em número da API oficial.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CampaignWizardScreen(onBack: () -> Unit, onCreated: (String) -> Unit) {
    val c = AppTheme.colors
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf(CampaignDraft()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var accounts by remember { mutableStateOf<List<AccountOpt>?>(null) }
    var groups by remember { mutableStateOf<List<GroupOpt>?>(null) }
    var segments by remember { mutableStateOf<List<SegmentOpt>?>(null) }
    var pickedContacts by remember { mutableStateOf<List<ContactOpt>>(emptyList()) }
    var templates by remember { mutableStateOf<List<JsonObject>?>(null) }

    androidx.activity.compose.BackHandler { if (step > 0) { step--; error = null } else onBack() }

    LaunchedEffect(Unit) {
        apiGet("social/whatsapp", mapOf("take" to "100")).onSuccess { el ->
            accounts = el.rows().first.mapNotNull { o ->
                val id = o.int("id") ?: return@mapNotNull null
                AccountOpt(id, o.str("phone_number") ?: "#$id", o.bool("whatsapp_official_account") == true, o.bool("can_spam") == true, o.bool("connected") == true)
            }
        }.onFailure { accounts = emptyList(); error = it.message }
        apiGet("group", mapOf("take" to "100")).onSuccess { el ->
            groups = el.rows().first.mapNotNull { o ->
                val id = o.int("id") ?: return@mapNotNull null
                GroupOpt(id, o.str("name") ?: "Grupo $id", o.arr("contacts")?.objects()?.mapNotNull { it.int("id") }?.toSet().orEmpty())
            }
        }.onFailure { groups = emptyList() }
        apiGet("contact-segments").onSuccess { el ->
            segments = el.rows().first.mapNotNull { o ->
                val id = o.int("id") ?: return@mapNotNull null
                SegmentOpt(id, o.str("name") ?: "Segmento $id", o.int("contact_count_cached"))
            }
        }.onFailure { segments = emptyList() }
    }

    // Templates só para número da API oficial
    LaunchedEffect(draft.accountId, draft.official) {
        templates = null
        val id = draft.accountId ?: return@LaunchedEffect
        if (!draft.official) return@LaunchedEffect
        apiGet("social/$id/templates").onSuccess { el ->
            templates = el.takeIf { it.isJsonObject }?.asJsonObject?.arr("templates")?.objects().orEmpty()
                .filter { (it.str("language") ?: "pt_BR") == "pt_BR" && it.str("name")?.contains("sample") != true }
        }.onFailure { templates = emptyList(); error = it.message }
    }

    // Estimativa do público: contatos dos grupos + avulsos (sem duplicar) + segmento
    val audienceCount = remember(draft.groupIds, draft.contactIds, draft.segmentId, groups, segments) {
        val ids = (groups.orEmpty().filter { it.id in draft.groupIds }.flatMap { it.contactIds } + draft.contactIds).toSet()
        ids.size + (segments.orEmpty().firstOrNull { it.id == draft.segmentId }?.count ?: 0)
    }

    fun next() {
        val problem = when (step) {
            0 -> CampaignPayload.validateAudience(draft)
            1 -> CampaignPayload.validateMessage(draft)
            2 -> CampaignPayload.validateSchedule(draft)
            else -> null
        }
        error = problem
        if (problem == null) step++
    }

    fun submit() {
        CampaignPayload.validateSchedule(draft)?.let { error = it; step = 2; return }
        busy = true; error = null
        scope.launch {
            val me = AppContainer.tokenManager.getUserId()
            val r = runCatching { AppContainer.apiService.postRaw("campaing", CampaignPayload.build(draft, me)) }
            busy = false
            r.fold(
                onSuccess = { resp ->
                    val status = resp.body()?.takeIf { it.isJsonObject }?.asJsonObject?.str("status")
                    if (resp.isSuccessful && status != "error") onCreated("Campanha agendada para ${draft.start.format(DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm"))}")
                    else error = apiError(resp.errorBody()?.string(), "Não foi possível criar a campanha (${resp.code()})")
                },
                onFailure = { error = "Sem conexão com a internet" }
            )
        }
    }

    Column(Modifier.fillMaxSize().background(c.background).imePadding()) {
        VdSubHeader(title = "Nova campanha", subtitle = "Campanhas › ${STEPS[step]}", onBack = { if (step > 0) { step--; error = null } else onBack() })
        Stepper(step)
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> AudienceStep(
                    draft, accounts, groups, segments, pickedContacts, audienceCount,
                    onDraft = { draft = it; error = null },
                    onPickContact = { ct -> if (pickedContacts.none { it.id == ct.id }) pickedContacts = pickedContacts + ct; draft = draft.copy(contactIds = draft.contactIds + ct.id) },
                    onRemoveContact = { id -> pickedContacts = pickedContacts.filterNot { it.id == id }; draft = draft.copy(contactIds = draft.contactIds - id) }
                )
                1 -> MessageStep(draft, templates, onDraft = { draft = it; error = null })
                2 -> ScheduleStep(draft, onDraft = { draft = it; error = null })
                else -> ReviewStep(draft, accounts, audienceCount)
            }
            error?.let {
                Row(Modifier.fillMaxWidth().background(Tint.roseBg, RoundedCornerShape(8.dp)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Info, null, tint = Tint.roseFg, modifier = Modifier.size(16.dp))
                    Text(it, fontSize = 13.sp, color = Tint.roseFg)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VdButton(if (step == 0) "Cancelar" else "Voltar", onClick = { if (step > 0) { step--; error = null } else onBack() },
                style = VdButtonStyle.Secondary, modifier = Modifier.weight(1f))
            if (busy) {
                Box(Modifier.weight(1f).height(46.dp).background(c.primary, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                }
            } else {
                VdButton(if (step == STEPS.lastIndex) "Agendar campanha" else "Continuar", onClick = { if (step == STEPS.lastIndex) submit() else next() }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Stepper(step: Int) {
    val c = AppTheme.colors
    Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        STEPS.forEachIndexed { i, label ->
            val active = i <= step
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(24.dp).background(if (active) c.primary else c.surface, CircleShape).border(1.dp, if (active) c.primary else c.border, CircleShape), contentAlignment = Alignment.Center) {
                    if (i < step) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    else Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else c.muted)
                }
                Text(label, fontSize = 10.sp, color = if (i == step) c.primary else c.muted, modifier = Modifier.padding(top = 3.dp))
            }
            if (i < STEPS.lastIndex) Box(Modifier.weight(1f).padding(horizontal = 4.dp).padding(bottom = 14.dp).height(2.dp).background(if (i < step) c.primary else c.divider))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudienceStep(
    d: CampaignDraft, accounts: List<AccountOpt>?, groups: List<GroupOpt>?, segments: List<SegmentOpt>?,
    picked: List<ContactOpt>, count: Int,
    onDraft: (CampaignDraft) -> Unit, onPickContact: (ContactOpt) -> Unit, onRemoveContact: (Int) -> Unit
) {
    val c = AppTheme.colors
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ContactOpt>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = emptyList(); searching = false; return@LaunchedEffect }
        delay(350)
        searching = true
        apiGet("contact", mapOf("search" to q.trim(), "take" to "8")).onSuccess { el ->
            results = el.rows().first.mapNotNull { o -> o.int("id")?.let { ContactOpt(it, o.str("name") ?: "Contato", o.str("phone_number")) } }
        }
        searching = false
    }

    VdInput(label = "Nome da campanha", value = d.title, onValueChange = { onDraft(d.copy(title = it.take(60))) }, placeholder = "Ex.: Promoção de Natal")

    VdSectionLabel("Número que envia")
    when {
        accounts == null -> CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        accounts.isEmpty() -> Text("Nenhum número de WhatsApp na empresa.", fontSize = 13.sp, color = c.muted)
        else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            accounts.forEach { a ->
                val selected = d.accountId == a.id
                val enabled = a.canSpam
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (selected) c.primarySurface else c.surface, RoundedCornerShape(10.dp))
                        .border(1.dp, if (selected) c.primary else c.divider, RoundedCornerShape(10.dp))
                        .clickable(enabled = enabled) { onDraft(d.copy(accountId = a.id, official = a.official, template = null, templateParams = emptyList(), batchSize = if (a.official) 500 else 100)) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(br.com.vipdesk.mobile.ui.channels.formatPhone(a.phone), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (enabled) c.text else c.muted)
                        Text(
                            when {
                                !enabled -> "Envio em massa desativado para este número"
                                a.official -> "API oficial · envia templates aprovados"
                                else -> "API não oficial · texto livre"
                            } + if (!a.connected) " · desconectado" else "",
                            fontSize = 11.sp, color = c.muted
                        )
                    }
                    if (selected) Icon(Icons.Outlined.Check, null, tint = c.primary, modifier = Modifier.size(18.dp))
                }
            }
            if (accounts.none { it.canSpam }) {
                Text("Nenhum número tem o envio em massa liberado. Isso é ajustado no VipDesk web, em Configurações › Canais.", fontSize = 12.sp, color = c.muted)
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        VdSectionLabel("Público", Modifier.weight(1f))
        Text(if (count > 0) "≈ $count contatos" else "nenhum contato", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (count > 0) c.primary else c.muted)
    }
    Text("Grupos", fontSize = 12.sp, color = c.textTertiary)
    when {
        groups == null -> CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        groups.isEmpty() -> Text("Nenhum grupo de contatos.", fontSize = 12.sp, color = c.muted)
        else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            groups.forEach { g ->
                VdPill(g.name, g.id in d.groupIds, { onDraft(d.copy(groupIds = if (g.id in d.groupIds) d.groupIds - g.id else d.groupIds + g.id)) }, count = g.contactIds.size)
            }
        }
    }
    Text("Segmento", fontSize = 12.sp, color = c.textTertiary)
    when {
        segments == null -> CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        segments.isEmpty() -> Text("Nenhum segmento criado.", fontSize = 12.sp, color = c.muted)
        else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            segments.forEach { s ->
                VdPill(s.name, d.segmentId == s.id, { onDraft(d.copy(segmentId = if (d.segmentId == s.id) null else s.id)) }, count = s.count)
            }
        }
    }
    Text("Contatos avulsos", fontSize = 12.sp, color = c.textTertiary)
    VdSearchField(value = q, onValueChange = { q = it }, placeholder = "Buscar por nome ou telefone")
    if (searching) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
        Text("Buscando…", fontSize = 12.sp, color = c.muted)
    } else if (q.trim().length >= 2 && results.isEmpty()) Text("Nenhum contato encontrado.", fontSize = 12.sp, color = c.muted)
    results.filter { r -> picked.none { it.id == r.id } }.take(6).forEach { r ->
        Row(Modifier.fillMaxWidth().clickable { onPickContact(r); q = "" }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.name, fontSize = 14.sp, color = c.text)
                r.phone?.let { Text(it, fontSize = 11.sp, color = c.muted) }
            }
            Text("Adicionar", fontSize = 12.sp, color = c.primary, fontWeight = FontWeight.Medium)
        }
    }
    if (picked.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        picked.forEach { p ->
            Row(
                Modifier.background(c.primarySurface, RoundedCornerShape(16.dp)).clickable { onRemoveContact(p.id) }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(p.name, fontSize = 12.sp, color = c.primary)
                Icon(Icons.Outlined.Close, "Remover", tint = c.primary, modifier = Modifier.size(12.dp))
            }
        }
    }
    Text("Contatos que pediram para não receber (opt-out) ficam de fora automaticamente.", fontSize = 11.sp, color = c.muted)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageStep(d: CampaignDraft, templates: List<JsonObject>?, onDraft: (CampaignDraft) -> Unit) {
    val c = AppTheme.colors
    if (d.official) {
        VdSectionLabel("Template aprovado (Meta)")
        when {
            templates == null -> CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            templates.isEmpty() -> Text("Nenhum template aprovado em português para este número.", fontSize = 13.sp, color = c.muted)
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                templates.forEach { t ->
                    val name = t.str("name") ?: return@forEach
                    VdPill(name, d.template?.str("name") == name, {
                        onDraft(d.copy(template = t, templateParams = List(CampaignPayload.variableCount(t)) { "" }))
                    })
                }
            }
        }
        d.template?.let { t ->
            val n = CampaignPayload.variableCount(t)
            if (n > 0) {
                VdSectionLabel("Variáveis")
                Text("O mesmo valor vai para todos os contatos, como no web.", fontSize = 11.sp, color = c.muted)
                (0 until n).forEach { i ->
                    VdInput(
                        label = "{{${i + 1}}}", value = d.templateParams.getOrNull(i).orEmpty(),
                        onValueChange = { v -> onDraft(d.copy(templateParams = d.templateParams.toMutableList().also { l -> while (l.size < n) l.add(""); l[i] = v })) },
                        placeholder = "Valor da variável ${i + 1}"
                    )
                }
            }
        }
    } else {
        VdSectionLabel("Mensagem")
        Box(
            Modifier.fillMaxWidth().heightIn(min = 120.dp).background(c.surface, RoundedCornerShape(8.dp)).border(1.dp, c.border, RoundedCornerShape(8.dp)).padding(12.dp)
        ) {
            if (d.message.isEmpty()) Text("Olá! Temos uma novidade para você…", fontSize = 14.sp, color = c.placeholder)
            BasicTextField(
                value = d.message, onValueChange = { onDraft(d.copy(message = it)) },
                textStyle = TextStyle(fontSize = 14.sp, color = c.text), cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text("Número da API não oficial: use com moderação para não ter o número bloqueado pelo WhatsApp.", fontSize = 11.sp, color = c.muted)
    }

    // Prévia estilo WhatsApp
    val preview = d.template?.let { CampaignPayload.renderTemplate(it, d.templateParams) } ?: d.message
    if (preview.isNotBlank()) {
        VdSectionLabel("Prévia")
        Box(Modifier.fillMaxWidth().background(AppTheme.colors.chatBackground, RoundedCornerShape(10.dp)).padding(12.dp)) {
            Column(
                Modifier.widthIn(max = 280.dp).background(AppTheme.colors.surface, RoundedCornerShape(topStart = 2.dp, topEnd = 10.dp, bottomStart = 10.dp, bottomEnd = 10.dp)).padding(10.dp)
            ) {
                Text(preview, fontSize = 14.sp, color = AppTheme.colors.text, lineHeight = 19.sp)
                Text(LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm")), fontSize = 10.sp, color = AppTheme.colors.muted, modifier = Modifier.align(Alignment.End))
            }
        }
    }
}

@Composable
private fun ScheduleStep(d: CampaignDraft, onDraft: (CampaignDraft) -> Unit) {
    val c = AppTheme.colors
    val context = LocalContext.current
    val dateFmt = DateTimeFormatter.ofPattern("EEE, dd 'de' MMM", Locale("pt", "BR"))
    VdSectionLabel("Início")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PickerBox(d.start.format(dateFmt), Modifier.weight(1f)) {
            android.app.DatePickerDialog(context, { _, y, m, day -> onDraft(d.copy(start = d.start.withYear(y).withMonth(m + 1).withDayOfMonth(day))) },
                d.start.year, d.start.monthValue - 1, d.start.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
        }
        PickerBox(d.start.format(DateTimeFormatter.ofPattern("HH:mm")), Modifier.weight(1f)) {
            android.app.TimePickerDialog(context, { _, h, min -> onDraft(d.copy(start = d.start.withHour(h).withMinute(min))) }, d.start.hour, d.start.minute, true).show()
        }
    }
    Text("O envio precisa começar daqui a pelo menos 6 minutos.", fontSize = 11.sp, color = c.muted)

    VdSectionLabel("Janela de envio")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stepper("Das", "%02dh".format(d.minHour), { onDraft(d.copy(minHour = (d.minHour - 1).coerceAtLeast(0))) }, { onDraft(d.copy(minHour = (d.minHour + 1).coerceAtMost(23))) }, Modifier.weight(1f))
        Stepper("Até", "%02dh".format(d.maxHour), { onDraft(d.copy(maxHour = (d.maxHour - 1).coerceAtLeast(1))) }, { onDraft(d.copy(maxHour = (d.maxHour + 1).coerceAtMost(24))) }, Modifier.weight(1f))
    }
    VdSectionLabel("Contatos por lote")
    val step = if (d.official) 50 else 10
    val max = if (d.official) 1000 else 100
    Stepper("Lote", "${d.batchSize}", { onDraft(d.copy(batchSize = (d.batchSize - step).coerceAtLeast(1))) }, { onDraft(d.copy(batchSize = (d.batchSize + step).coerceAtMost(max))) }, Modifier.fillMaxWidth())
    Text("Cada lote sai como uma campanha, com intervalo entre um lote e outro.", fontSize = 11.sp, color = c.muted)

    VdSectionLabel("Quem atende as respostas")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        VdPill("Eu", !d.withoutResponsible, { onDraft(d.copy(withoutResponsible = false)) })
        VdPill("Sem responsável (fila)", d.withoutResponsible, { onDraft(d.copy(withoutResponsible = true)) })
    }
}

@Composable
private fun PickerBox(text: String, modifier: Modifier, onClick: () -> Unit) {
    val c = AppTheme.colors
    Box(
        modifier.height(44.dp).background(c.surface, RoundedCornerShape(8.dp)).border(1.dp, c.border, RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) { Text(text, fontSize = 14.sp, color = c.text) }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier) {
    val c = AppTheme.colors
    Row(
        modifier.height(44.dp).background(c.surface, RoundedCornerShape(8.dp)).border(1.dp, c.border, RoundedCornerShape(8.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.sp, color = c.muted, modifier = Modifier.padding(start = 12.dp))
        Spacer(Modifier.weight(1f))
        Text("−", fontSize = 20.sp, color = c.primary, modifier = Modifier.clickable(onClick = onMinus).padding(horizontal = 14.dp))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        Text("+", fontSize = 20.sp, color = c.primary, modifier = Modifier.clickable(onClick = onPlus).padding(horizontal = 14.dp))
    }
}

@Composable
private fun ReviewStep(d: CampaignDraft, accounts: List<AccountOpt>?, count: Int) {
    val c = AppTheme.colors
    val account = accounts?.firstOrNull { it.id == d.accountId }
    val batches = if (count > 0) (count + d.batchSize - 1) / d.batchSize else 0
    Text("Revise antes de agendar", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = c.text)
    ReviewRow("Campanha", d.title.trim())
    ReviewRow("Número", account?.let { br.com.vipdesk.mobile.ui.channels.formatPhone(it.phone) } ?: "—")
    ReviewRow("Público", "≈ $count contatos" + if (batches > 1) " em $batches lotes" else "")
    ReviewRow("Mensagem", d.template?.str("name")?.let { "Template $it" } ?: "Texto livre")
    ReviewRow("Início", d.start.format(DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm")))
    ReviewRow("Janela", "%02dh às %02dh".format(d.minHour, d.maxHour))
    ReviewRow("Respostas", if (d.withoutResponsible) "Fila (sem responsável)" else "Você")
    Row(Modifier.fillMaxWidth().background(Tint.yellowBg, RoundedCornerShape(8.dp)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Info, null, tint = Tint.yellowFg, modifier = Modifier.size(16.dp))
        Text("Depois de agendada, a campanha pode ser pausada ou excluída na lista até o horário de início.", fontSize = 12.sp, color = Tint.yellowDeep)
    }
}

@Composable
private fun ReviewRow(label: String, value: String) {
    val c = AppTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 13.sp, color = c.muted, modifier = Modifier.weight(0.35f))
        Text(value, fontSize = 13.sp, color = c.text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(0.65f))
    }
}
