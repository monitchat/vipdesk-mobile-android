package br.com.vipdesk.mobile.data.session

import br.com.vipdesk.mobile.di.AppContainer

/**
 * Regras de "Iniciar atendimento" da empresa (Parâmetros › Exigir 'Iniciar
 * Atendimento' antes de enviar mensagem = claim_to_attend_enabled) e se o
 * usuário logado pode assumir/transferir atendimento de outro (admin ou
 * supervisor; o backend valida de novo). Carregado uma vez por sessão.
 */
object AttendanceRules {
    data class Rules(val claimRequired: Boolean, val canReassign: Boolean)

    @Volatile private var cached: Rules? = null

    suspend fun get(): Rules {
        cached?.let { return it }
        val claim = runCatching {
            val r = AppContainer.apiService.getRaw("parameter")
            r.body()?.asJsonObject?.getAsJsonArray("data")?.firstOrNull()?.asJsonObject
                ?.get("claim_to_attend_enabled")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
                ?.let { p -> if (p.isBoolean) p.asBoolean else p.asString == "1" || p.asString == "true" } ?: false
        }.getOrDefault(false)
        val reassign = runCatching {
            val u = AppContainer.apiService.postRaw("auth/me").body()?.asJsonObject
            fun flag(k: String) = u?.get(k)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
                ?.let { p -> if (p.isBoolean) p.asBoolean else p.asString == "1" } ?: false
            flag("is_admin") || flag("is_supervisor")
        }.getOrDefault(false)
        return Rules(claim, reassign).also { cached = it }
    }

    fun clear() { cached = null }
}
