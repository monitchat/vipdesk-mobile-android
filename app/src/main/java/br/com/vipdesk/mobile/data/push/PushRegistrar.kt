package br.com.vipdesk.mobile.data.push

import android.content.Context
import android.os.Build
import android.util.Log
import br.com.vipdesk.mobile.BuildConfig
import br.com.vipdesk.mobile.di.AppContainer
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Registro do aparelho para push (FCM) no backend: user/me/mobile-devices.
 * Registra depois do login (e quando o FCM troca o token) e remove no logout.
 * Sem o google-services.json o Firebase não inicializa e tudo vira no-op.
 */
object PushRegistrar {
    private const val TAG = "PushRegistrar"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun isAvailable(): Boolean = appContext?.let { FirebaseApp.getApps(it).isNotEmpty() } == true

    /**
     * O servidor aceitou o token nesta sessão. Só então o aviso pelo socket
     * desliga: com o Firebase no app mas o backend sem push (rota ou chave
     * ausentes), o atendente continua avisado pelo socket.
     */
    @Volatile
    var registered: Boolean = false
        private set

    /** Depois do login ou na abertura do app com sessão. */
    fun registerCurrentToken() {
        if (!isAvailable()) return
        scope.launch {
            runCatching {
                if (!AppContainer.tokenManager.isLoggedIn()) return@launch
                val token = FirebaseMessaging.getInstance().token.await()
                send(token)
            }.onFailure { Log.w(TAG, "registro falhou: ${it.message}") }
        }
    }

    /** FirebaseMessagingService.onNewToken. */
    fun onNewToken(token: String) {
        scope.launch {
            runCatching { if (AppContainer.tokenManager.isLoggedIn()) send(token) }
                .onFailure { Log.w(TAG, "novo token não registrado: ${it.message}") }
        }
    }

    /** Antes de revogar a sessão: o servidor para de enviar para este aparelho. */
    suspend fun unregister() {
        registered = false
        if (!isAvailable()) return
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            AppContainer.apiService.postRaw("user/me/mobile-devices/remove", JsonObject().apply { addProperty("token", token) })
            // Token novo no próximo login: o antigo não serve mais para ninguém
            FirebaseMessaging.getInstance().deleteToken().await()
        }.onFailure { Log.w(TAG, "remoção falhou: ${it.message}") }
    }

    private suspend fun send(token: String) {
        val body = JsonObject().apply {
            addProperty("token", token)
            addProperty("platform", "android")
            addProperty("app_version", BuildConfig.VERSION_NAME)
            addProperty("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".take(120))
        }
        val r = AppContainer.apiService.postRaw("user/me/mobile-devices", body)
        registered = r.isSuccessful &&
            r.body()?.takeIf { it.isJsonObject }?.asJsonObject?.get("push_enabled")?.asBoolean != false
        if (!r.isSuccessful) Log.w(TAG, "servidor recusou o registro (${r.code()})")
    }
}
