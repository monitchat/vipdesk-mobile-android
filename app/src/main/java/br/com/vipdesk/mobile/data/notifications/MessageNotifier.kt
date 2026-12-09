package br.com.vipdesk.mobile.data.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.com.vipdesk.mobile.MainActivity
import br.com.vipdesk.mobile.R
import br.com.vipdesk.mobile.data.socket.SocketEvent
import br.com.vipdesk.mobile.data.socket.SocketService
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Conversa aberta na tela agora — mensagens dela não geram notificação. */
object ActiveConversation {
    @Volatile
    var id: Int? = null
}

/** Navegação pendente disparada por toque em notificação. */
object PendingNav {
    var conversationId by mutableStateOf<Int?>(null)
}

/**
 * Notificações do sistema para mensagens de clientes.
 *
 * Duas origens, mesma notificação (id = conversa, então uma substitui a outra):
 *  - push FCM (VipDeskMessagingService): o servidor já aplicou a regra do web —
 *    só o responsável pelo atendimento recebe;
 *  - socket (Pusher), enquanto o app está aberto: usado só quando o push não
 *    está configurado, e segue a mesma regra quando o evento traz o responsável.
 * Na tela bloqueada aparece só o nome do contato e "Nova mensagem".
 */
object MessageNotifier {

    const val EXTRA_CONVERSATION_ID = "conversation_id"
    private const val CHANNEL_ID = "messages"
    private const val GENERAL_CHANNEL_ID = "general"
    private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start(context: Context, socketService: SocketService) {
        if (started) return
        started = true
        createChannel(context)
        scope.launch {
            socketService.events.collect { event ->
                // Push configurado: o servidor avisa (com a regra do web); o socket não duplica.
                if (event is SocketEvent.MessageReceived && !br.com.vipdesk.mobile.data.push.PushRegistrar.registered) {
                    try {
                        handle(context.applicationContext, event.data)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Mensagens",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Novas mensagens de clientes"
                enableVibration(true)
            }
            val general = NotificationChannel(
                GENERAL_CHANNEL_ID,
                "Avisos",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Tickets, menções, aprovações e avisos do sistema" }
            context.getSystemService(NotificationManager::class.java)?.let {
                it.createNotificationChannel(channel)
                it.createNotificationChannel(general)
            }
        }
    }

    private fun handle(context: Context, json: JsonObject) {
        val msg = json.objOrNull("data") ?: json
        val conversation = msg.objOrNull("conversation") ?: json.objOrNull("conversation")

        val convId = msg.intOrNull("conversation_id")
            ?: conversation?.intOrNull("id")
            ?: return

        // Mensagem de agente (sender=1) não notifica — só as do cliente.
        if (msg.intOrNull("sender") == 1) return

        // Usuário já está com essa conversa aberta: a tela atualiza sozinha.
        if (ActiveConversation.id == convId) return

        // Regra do web: só o responsável pelo atendimento é avisado.
        val ownerId = conversation?.objOrNull("activeTicket")?.intOrNull("user_id")
        val me = currentUserId
        if (ownerId != null && me != null && ownerId != me) return
        if (conversation?.has("activeTicket") == true && ownerId == null) return

        val contactName = conversation?.objOrNull("contact")?.strOrNull("name")
            ?: conversation?.strOrNull("name")
            ?: "Nova mensagem"
        val text = msg.strOrNull("message")
            ?.replace(Regex("<[^>]*>"), "")
            ?.trim()
            ?.ifBlank { null }
            ?: "Você recebeu uma nova mensagem"

        showMessage(context, convId, contactName, text)
    }

    /** Usuário logado (para a regra do responsável no caminho do socket). */
    @Volatile
    var currentUserId: Int? = null

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Notificação de mensagem de cliente, uma por conversa (atualizada a cada mensagem). */
    fun showMessage(context: Context, convId: Int, contactName: String, text: String) {
        if (ActiveConversation.id == convId) return
        if (!canNotify(context)) return
        createChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CONVERSATION_ID, convId)
        }
        val pending = PendingIntent.getActivity(
            context, convId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Tela bloqueada: só o nome do contato (o texto é dado de cliente)
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_monochrome)
            .setContentTitle(contactName)
            .setContentText("Nova mensagem")
            .build()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_monochrome)
            .setContentTitle(contactName)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        NotificationManagerCompat.from(context).notify(convId, notification)
    }

    /** Aviso geral (espelho do sino): abre o app. */
    fun showGeneral(context: Context, id: Int, title: String, text: String) {
        if (!canNotify(context)) return
        val shownTitle = plainText(title)
        val shownText = plainText(text)
        createChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, GENERAL_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_monochrome)
            .setContentTitle(shownTitle)
            .setContentText(shownText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shownText))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        // Faixa própria de ids para não colidir com as conversas
        NotificationManagerCompat.from(context).notify(1_000_000_000 + (id and 0x3FFFFFFF) % 1_000_000_000, notification)
    }

    fun cancel(context: Context, conversationId: Int) {
        NotificationManagerCompat.from(context).cancel(conversationId)
    }

    // ————— Acesso defensivo ao JSON do evento —————

    private fun JsonObject.objOrNull(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.intOrNull(key: String): Int? =
        get(key)?.takeIf { it.isJsonPrimitive }?.let {
            try {
                it.asInt
            } catch (_: Exception) {
                it.asString.toIntOrNull()
            }
        }

    private fun JsonObject.strOrNull(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    /** Notificação do sistema não renderiza HTML: tira as tags (<b>…</b>) e decodifica entidades. */
    private fun plainText(s: String): String =
        if (s.contains('<') || s.contains('&'))
            android.text.Html.fromHtml(s.replace("\n", "<br>"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
        else s
}
