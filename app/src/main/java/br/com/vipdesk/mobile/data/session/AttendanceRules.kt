package br.com.vipdesk.mobile.data.session

import br.com.vipdesk.mobile.di.AppContainer
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * Regras da empresa e do usuário logado que mudam o que o chat oferece.
 * Carregado uma vez por sessão; o backend valida tudo de novo.
 *
 * - claimRequired: Parâmetros › Exigir "Iniciar Atendimento" (claim_to_attend_enabled)
 * - canReassign: admin ou supervisor (assumir/transferir atendimento de outro)
 * - canRevealSensitive: "Exibir conteúdo oculto" — parâmetro sensitive_allow_reveal
 *   da empresa e (admin ou permissão reveal-sensitive-data), como no web
 * - useDeskflow: empresa com Flow Agent (menu "Reexecutar Flow Agent")
 *
 * Mesmas fontes do web: user/{id}/info (permissões, parâmetros, perfil) e company/{id}.
 */
object AttendanceRules {
    data class Rules(
        val claimRequired: Boolean = false,
        val canReassign: Boolean = false,
        val canRevealSensitive: Boolean = false,
        val useDeskflow: Boolean = false
    )

    @Volatile private var cached: Rules? = null

    suspend fun get(): Rules {
        cached?.let { return it }
        val api = AppContainer.apiService
        val userId = AppContainer.tokenManager.getUserId()

        val info = userId?.let { id -> runCatching { api.getRaw("user/$id/info").body()?.asJsonObject }.getOrNull() }
        val params = info?.get("parameters")?.takeIf { it.isJsonArray }?.asJsonArray?.firstOrNull()?.asJsonObject
            ?: runCatching { api.getRaw("parameter").body()?.asJsonObject?.getAsJsonArray("data")?.firstOrNull()?.asJsonObject }.getOrNull()
        val isAdmin = info.flag("is_admin")
        val permissions = info?.get("permissions")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }?.toSet().orEmpty()

        val companyId = runCatching {
            api.postRaw("auth/me").body()?.asJsonObject?.get("company_id")?.asInt
        }.getOrNull() ?: AppContainer.tokenManager.getCompanyId()
        val company = companyId?.let { id ->
            runCatching { api.getRaw("company/$id").body()?.asJsonObject?.let { it.getAsJsonObject("data") ?: it } }.getOrNull()
        }

        return Rules(
            claimRequired = params.flag("claim_to_attend_enabled"),
            canReassign = isAdmin || info.flag("is_supervisor"),
            canRevealSensitive = params.flag("sensitive_allow_reveal") && (isAdmin || "reveal-sensitive-data" in permissions),
            useDeskflow = company.flag("use_deskflow")
        ).also { cached = it }
    }

    fun clear() { cached = null }

    private fun JsonObject?.flag(key: String): Boolean {
        val p = this?.get(key)?.takeIf(JsonElement::isJsonPrimitive)?.asJsonPrimitive ?: return false
        return if (p.isBoolean) p.asBoolean else p.asString.let { it == "1" || it.equals("true", true) }
    }
}
