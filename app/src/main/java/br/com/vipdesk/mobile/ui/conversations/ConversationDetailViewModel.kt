package br.com.vipdesk.mobile.ui.conversations

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.vipdesk.mobile.data.local.TokenManager
import br.com.vipdesk.mobile.data.model.*
import br.com.vipdesk.mobile.data.repository.AuthRepository
import br.com.vipdesk.mobile.data.repository.ConversationRepository
import br.com.vipdesk.mobile.data.socket.SocketEvent
import br.com.vipdesk.mobile.data.socket.SocketService
import br.com.vipdesk.mobile.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

data class ConversationDetailUiState(
    val conversation: ConversationDetail? = null,
    val messages: List<Message> = emptyList(),
    val comments: List<Comment> = emptyList(),
    val isLoadingMessages: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isSending: Boolean = false,
    val messageText: String = "",
    val commentText: String = "",
    val error: String? = null,
    val currentUserId: Int? = null,
    val users: List<User> = emptyList(),
    val departments: List<Department> = emptyList(),
    val showTransferDialog: Boolean = false,
    val showAssignDialog: Boolean = false,
    // "Iniciar atendimento" (parâmetro da empresa) e permissão de assumir de outro
    val claimRequired: Boolean = false,
    val canReassign: Boolean = false,
    val claiming: Boolean = false,
    val activeTab: Int = 0,
    val canLoadMore: Boolean = true,
    val tickets: List<Ticket> = emptyList(),
    val actionSuccess: String? = null,
    // ————— Menu da mensagem —————
    val useDeskflow: Boolean = false,
    val canRevealSensitive: Boolean = false,
    /** Responder citando esta mensagem (banner acima do campo). */
    val replyTo: Message? = null,
    /** "Comentar" a partir de uma mensagem do contato. */
    val commentTarget: Message? = null,
    /** Mensagens com uma ação em andamento (transcrever, reenviar…). */
    val busyMessageIds: Set<Int> = emptySet()
)

