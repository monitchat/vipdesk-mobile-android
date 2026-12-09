package br.com.vipdesk.mobile.ui.conversations

import br.com.vipdesk.mobile.data.model.Message

/**
 * Menu da mensagem (pressionar e segurar): as mesmas ações do chat web
 * (SentStatusMessage / ReceivedStatusMessage) e as mesmas condições para cada
 * uma aparecer. Função pura: testada em MessageMenuTest.
 *
 * Diferenças deliberadas em relação ao web, onde o web tem um defeito:
 * - "Apagar" só nas enviadas (no web aparece nas recebidas sem fazer nada, e o
 *   backend recusa) e escondido depois de 2 h (o backend recusa com 422);
 * - "Copiar" só quando há texto (no web aparece e não copia nada);
 * - "Comentar" também em áudio recebido (no web o áudio usa o menu das enviadas);
 * - "Dados da mensagem" não existe (no web só faz console.log);
 * - reagir só em conversa de WhatsApp: o webchat também vem marcado como conta
 *   oficial, mas o backend recusa ("Conversa sem conta de WhatsApp vinculada").
 */
object MessageMenu {

    /** Os 6 emojis da régua de reação do web. */
    val REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

    /** Janela do backend para apagar (Whatsapp::DELETE_WINDOW_HOURS). */
    const val DELETE_WINDOW_MS = 2 * 60 * 60 * 1000L

    /** Enviada há mais de 60 s sem status nem id do provedor: travada, pode reenviar. */
    private const val STUCK_AFTER_MS = 60 * 1000L

    enum class Action {
        REPLY, COPY, COMMENT,
        DOWNLOAD_MEDIA, SHARE_MEDIA, FORWARD_MEDIA, DOWNLOAD_AUDIO, TRANSCRIBE,
        PIN, UNPIN, RESEND, RERUN_FLOW,
        REVEAL_CPF, HIDE_SENSITIVE, REVEAL_SENSITIVE,
        DELETE
    }

    data class Context(
        val nowMs: Long,
        /** created_at da mensagem em epoch ms (null se não deu para ler). */
        val createdAtMs: Long?,
        val useDeskflow: Boolean,
        val canRevealSensitive: Boolean
    )

    data class Menu(val canReact: Boolean, val actions: List<Action>)

    // Tipos (app/MediaType.php)
    private const val VIDEO = 1
    private const val AUDIO = 2
    private const val IMAGE = 4
    private const val VOICE = 5
    private const val SYSTEM = 16

    /** Comentários internos, registros do sistema e reações não têm menu. */
    fun hasMenu(m: Message): Boolean =
        m.source != "comment" && m.source != "system_log" && m.messageType != SYSTEM && m.messageType != 13

    fun build(m: Message, ctx: Context): Menu {
        if (!hasMenu(m)) return Menu(false, emptyList())
        val sent = m.sender == 1
        val deleted = m.isDeleted
        val status = m.status ?: 0
        val hasMedia = !m.src.isNullOrBlank() || !m.media.isNullOrBlank() || !m.mediaUrl.isNullOrBlank()
        val isAudio = m.messageType == AUDIO || m.messageType == VOICE
        val isImageOrVideo = m.messageType == IMAGE || m.messageType == VIDEO
        val text = m.plainText
        val age = ctx.createdAtMs?.let { ctx.nowMs - it }

        val canReact = m.whatsappOfficial == true && m.providerId != null && !deleted && isWhatsappChannel(m)

        val a = mutableListOf<Action>()
        if (!deleted && status > 0) a += Action.REPLY
        if (text.isNotEmpty()) a += Action.COPY
        if (!sent && !deleted) a += Action.COMMENT

        if (!deleted && isImageOrVideo && hasMedia) {
            a += Action.DOWNLOAD_MEDIA; a += Action.SHARE_MEDIA; a += Action.FORWARD_MEDIA
        }
        if (isAudio && hasMedia) a += Action.DOWNLOAD_AUDIO
        if (isAudio && m.transcription.isNullOrBlank()) a += Action.TRANSCRIBE

        if (!deleted) a += if (m.pinned == true) Action.UNPIN else Action.PIN

        if (sent && canResend(m, status, age)) a += Action.RESEND
        if (!sent && ctx.useDeskflow && !deleted && m.source != "system_log") a += Action.RERUN_FLOW

        if (m.hasMaskedCpf == true) a += Action.REVEAL_CPF
        if (!deleted && m.hasSensitiveContent != true && m.sensitiveRevealed != true && text.isNotEmpty()) a += Action.HIDE_SENSITIVE
        if (!deleted && m.hasSensitiveContent == true && ctx.canRevealSensitive) a += Action.REVEAL_SENSITIVE

        if (sent && !deleted && status > 0 && m.whatsappOfficial != true && (age == null || age < DELETE_WINDOW_MS)) a += Action.DELETE

        return Menu(canReact, a)
    }

    /** account_number de WhatsApp é o número; os outros canais usam "webchat", "instagram-…", "facebook-…". */
    fun isWhatsappChannel(m: Message): Boolean =
        m.accountNumber?.takeIf { it.isNotBlank() }?.all(Char::isDigit) ?: (m.source == "whatsapp")

    private fun canResend(m: Message, status: Int, age: Long?): Boolean =
        status == -3 || status == 15 || status == -1 ||
            (status == 0 && m.providerId == null && m.isTemplate != true && age != null && age > STUCK_AFTER_MS)

    /** Minha reação atual (sender == 1) para alternar: tocar no mesmo emoji remove. */
    fun reactionToSend(current: String?, tapped: String): String = if (current == tapped) "" else tapped

    data class Reaction(val emoji: String, val count: Int, val mine: Boolean)

    /**
     * Reações chegam como mensagens tipo 13 cujo quoted_message_id é o wamid da
     * mensagem alvo (o campo `reactions` da API vem sempre vazio). Vale a mais
     * recente de cada lado (empresa = sender 1, contato = sender 0).
     */
    fun reactionsByTarget(messages: List<Message>): Map<String, List<Reaction>> =
        messages.filter { it.messageType == 13 && !it.quotedProviderId.isNullOrBlank() }
            .groupBy { it.quotedProviderId!! }
            .mapValues { (_, list) ->
                list.groupBy { it.sender }.mapNotNull { (_, bySide) -> bySide.maxByOrNull { it.id } }
                    .filter { !it.message.isNullOrBlank() }
                    .groupBy { it.message!! }
                    .map { (emoji, rs) -> Reaction(emoji, rs.size, rs.any { it.sender == 1 }) }
            }
            .filterValues { it.isNotEmpty() }
}
