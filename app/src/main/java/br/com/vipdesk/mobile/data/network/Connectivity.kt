package br.com.vipdesk.mobile.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Estado da conexão do aparelho (barra "Sem conexão", tela 41c, e fila de envio).
 * Considera online só a rede com internet validada pelo sistema.
 */
object Connectivity {
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /** Quando a conexão caiu (epoch ms); null enquanto online. */
    @Volatile
    var offlineSince: Long? = null
        private set

    private var started = false

    fun init(context: Context) {
        if (started) return
        started = true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        update(cm.getNetworkCapabilities(cm.activeNetwork).hasInternet())
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = update(caps.hasInternet())
            override fun onLost(network: Network) = update(false)
            override fun onUnavailable() = update(false)
        })
    }

    // Não exige NET_CAPABILITY_VALIDATED: em VPN/rede corporativa a checagem do
    // Google falha mas a API responde; o envio real decide se há conexão.
    private fun NetworkCapabilities?.hasInternet(): Boolean =
        this != null && hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

    private fun update(isOnline: Boolean) {
        if (isOnline == _online.value) return
        offlineSince = if (isOnline) null else System.currentTimeMillis()
        _online.value = isOnline
    }

    /** Erro de rede em que a requisição certamente não chegou ao servidor (seguro reenviar). */
    fun isDefinitelyNotSent(e: Throwable): Boolean =
        (e is java.net.UnknownHostException || e is java.net.ConnectException ||
            e is java.net.NoRouteToHostException || e is java.net.PortUnreachableException) &&
            // OkHttp guarda aqui a tentativa anterior quando repete a requisição:
            // a primeira pode ter chegado ao servidor.
            e.suppressed.isEmpty()
}
