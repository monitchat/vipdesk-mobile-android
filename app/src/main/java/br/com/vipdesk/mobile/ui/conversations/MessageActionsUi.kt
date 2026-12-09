package br.com.vipdesk.mobile.ui.conversations

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import br.com.vipdesk.mobile.data.model.Message
import br.com.vipdesk.mobile.ui.components.VdAvatar
import br.com.vipdesk.mobile.ui.components.VdButton
import br.com.vipdesk.mobile.ui.components.VdDivider
import br.com.vipdesk.mobile.ui.components.VdInput
import br.com.vipdesk.mobile.ui.components.VdSearchField
import br.com.vipdesk.mobile.ui.components.VdSheetHandle
import br.com.vipdesk.mobile.ui.components.centeredTextStyle
import br.com.vipdesk.mobile.ui.conversations.MessageMenu.Action
import br.com.vipdesk.mobile.ui.theme.AppTheme
import br.com.vipdesk.mobile.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

/** Rótulo e ícone de cada ação (textos do web). */
private fun Action.visual(m: Message): Pair<String, ImageVector> = when (this) {
    Action.REPLY -> "Responder" to Icons.AutoMirrored.Outlined.Reply
    Action.COPY -> "Copiar texto" to Icons.Outlined.ContentCopy
    Action.COMMENT -> "Comentar" to Icons.Outlined.AddComment
    Action.DOWNLOAD_MEDIA -> (if (m.messageType == 1) "Baixar vídeo" else "Baixar imagem") to Icons.Outlined.Download
    Action.SHARE_MEDIA -> "Compartilhar" to Icons.Outlined.Share
    Action.FORWARD_MEDIA -> "Enviar para outra conversa" to Icons.AutoMirrored.Outlined.Send
    Action.DOWNLOAD_AUDIO -> "Baixar áudio" to Icons.Outlined.Download
    Action.TRANSCRIBE -> "Transcrever" to Icons.AutoMirrored.Outlined.Notes
    Action.PIN -> "Fixar" to Icons.Outlined.PushPin
    Action.UNPIN -> "Desafixar" to Icons.Outlined.PushPin
    Action.RESEND -> "Enviar novamente" to Icons.Outlined.Refresh
    Action.RERUN_FLOW -> "Reexecutar Flow Agent" to Icons.Outlined.SmartToy
    Action.REVEAL_CPF -> "Mostrar CPF" to Icons.Outlined.Visibility
    Action.HIDE_SENSITIVE -> "Ocultar conteúdo" to Icons.Outlined.VisibilityOff
    Action.REVEAL_SENSITIVE -> "Exibir conteúdo oculto" to Icons.Outlined.Visibility
    Action.DELETE -> "Apagar" to Icons.Outlined.DeleteOutline
}

/** Ações que pedem um segundo toque, com o aviso do que vai acontecer (como no web). */
private fun Action.confirmText(): String? = when (this) {
    Action.DELETE -> "Toque de novo para apagar. A mensagem some do VipDesk e, quando o canal permite, do aparelho do contato."
    Action.HIDE_SENSITIVE -> "Toque de novo para confirmar. O texto some para todos os usuários."
    else -> null
}

/** Autor como o web mostra na citação: atendente nas enviadas, "contato ~ telefone" nas recebidas. */
fun authorOf(m: Message): String =
    if (m.sender == 1) m.user?.name?.takeIf { it.isNotBlank() } ?: "Você"
    else listOfNotNull(m.contactName?.takeIf { it.isNotBlank() }, m.phoneNumber?.takeIf { it.isNotBlank() }).joinToString(" ~ ").ifBlank { "Contato" }

