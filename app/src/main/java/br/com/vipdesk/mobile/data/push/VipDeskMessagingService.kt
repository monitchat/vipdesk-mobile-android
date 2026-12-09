package br.com.vipdesk.mobile.data.push

import br.com.vipdesk.mobile.data.notifications.MessageNotifier
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Recebe o push do servidor (mensagem de DADOS, sem bloco notification): o app
 * monta a notificação para controlar agrupamento por conversa e o que aparece
 * com a tela bloqueada. Tipos enviados pelo api-v2:
 *  - message: mensagem do contato numa conversa em que o usuário é o responsável
 *  - notification: espelho do sino (ticket atribuído, menção, aprovação…)
 *  - test: push de teste (user/me/mobile-devices/test)
 */
class VipDeskMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        PushRegistrar.onNewToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        // Sem sessão, ou push de outro usuário (logout sem rede, troca de conta): descarta
        val me = kotlinx.coroutines.runBlocking { br.com.vipdesk.mobile.di.AppContainer.tokenManager.getUserId() } ?: return
        d["user_id"]?.toIntOrNull()?.let { if (it != me) return }
        when (d["type"]) {
            "message" -> {
                val convId = d["conversation_id"]?.toIntOrNull() ?: return
                MessageNotifier.showMessage(
                    applicationContext, convId,
                    contactName = d["title"]?.ifBlank { null } ?: "Nova mensagem",
                    text = d["body"]?.ifBlank { null } ?: "Você recebeu uma nova mensagem"
                )
            }
            "notification", "test" -> MessageNotifier.showGeneral(
                applicationContext,
                id = d["notification_id"]?.toIntOrNull() ?: d.hashCode(),
                title = d["title"]?.ifBlank { null } ?: "VipDesk",
                text = d["body"].orEmpty()
            )
        }
    }
}
