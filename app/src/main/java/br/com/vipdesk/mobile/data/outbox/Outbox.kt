package br.com.vipdesk.mobile.data.outbox

import android.content.Context
import br.com.vipdesk.mobile.data.model.SendMessageRequest
import br.com.vipdesk.mobile.data.network.Connectivity
import br.com.vipdesk.mobile.di.AppContainer
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Mensagem de texto aguardando envio. */
data class PendingMessage(
    val token: String,
    val conversationId: Int,
    val text: String,
    val ticketId: Int?,
    val createdAt: Long,
    val accountNumber: String? = null,
    /** Quem escreveu: a fila só envia com a sessão do próprio autor. */
    val userId: Int? = null,
    val attempts: Int = 0,
    /** WAITING = reenvio automático; UNCONFIRMED = falha ambígua, o atendente decide. */
    val state: String = WAITING,
    val error: String? = null
) {
    companion object {
        const val WAITING = "waiting"
        const val UNCONFIRMED = "unconfirmed"
    }
}

/**
 * Fila de envio offline (tela 41c: "N mensagens aguardando envio").
 *
 * Só reenvia sozinha quando a falha garante que a mensagem não chegou ao
 * servidor (sem rede, DNS, conexão recusada): o backend não deduplica por
 * message_token, então reenviar depois de um timeout poderia duplicar a
 * mensagem para o cliente. Nesses casos ela fica "não confirmada".
 * Persistida em SharedPreferences: sobrevive ao app ser fechado.
 */
object Outbox {
    private const val PREFS = "outbox"
    private const val KEY = "pending"
    private const val MAX_BACKOFF_MS = 60_000L

    private val _items = MutableStateFlow<List<PendingMessage>>(emptyList())
    val items: StateFlow<List<PendingMessage>> = _items.asStateFlow()

    /** Conversa cuja mensagem da fila foi entregue (o chat recarrega). */
    private val _delivered = MutableSharedFlow<Int>(extraBufferCapacity = 16)
    val delivered: SharedFlow<Int> = _delivered

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var prefs: android.content.SharedPreferences? = null
    private var flushJob: Job? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _items.value = load()
        scope.launch { Connectivity.online.collect { if (it) kick() } }
    }

    fun enqueue(conversationId: Int, text: String, ticketId: Int?, accountNumber: String? = null) {
        scope.launch {
            val item = PendingMessage(
                token = java.util.UUID.randomUUID().toString().replace("-", ""),
                conversationId = conversationId, text = text, ticketId = ticketId,
                createdAt = System.currentTimeMillis(), accountNumber = accountNumber,
                userId = AppContainer.tokenManager.getUserId()
            )
            update { it + item }
            kick()
        }
    }

    fun retry(token: String) {
        scope.launch {
            update { list -> list.map { if (it.token == token) it.copy(state = PendingMessage.WAITING, attempts = 0, error = null) else it } }
            kick()
        }
    }

    fun discard(token: String) {
        scope.launch { update { list -> list.filterNot { it.token == token } } }
    }

    /** Depois do login: envia o que ficou pendente desse usuário. */
    fun resume() = kick()

    /** Logout: a fila é do usuário que saiu. */
    fun clear() {
        scope.launch { update { emptyList() } }
    }

    // Sinal de "a fila mudou": o laço reconfere antes de terminar, para um kick
    // que chegue enquanto ele está saindo não deixar mensagem parada.
    private val dirty = java.util.concurrent.atomic.AtomicBoolean(false)

    private val kickLock = Any()

    private fun kick() {
        synchronized(kickLock) {
            dirty.set(true)
            if (flushJob != null) return
            flushJob = scope.launch {
                while (true) {
                    if (dirty.getAndSet(false)) { flush(); continue }
                    // Sai só sob o lock: um kick que chegue agora vê flushJob nulo e relança
                    synchronized(kickLock) { if (!dirty.get()) { flushJob = null; return@launch } }
                }
            }
        }
    }

    private suspend fun flush() {
        while (true) {
            if (!Connectivity.online.value) return
            val me = AppContainer.tokenManager.getUserId() ?: return
            val next = _items.value.firstOrNull { it.state == PendingMessage.WAITING && it.userId == me } ?: return
            if (next.attempts > 0) delay(backoffMs(next.attempts))
            if (!Connectivity.online.value) return
            val result = runCatching {
                AppContainer.apiService.sendTextMessage(
                    next.conversationId,
                    SendMessageRequest(
                        message = next.text, conversationId = next.conversationId, accountNumber = next.accountNumber,
                        ticketId = next.ticketId, messageToken = next.token
                    )
                )
            }
            val response = result.getOrNull()
            when {
                response != null && response.isSuccessful -> {
                    update { list -> list.filterNot { it.token == next.token } }
                    _delivered.tryEmit(next.conversationId)
                }
                // Sessão expirada: nada foi gravado; volta a enviar após o próximo login (resume)
                response != null && (response.code() == 401 || response.code() == 403) -> return
                response != null -> markUnconfirmed(next, "O servidor recusou (${response.code()})")
                Connectivity.isDefinitelyNotSent(result.exceptionOrNull()!!) ->
                    update { list -> list.map { if (it.token == next.token) it.copy(attempts = it.attempts + 1) else it } }
                else -> markUnconfirmed(next, "Envio não confirmado")
            }
        }
    }

    /** 2 s, 4 s, 8 s… até 60 s entre tentativas. */
    fun backoffMs(attempts: Int): Long = (1000L shl attempts.coerceIn(1, 6)).coerceAtMost(MAX_BACKOFF_MS)

    private suspend fun markUnconfirmed(item: PendingMessage, error: String) =
        update { list -> list.map { if (it.token == item.token) it.copy(state = PendingMessage.UNCONFIRMED, error = error) else it } }

    /** Atualiza e persiste sob lock; o laço de envio espera a escrita antes de ler de novo. */
    private suspend fun update(f: (List<PendingMessage>) -> List<PendingMessage>) {
        lock.withLock {
            val next = f(_items.value)
            _items.value = next
            save(next)
        }
    }

    private fun load(): List<PendingMessage> = runCatching {
        val raw = prefs?.getString(KEY, null) ?: return emptyList()
        AppContainer.gson.fromJson<List<PendingMessage>>(raw, object : TypeToken<List<PendingMessage>>() {}.type).orEmpty()
    }.getOrDefault(emptyList())

    private fun save(list: List<PendingMessage>) {
        prefs?.edit()?.putString(KEY, AppContainer.gson.toJson(list))?.apply()
    }
}