/** Prévia curta da mensagem (citação, banner de resposta, cabeçalho do menu). */
fun previewOf(m: Message): String = when {
    m.isDeleted -> "Mensagem apagada"
    m.plainText.isNotEmpty() -> m.plainText
    m.messageType == 4 -> "Imagem"
    m.messageType == 1 -> "Vídeo"
    m.messageType == 2 || m.messageType == 5 -> "Áudio"
    m.messageType == 3 -> m.fileName ?: "Documento"
    m.messageType == 12 -> "Localização"
    else -> "Mensagem"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageActionSheet(
    message: Message,
    menu: MessageMenu.Menu,
    myReaction: String?,
    onReact: (String) -> Unit,
    onAction: (Action) -> Unit,
    onDismiss: () -> Unit
) {
    val c = AppTheme.colors
    var confirming by remember { mutableStateOf<Action?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface, dragHandle = { VdSheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            // Cabeçalho: de quem é e o começo da mensagem
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
                Text(authorOf(message), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(previewOf(message), fontSize = 14.sp, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            if (menu.canReact) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MessageMenu.REACTIONS.forEach { emoji ->
                        val mine = emoji == myReaction
                        Box(
                            Modifier.size(46.dp).clip(CircleShape)
                                .background(if (mine) c.primarySurface else c.surfaceAlt)
                                .border(1.5.dp, if (mine) c.primary else Color.Transparent, CircleShape)
                                .clickable { onReact(emoji) },
                            contentAlignment = Alignment.Center
                        ) { Text(emoji, fontSize = 22.sp, style = centeredTextStyle(22.sp)) }
                    }
                }
            }
            if (menu.actions.isNotEmpty()) VdDivider()
            menu.actions.forEach { action ->
                val (label, icon) = action.visual(message)
                val destructive = action == Action.DELETE
                val tint = if (destructive) c.danger else c.textTertiary
                val armed = confirming == action
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .background(if (armed) (if (destructive) Tint.redBg else Tint.yellowBg) else Color.Transparent)
                        .clickable {
                            if (action.confirmText() != null && !armed) confirming = action else onAction(action)
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(label, fontSize = 15.sp, color = if (destructive) c.danger else c.text)
                        if (armed) Text(action.confirmText()!!, fontSize = 12.sp, color = if (destructive) Tint.redFg else Tint.yellowFg, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

/** Citação dentro da bolha e no banner de resposta (QuotedMessage do web). */
@Composable
fun QuotedBlock(quoted: Message, onBubble: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = AppTheme.colors
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (onBubble) c.surface.copy(alpha = if (c.isDark) 0.35f else 0.85f) else c.surfaceAlt)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    ) {
        Box(Modifier.width(3.dp).heightIn(min = 40.dp).background(c.primary))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(authorOf(quoted), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(previewOf(quoted), fontSize = 12.sp, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Faixa acima do campo: respondendo ou comentando uma mensagem. */
@Composable
fun ComposerContextBanner(title: String, message: Message, onClear: () -> Unit) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.muted, modifier = Modifier.padding(bottom = 4.dp))
            QuotedBlock(message, onBubble = false, modifier = Modifier.fillMaxWidth())
        }
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClear), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Close, "Cancelar", tint = c.muted, modifier = Modifier.size(20.dp))
        }
    }
}

/** Reações coladas embaixo da bolha. */
@Composable
fun ReactionChips(reactions: List<MessageMenu.Reaction>, alignEnd: Boolean) {
    val c = AppTheme.colors
    Row(
        Modifier.padding(top = 2.dp).let { if (alignEnd) it.padding(end = 6.dp) else it.padding(start = 6.dp) },
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        reactions.forEach { r ->
            Row(
                Modifier.height(24.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (r.mine) c.primarySurface else c.surface)
                    .border(1.dp, if (r.mine) c.primaryLight else c.divider, RoundedCornerShape(12.dp))
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(r.emoji, fontSize = 13.sp, style = centeredTextStyle(13.sp))
                if (r.count > 1) Text("${r.count}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary, style = centeredTextStyle(11.sp))
            }
        }
    }
}

/** "Enviar para outra conversa" (só imagem e vídeo, como no web). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardMediaSheet(
    search: suspend (String) -> List<ConversationDetailViewModel.ForwardTarget>,
    sending: Boolean,
    onSend: (ConversationDetailViewModel.ForwardTarget, String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = AppTheme.colors
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ConversationDetailViewModel.ForwardTarget>?>(null) }
    var selected by remember { mutableStateOf<ConversationDetailViewModel.ForwardTarget?>(null) }
    var caption by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(if (query.isEmpty()) 0 else 350)
        results = search(query.trim())
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface, dragHandle = { VdSheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Text("Enviar para outra conversa", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            Spacer(Modifier.height(12.dp))
            VdSearchField(query, { query = it }, "Buscar por nome ou telefone")
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 300.dp)) {
                val list = results
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = c.primary, strokeWidth = 2.dp)
                    list.isEmpty() -> Text("Nenhuma conversa encontrada.", fontSize = 13.sp, color = c.muted, modifier = Modifier.align(Alignment.Center))
                    else -> LazyColumn {
                        items(list, key = { it.conversationId }) { t ->
                            val on = selected?.conversationId == t.conversationId
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (on) c.primarySurface else Color.Transparent)
                                    .clickable { selected = t }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                VdAvatar(t.name, size = 36.dp, fontSize = 12)
                                Column(Modifier.weight(1f)) {
                                    Text(t.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    t.phone?.let { Text(it, fontSize = 12.sp, color = c.muted, maxLines = 1) }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            VdInput(label = "Legenda (opcional)", value = caption, onValueChange = { caption = it.take(1000) }, placeholder = "Escreva uma legenda")
            Spacer(Modifier.height(12.dp))
            VdButton(
                label = when { sending -> "Enviando…"; selected != null -> "Enviar para ${selected!!.name}"; else -> "Escolha uma conversa" },
                onClick = { selected?.let { onSend(it, caption.trim()) } },
                enabled = selected != null && !sending,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Baixar e compartilhar mídia de mensagem. */
object MediaSaver {
    fun download(context: Context, url: String, fileName: String) {
        runCatching {
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "VipDesk/$fileName")
            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(context, "Baixando $fileName", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(context, "Não foi possível baixar o arquivo", Toast.LENGTH_SHORT).show() }
    }

    /** Baixa para o cache e abre o compartilhamento do Android com o arquivo. */
    suspend fun share(context: Context, url: String, fileName: String, mime: String): Boolean = runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, fileName)
        withContext(Dispatchers.IO) { URL(url).openStream().use { input -> file.outputStream().use { input.copyTo(it) } } }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Compartilhar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun fileNameFor(m: Message, url: String): String {
        val fromUrl = url.substringAfterLast('/').substringBefore('?')
        return m.fileName?.takeIf { it.isNotBlank() } ?: fromUrl.ifBlank {
            when (m.messageType) { 1 -> "video_${m.id}.mp4"; 4 -> "imagem_${m.id}.jpg"; else -> "audio_${m.id}.ogg" }
        }
    }

    fun mimeFor(m: Message): String = m.mimeType?.takeIf { it.isNotBlank() } ?: when (m.messageType) {
        1 -> "video/*"; 4 -> "image/*"; else -> "audio/*"
    }
}
