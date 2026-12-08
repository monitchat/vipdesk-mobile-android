package br.com.vipdesk.mobile.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.vipdesk.mobile.ui.components.VdCard
import br.com.vipdesk.mobile.ui.components.VdDivider
import br.com.vipdesk.mobile.ui.components.VdSectionLabel
import br.com.vipdesk.mobile.ui.components.VdSubHeader
import br.com.vipdesk.mobile.ui.components.VdToggle
import br.com.vipdesk.mobile.ui.modules.apiGet
import br.com.vipdesk.mobile.ui.modules.apiPut
import br.com.vipdesk.mobile.ui.theme.AppTheme
import com.google.gson.JsonObject
import kotlinx.coroutines.launch

/** Categorias que geram push no celular, na ordem e com os textos do web. */
private val CATEGORIES = listOf(
    Triple("messages", "Novas mensagens", "Mensagens de clientes nas conversas em que você é o responsável."),
    Triple("tickets", "Tickets", "Ticket atribuído a você, transferência, SLA."),
    Triple("comments", "Comentários e menções", "Quando alguém te menciona (@você) ou @todos."),
    Triple("approvals", "Aprovações", "Nova solicitação para você e a decisão das que você pediu."),
    Triple("crm", "CRM / Vendas", "Negócio atribuído, atividades e lembretes."),
    Triple("kanban", "Kanban / Tarefas", "Tarefa atribuída, comentário no card, prazo."),
    Triple("meet", "Reuniões", "Convite para videochamada."),
    Triple("system", "Sistema", "Avisos da plataforma e comunicados do admin.")
)

/**
 * Preferências do push no celular (canal `mobile`, separado do pop-up do
 * navegador). Lê e grava user/me/notification-preferences, preservando os
 * outros canais de cada categoria.
 */
@Composable
fun NotificationPrefsScreen(onBack: () -> Unit) {
    val c = AppTheme.colors
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var master by remember { mutableStateOf(true) }
    var prefs by remember { mutableStateOf(JsonObject()) }
    var supported by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        apiGet("user/me/notification-preferences").fold(
            onSuccess = { el ->
                val o = el.asJsonObject
                master = o.get("notifications_enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
                prefs = o.get("notification_preferences")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
                supported = o.get("channels")?.takeIf { it.isJsonArray }?.asJsonArray?.any { it.asString == "mobile" } == true
            },
            onFailure = { error = it.message }
        )
        loading = false
    }

    fun channelOn(category: String): Boolean {
        val p = prefs.get(category) ?: return true
        if (p.isJsonPrimitive) return p.asBoolean
        val ch = p.asJsonObject.get("mobile") ?: return true
        return ch.asBoolean
    }

    fun save(newPrefs: JsonObject, newMaster: Boolean) {
        val oldPrefs = prefs; val oldMaster = master
        prefs = newPrefs; master = newMaster; saving = true
        scope.launch {
            apiPut("user/me/notification-preferences", JsonObject().apply {
                addProperty("notifications_enabled", newMaster)
                add("notification_preferences", newPrefs)
            }).onFailure { prefs = oldPrefs; master = oldMaster; error = it.message ?: "Não foi possível salvar" }
            saving = false
        }
    }

    fun toggle(category: String) {
        val next = prefs.deepCopy()
        val current = next.get(category)
        // Formato antigo (bool para todos os canais) vira objeto preservando os outros
        val obj = when {
            current == null -> JsonObject()
            current.isJsonPrimitive -> JsonObject().apply {
                listOf("bell", "push", "sound").forEach { addProperty(it, current.asBoolean) }
            }
            else -> current.asJsonObject.deepCopy()
        }
        obj.addProperty("mobile", !channelOn(category))
        next.add(category, obj)
        save(next, master)
    }

    Column(Modifier.fillMaxSize().background(c.background)) {
        VdSubHeader(title = "Notificações no celular", subtitle = "Perfil › Notificações", onBack = onBack)
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!supported) {
                    Row(
                        Modifier.fillMaxWidth().background(c.primarySurface, RoundedCornerShape(10.dp)).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.Info, null, tint = c.primary, modifier = Modifier.size(18.dp))
                        Text(
                            "O push no celular ainda não foi ativado no servidor. Assim que for, estas opções passam a valer.",
                            fontSize = 13.sp, color = c.text, lineHeight = 18.sp
                        )
                    }
                }
                error?.let { Text(it, fontSize = 12.sp, color = c.danger) }
                VdCard(padding = 0.dp) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Receber notificações", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                            Text("Desligado, nenhuma notificação é enviada (também no navegador).", fontSize = 12.sp, color = c.muted)
                        }
                        VdToggle(checked = master, onToggle = { if (!saving) save(prefs, !master) })
                    }
                }
                VdSectionLabel("Por tipo", Modifier.padding(start = 4.dp))
                VdCard(padding = 0.dp) {
                    Column(Modifier.padding(horizontal = 14.dp)) {
                        CATEGORIES.forEachIndexed { i, (key, label, hint) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(label, fontSize = 14.sp, color = if (master) c.text else c.muted)
                                    Text(hint, fontSize = 12.sp, color = c.muted, lineHeight = 16.sp)
                                }
                                VdToggle(checked = master && channelOn(key), onToggle = { if (master && !saving) toggle(key) })
                            }
                            if (i < CATEGORIES.lastIndex) VdDivider()
                        }
                    }
                }
                Text(
                    "Estas opções valem só para o celular. Pop-up e som do navegador são ajustados no VipDesk web.",
                    fontSize = 12.sp, color = c.muted, modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