class ConversationDetailViewModel(
    val conversationId: Int,
    private val conversationRepository: ConversationRepository,
    private val authRepository: AuthRepository,
    private val tokenManager: TokenManager,
    private val socketService: SocketService,
    private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConversationDetailUiState())
    val uiState: StateFlow<ConversationDetailUiState> = _uiState.asStateFlow()

    private var messageSkip = 0
    private val messageTake = 30

    init {
        viewModelScope.launch {
            val r = br.com.vipdesk.mobile.data.session.AttendanceRules.get()
            _uiState.value = _uiState.value.copy(
                claimRequired = r.claimRequired, canReassign = r.canReassign,
                useDeskflow = r.useDeskflow, canRevealSensitive = r.canRevealSensitive
            )
        }
        loadCurrentUser()
        loadAll()
        markAsRead()
        listenToSocketEvents()
        // Mensagem da fila offline entregue: recarrega para ela aparecer como enviada
        viewModelScope.launch {
            br.com.vipdesk.mobile.data.outbox.Outbox.delivered.collect { if (it == conversationId) loadAll() }
        }
    }

    private fun loadCurrentUser() {
        viewModelScope.launch {
            val userId = tokenManager.getUserId()
            _uiState.value = _uiState.value.copy(currentUserId = userId)
        }
    }

    private fun loadConversation() {
        viewModelScope.launch {
            conversationRepository.getConversation(conversationId).onSuccess { detail ->
                _uiState.value = _uiState.value.copy(
                    conversation = detail,
                    messages = detail.messages,
                    comments = detail.comments,
                    tickets = detail.tickets,
                    isLoadingMessages = false
                )
            }
        }
    }

    /** Load conversation detail + messages */
    fun loadAll() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMessages = true)

            // Load conversation detail (includes initial messages)
            conversationRepository.getConversation(conversationId).onSuccess { detail ->
                _uiState.value = _uiState.value.copy(
                    conversation = detail,
                    tickets = detail.tickets
                )
            }

            // Load messages from paginated endpoint (most recent first)
            conversationRepository.getMessages(conversationId, 50, 0).fold(
                onSuccess = { messages ->
                    _uiState.value = _uiState.value.copy(
                        messages = messages, // API returns in chronological order
                        isLoadingMessages = false
                    )
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        isLoadingMessages = false,
                        error = it.message
                    )
                }
            )
        }
    }

    fun loadComments() {
        viewModelScope.launch {
            conversationRepository.getComments(conversationId).onSuccess { comments ->
                _uiState.value = _uiState.value.copy(comments = comments)
            }
        }
    }

    fun onMessageTextChange(text: String) {
        _uiState.value = _uiState.value.copy(messageText = text)
    }

    fun onCommentTextChange(text: String) {
        _uiState.value = _uiState.value.copy(commentText = text)
    }

    fun sendMessage() {
        val text = _uiState.value.messageText.trim()
        if (text.isEmpty() || _uiState.value.isSending) return


        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSending = true)
            val ticketId = _uiState.value.conversation?.activeTicket?.id
            val replyTo = _uiState.value.replyTo?.providerId
            conversationRepository.sendTextMessage(conversationId, text, ticketId, _uiState.value.conversation?.accountNumber, replyTo).fold(
                onSuccess = { message ->
                    _uiState.value = _uiState.value.copy(
                        messages = _uiState.value.messages + message,
                        messageText = "",
                        replyTo = null,
                        isSending = false
                    )
                },
                onFailure = {
                    if (br.com.vipdesk.mobile.data.network.Connectivity.isDefinitelyNotSent(it)) {
                        // Não chegou ao servidor: a fila reenvia quando a conexão voltar
                        br.com.vipdesk.mobile.data.outbox.Outbox.enqueue(conversationId, text, ticketId, _uiState.value.conversation?.accountNumber)
                        _uiState.value = _uiState.value.copy(isSending = false, messageText = "")
                    } else {
                        _uiState.value = _uiState.value.copy(isSending = false, error = it.message)
                    }
                }
            )
        }
    }

    fun sendComment() {
        val text = _uiState.value.commentText.trim()
        if (text.isEmpty()) return

        viewModelScope.launch {
            val ticketId = _uiState.value.conversation?.activeTicket?.id
            conversationRepository.sendComment(text, conversationId, ticketId, _uiState.value.commentTarget?.id).fold(
                onSuccess = { comment ->
                    _uiState.value = _uiState.value.copy(
                        comments = _uiState.value.comments + comment,
                        commentText = "",
                        commentTarget = null
                    )
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(error = it.message)
                }
            )
        }
    }

    // ---------- Áudio (segurar o microfone) ----------

    private val voiceRecorder by lazy { br.com.vipdesk.mobile.data.media.VoiceRecorder(context) }

    fun startVoice(): Boolean {
        val ok = voiceRecorder.start()
        if (!ok) _uiState.value = _uiState.value.copy(error = "Não foi possível acessar o microfone")
        return ok
    }

    fun cancelVoice() = voiceRecorder.cancel()

    fun voiceElapsedMs(): Long = voiceRecorder.elapsedMs()

    /** Soltou o microfone: gravações com menos de 1 s são descartadas (toque acidental). */
    fun finishVoice() {
        val (file, duration) = voiceRecorder.stop() ?: run {
            _uiState.value = _uiState.value.copy(error = "A gravação falhou. Tente de novo.")
            return
        }
        if (duration < 1000) {
            file.delete()
            _uiState.value = _uiState.value.copy(error = "Segure o microfone para gravar")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSending = true)
            val conv = _uiState.value.conversation
            conversationRepository.sendVoiceMessage(
                conversationId, file,
                ticketId = conv?.activeTicket?.id,
                accountNumber = conv?.accountNumber,
                replyToProviderId = _uiState.value.replyTo?.providerId
            ).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(isSending = false, replyTo = null)
                    loadAll()
                },
                onFailure = { _uiState.value = _uiState.value.copy(isSending = false, error = it.message ?: "Erro ao enviar áudio") }
            )
            file.delete()
        }
    }

    // ---------- Menu da mensagem (mesmos endpoints do web) ----------

    fun setReply(m: Message?) { _uiState.value = _uiState.value.copy(replyTo = m) }

    fun setCommentTarget(m: Message?) { _uiState.value = _uiState.value.copy(commentTarget = m) }

    private fun toast(msg: String) { _uiState.value = _uiState.value.copy(actionSuccess = msg) }
    private fun fail(msg: String) { _uiState.value = _uiState.value.copy(error = msg) }

    private fun replace(id: Int, f: (Message) -> Message) {
        _uiState.value = _uiState.value.copy(messages = _uiState.value.messages.map { if (it.id == id) f(it) else it })
    }

    private fun busy(id: Int, on: Boolean) {
        val s = _uiState.value.busyMessageIds
        _uiState.value = _uiState.value.copy(busyMessageIds = if (on) s + id else s - id)
    }

    /** MessageResource que algumas ações devolvem em `data`. */
    private fun messageFrom(body: com.google.gson.JsonElement?): Message? = runCatching {
        val o = body?.asJsonObject ?: return null
        val d = o.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        // reveal-cpf devolve data.data
        val m = d.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: d
        AppContainer.gson.fromJson(m, Message::class.java)?.takeIf { it.id != 0 }
    }.getOrNull()

    private fun run(m: Message, call: suspend () -> Result<com.google.gson.JsonElement>, onOk: (com.google.gson.JsonElement) -> Unit, fallback: String) {
        viewModelScope.launch {
            busy(m.id, true)
            call().fold(onSuccess = onOk, onFailure = { fail(it.message?.takeIf { s -> s.isNotBlank() } ?: fallback) })
            busy(m.id, false)
        }
    }

    /** Régua de reação: tocar no emoji que já é meu remove a reação (emoji ""). */
    fun react(m: Message, tapped: String, current: String?) {
        val body = com.google.gson.JsonObject().apply { addProperty("emoji", MessageMenu.reactionToSend(current, tapped)) }
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("social/whatsapp/message/${m.id}/reaction", body) },
            { loadAll() }, "Não foi possível enviar a reação.")
    }

    fun deleteMessage(m: Message) {
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("social/whatsapp/message/${m.id}/delete") }, { body ->
            val updated = messageFrom(body)
            replace(m.id) { updated ?: it.copy(deleted = true) }
            val remote = runCatching { body.asJsonObject.get("remote_deleted")?.asBoolean }.getOrNull()
            toast(if (remote == false) "Apagada no VipDesk. Este canal não apaga no aparelho do contato." else "Mensagem apagada.")
        }, "Não foi possível apagar a mensagem.")
    }

    fun resend(m: Message) {
        val body = com.google.gson.JsonObject().apply { (m.accountNumber ?: _uiState.value.conversation?.accountNumber)?.let { addProperty("account_number", it) } }
        replace(m.id) { it.copy(status = 0) }
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("conversation/$conversationId/resendMessage/${m.id}", body) },
            { toast("Reenviando…"); loadAll() }, "Não foi possível reenviar.")
    }

    fun transcribe(m: Message) {
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("chat/message/${m.id}/transcribe") }, { body ->
            val t = messageFrom(body)?.transcription
            if (!t.isNullOrBlank()) replace(m.id) { it.copy(transcription = t) } else toast("Transcrição solicitada. Ela aparece aqui quando ficar pronta.")
        }, "Não foi possível transcrever o áudio.")
    }

    fun togglePin(m: Message) {
        val pin = m.pinned != true
        val body = com.google.gson.JsonObject().apply { addProperty("pinned", pin) }
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPut("conversation/$conversationId/messages/${m.id}/pin", body) }, {
            replace(m.id) { it.copy(pinned = pin) }
            toast(if (pin) "Mensagem fixada." else "Mensagem desafixada.")
        }, "Não foi possível fixar a mensagem.")
    }

    fun rerunFlow(m: Message) {
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("conversation/$conversationId/message/${m.id}/rerun-flow") },
            { toast("Reenviada ao Flow Agent.") }, "Não foi possível reenviar ao Flow Agent.")
    }

    fun revealCpf(m: Message) {
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("chat/message/${m.id}/reveal-cpf") }, { body ->
            messageFrom(body)?.let { full -> replace(m.id) { full.copy(hasMaskedCpf = false) } }
        }, "Exibição bloqueada nos parâmetros da empresa.")
    }

    fun hideSensitive(m: Message) {
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("chat/message/${m.id}/hide-sensitive") }, { body ->
            val updated = messageFrom(body)
            replace(m.id) { updated ?: it.copy(hasSensitiveContent = true, message = "••••••••") }
            toast("Conteúdo ocultado para todos.")
        }, "Não foi possível ocultar o conteúdo.")
    }

    fun revealSensitive(m: Message) {
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("chat/message/${m.id}/reveal-sensitive") }, { body ->
            messageFrom(body)?.let { full -> replace(m.id) { full.copy(sensitiveRevealed = true) } }
        }, "Seu perfil não pode exibir este conteúdo.")
    }

    /** Auditoria de mídia (baixar, compartilhar, encaminhar), como o web; falha é ignorada. */
    fun auditMedia(m: Message, action: String, channel: String? = null, targetConversationId: Int? = null) {
        viewModelScope.launch {
            val body = com.google.gson.JsonObject().apply {
                addProperty("action", action); addProperty("channel", channel)
                targetConversationId?.let { addProperty("target_conversation_id", it) }
            }
            br.com.vipdesk.mobile.ui.modules.apiPost("conversation/$conversationId/messages/${m.id}/media-access", body)
        }
    }

    data class ForwardTarget(val conversationId: Int, val name: String, val phone: String?)

    /** Busca de conversa para "Enviar para outra conversa" (mesma busca do web). */
    suspend fun searchForwardTargets(query: String): List<ForwardTarget> {
        val params = mapOf("search" to query, "take" to "15", "skip" to "0", "status" to "all")
        val body = br.com.vipdesk.mobile.ui.modules.apiGet("conversation", params).getOrNull() ?: return emptyList()
        val arr = when {
            body.isJsonArray -> body.asJsonArray
            body.isJsonObject && body.asJsonObject.get("data")?.isJsonArray == true -> body.asJsonObject.getAsJsonArray("data")
            else -> return emptyList()
        }
        return arr.mapNotNull { e ->
            val o = e.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = o.get("id")?.takeIf { it.isJsonPrimitive }?.asInt ?: return@mapNotNull null
            if (id == conversationId) return@mapNotNull null
            val contact = o.get("contact")?.takeIf { it.isJsonObject }?.asJsonObject
            fun s(obj: com.google.gson.JsonObject?, k: String) = obj?.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            ForwardTarget(id, s(contact, "name") ?: s(o, "contact_name") ?: s(contact, "phone_number") ?: "Conversa $id", s(contact, "phone_number") ?: s(o, "phone_number"))
        }
    }

    fun forwardMedia(m: Message, target: ForwardTarget, caption: String, onDone: () -> Unit) {
        val body = com.google.gson.JsonObject().apply { addProperty("message_id", m.id); addProperty("caption", caption.take(1000)) }
        run(m, { br.com.vipdesk.mobile.ui.modules.apiPost("conversation/${target.conversationId}/forward-media", body) }, {
            auditMedia(m, "forward", targetConversationId = target.conversationId)
            toast("Enviada para ${target.name}.")
            onDone()
        }, "Não foi possível encaminhar.")
    }

    override fun onCleared() {
        voiceRecorder.cancel()
        super.onCleared()
    }

    // ---------- Iniciar / assumir / criar atendimento (claim_to_attend_enabled) ----------

    /** Sem dono, atribuído a mim sem início, ou assumir de outro: POST ticket/{id}/claim. */
    fun claimAttendance() {
        val conv = _uiState.value.conversation ?: return
        val ticketId = conv.activeTicketId ?: conv.activeTicket?.id ?: return
        if (_uiState.value.claiming) return
        val me = _uiState.value.currentUserId
        val hadOtherOwner = conv.assignedTo != null && conv.assignedTo != -1 && conv.assignedTo != me
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(claiming = true)
            AppContainer.mobileRepository.claimTicket(ticketId, null).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(claiming = false, actionSuccess = if (hadOtherOwner) "Atendimento assumido" else "Atendimento iniciado")
                    loadAll()
                },
                onFailure = { _uiState.value = _uiState.value.copy(claiming = false, error = it.message ?: "Não foi possível iniciar o atendimento") }
            )
        }
    }

    /** Conversa sem atendimento ativo: cria um sem dono e já ativo na conversa (igual ao web). */
    fun createAttendance() {
        val conv = _uiState.value.conversation ?: return
        val contactId = conv.contactId ?: conv.contact.id
        if (_uiState.value.claiming) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(claiming = true)
            val body = com.google.gson.JsonObject().apply {
                addProperty("contact_id", contactId)
                addProperty("title", "Atendimento - ${conv.contact.name.ifBlank { conv.contact.phoneNumber ?: "Contato" }}".take(60))
                addProperty("no_user", 1)
                addProperty("source", conv.source ?: "whatsapp")
                addProperty("make_active", true)
            }
            val r = runCatching { AppContainer.apiService.postRaw("ticket", body) }
            val ok = r.getOrNull()?.isSuccessful == true
            _uiState.value = _uiState.value.copy(
                claiming = false,
                actionSuccess = if (ok) "Atendimento criado" else null,
                error = if (ok) null else (r.getOrNull()?.errorBody()?.string()?.let { br.com.vipdesk.mobile.ui.modules.apiError(it, "Falha ao criar atendimento") } ?: "Sem conexão com a internet")
            )
            if (ok) loadAll()
        }
    }

    fun uploadFile(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSending = true)
            try {
                val contentResolver = context.contentResolver
                val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"

                var fileName = "file"
                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) fileName = cursor.getString(nameIndex)
                    }
                }

                val tempFile = File(context.cacheDir, fileName)
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }

                val conv = _uiState.value.conversation
                conversationRepository.sendFileMessage(
                    conversationId, tempFile, mimeType,
                    ticketId = conv?.activeTicket?.id,
                    accountNumber = conv?.accountNumber,
                    userName = AppContainer.tokenManager.getUserName(),
                    replyToProviderId = _uiState.value.replyTo?.providerId
                ).fold(
                    onSuccess = {
                        _uiState.value = _uiState.value.copy(isSending = false, replyTo = null)
                        loadAll()
                    },
                    onFailure = {
                        _uiState.value = _uiState.value.copy(
                            isSending = false,
                            error = it.message ?: "Erro ao enviar arquivo"
                        )
                    }
                )

                tempFile.delete()
            } catch (e: Exception) {
                android.util.Log.e("VipDeskUpload", "uploadFile failed", e)
                _uiState.value = _uiState.value.copy(
                    isSending = false,
                    error = "Erro ao processar arquivo"
                )
            }
        }
    }

    fun showTransferDialog() {
        viewModelScope.launch {
            authRepository.getUsers().onSuccess { users ->
                _uiState.value = _uiState.value.copy(users = users)
            }
            conversationRepository.getDepartments().onSuccess { departments ->
                _uiState.value = _uiState.value.copy(departments = departments)
            }
            _uiState.value = _uiState.value.copy(showTransferDialog = true)
        }
    }

    fun hideTransferDialog() {
        _uiState.value = _uiState.value.copy(showTransferDialog = false)
    }

    fun showAssignDialog() {
        viewModelScope.launch {
            authRepository.getUsers().onSuccess { users ->
                _uiState.value = _uiState.value.copy(users = users)
            }
            _uiState.value = _uiState.value.copy(showAssignDialog = true)
        }
    }

    fun hideAssignDialog() {
        _uiState.value = _uiState.value.copy(showAssignDialog = false)
    }

    fun transferToUser(userId: Int) {
        val ticketId = _uiState.value.conversation?.activeTicket?.id ?: return
        viewModelScope.launch {
            conversationRepository.changeTicketOwner(ticketId, userId).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        showTransferDialog = false,
                        actionSuccess = "Atendimento transferido com sucesso"
                    )
                    loadAll()
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        showTransferDialog = false,
                        error = it.message ?: "Erro ao transferir atendimento"
                    )
                }
            )
        }
    }

    fun assignToUser(userId: Int) {
        val ticketId = _uiState.value.conversation?.activeTicket?.id ?: return
        viewModelScope.launch {
            conversationRepository.changeTicketOwner(ticketId, userId).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        showAssignDialog = false,
                        actionSuccess = "Atendente atribuido com sucesso"
                    )
                    loadAll()
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        showAssignDialog = false,
                        error = it.message ?: "Erro ao atribuir atendente"
                    )
                }
            )
        }
    }

    /** Assume a conversa (atribui o ticket ativo ao usuário logado). */
    fun assignToMe() {
        val me = _uiState.value.currentUserId ?: return
        assignToUser(me)
    }

    /** Finaliza o ticket ativo da conversa (mesmo endpoint do detalhe do ticket). */
    fun resolveActiveTicket() {
        val ticketId = _uiState.value.conversation?.activeTicket?.id ?: run {
            _uiState.value = _uiState.value.copy(error = "Esta conversa não tem ticket ativo")
            return
        }
        viewModelScope.launch {
            AppContainer.mobileRepository.resolveTicket(ticketId).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(actionSuccess = "Ticket finalizado")
                    loadAll()
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(error = it.message ?: "Erro ao finalizar ticket")
                }
            )
        }
    }

    /** Abre um ticket para o contato desta conversa. */
    fun createTicket(title: String, priority: String?, onCreated: (Int) -> Unit) {
        val contactId = _uiState.value.conversation?.contact?.id ?: return
        viewModelScope.launch {
            AppContainer.crmRepository.createTicket(
                br.com.vipdesk.mobile.data.model.CreateTicketRequest(
                    contactId = contactId,
                    title = title,
                    priority = priority,
                    source = _uiState.value.conversation?.source ?: "whatsapp"
                )
            ).fold(
                onSuccess = { ticket ->
                    _uiState.value = _uiState.value.copy(actionSuccess = "Ticket criado")
                    loadAll()
                    ticket?.id?.let(onCreated)
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(error = it.message ?: "Erro ao criar ticket")
                }
            )
        }
    }

    fun setActiveTab(tab: Int) {
        _uiState.value = _uiState.value.copy(activeTab = tab)
        if (tab == 1 && _uiState.value.comments.isEmpty()) {
            loadComments()
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearActionSuccess() {
        _uiState.value = _uiState.value.copy(actionSuccess = null)
    }

    private fun markAsRead() {
        viewModelScope.launch {
            conversationRepository.markAsRead(conversationId)
        }
    }

    private fun listenToSocketEvents() {
        viewModelScope.launch {
            socketService.events.collect { event ->
                when (event) {
                    is SocketEvent.MessageReceived, is SocketEvent.MessageAnswered -> {
                        // Check if message belongs to this conversation
                        val data = if (event is SocketEvent.MessageReceived) event.data else (event as SocketEvent.MessageAnswered).data
                        val msgConversationId = data.get("conversation_id")?.asInt
                            ?: data.get("data")?.asJsonObject?.get("conversation_id")?.asInt
                        if (msgConversationId == conversationId) {
                            loadAll()
                            markAsRead()
                        }
                    }
                    is SocketEvent.MessageUpdated -> {
                        // Fixar, ocultar conteúdo, status de entrega, mídia processada…
                        val data = event.data
                        val msgConversationId = data.intOrNull("conversation_id")
                            ?: data.get("data")?.takeIf { it.isJsonObject }?.asJsonObject?.intOrNull("conversation_id")
                        if (msgConversationId == conversationId) reloadMessagesSoon()
                    }
                    is SocketEvent.MessageReactionSent -> {
                        if (event.data.intOrNull("conversationId") == conversationId) reloadMessagesSoon()
                    }
                    is SocketEvent.MessageDeleted -> {
                        if (event.data.intOrNull("conversationId") == conversationId) {
                            // Marca na hora; a recarga traz quem apagou
                            event.data.intOrNull("messageId")?.let { id -> replace(id) { it.copy(deleted = true) } }
                            reloadMessagesSoon()
                        }
                    }
                    is SocketEvent.TicketChangedOwner, is SocketEvent.TicketChangedStatus -> {
                        loadAll()
                    }
                    else -> { }
                }
            }
        }
    }

    private fun com.google.gson.JsonObject.intOrNull(key: String): Int? =
        get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

    private var reloadJob: kotlinx.coroutines.Job? = null

    /**
     * Mudança feita por outro atendente (ou pelo celular do contato): recarrega só
     * as mensagens. Junta eventos em sequência (reação + update) numa recarga.
     */
    private fun reloadMessagesSoon() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            kotlinx.coroutines.delay(400)
            conversationRepository.getMessages(conversationId, 50, 0).onSuccess { messages ->
                _uiState.value = _uiState.value.copy(messages = messages)
            }
        }
    }

    class Factory(private val conversationId: Int) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ConversationDetailViewModel(
                conversationId = conversationId,
                conversationRepository = AppContainer.conversationRepository,
                authRepository = AppContainer.authRepository,
                tokenManager = AppContainer.tokenManager,
                socketService = AppContainer.socketService,
                context = AppContainer.appContext
            ) as T
        }
    }
}
