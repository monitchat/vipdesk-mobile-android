package br.com.vipdesk.mobile.data.repository

import android.util.Base64
import br.com.vipdesk.mobile.data.api.ApiService
import br.com.vipdesk.mobile.data.local.TokenManager
import br.com.vipdesk.mobile.data.model.CompanyOption
import br.com.vipdesk.mobile.data.model.LoginRequest
import br.com.vipdesk.mobile.data.model.LoginResponse
import br.com.vipdesk.mobile.data.model.MfaChallenge
import br.com.vipdesk.mobile.data.model.MfaResendRequest
import br.com.vipdesk.mobile.data.model.MfaVerifyRequest
import br.com.vipdesk.mobile.data.model.User
import org.json.JSONObject

class AuthRepository(
    private val apiService: ApiService,
    private val tokenManager: TokenManager
) {

    /** Resultado do login: sessão criada ou desafio MFA pendente. */
    sealed class LoginOutcome {
        data object LoggedIn : LoginOutcome()
        data class MfaRequired(val challenge: MfaChallenge) : LoginOutcome()
        data class SelectCompany(val companies: List<CompanyOption>) : LoginOutcome()
    }

    suspend fun login(email: String, password: String, companyId: Int? = null): Result<LoginOutcome> {
        return try {
            val response = apiService.login(LoginRequest(email, password, companyId))
            handleAuthResponse(response, email)
        } catch (e: java.net.UnknownHostException) {
            Result.failure(Exception("Sem conexao com a internet"))
        } catch (e: java.net.SocketTimeoutException) {
            Result.failure(Exception("Tempo de conexao esgotado"))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Erro ao fazer login"))
        }
    }

    /** Segundo passo do login: código TOTP, código por e-mail ou código de recuperação. */
    suspend fun verifyMfa(challenge: MfaChallenge, code: String, email: String): Result<LoginOutcome> {
        return try {
            val response = apiService.verifyMfa(MfaVerifyRequest(challenge.token, code.trim()))
            handleAuthResponse(response, email)
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Erro ao verificar código"))
        }
    }

    suspend fun resendMfaEmail(challenge: MfaChallenge): Result<Unit> {
        return try {
            val response = apiService.resendMfaEmail(MfaResendRequest(challenge.token))
            if (response.isSuccessful) Result.success(Unit)
            else Result.failure(Exception(errorMessage(response, "Não foi possível reenviar o código")))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Não foi possível reenviar o código"))
        }
    }

    /** Fim do SSO: troca o handoff pela sessão (mesma resposta do login, inclusive MFA). */
    suspend fun ssoExchange(handoff: String, verifier: String, email: String): Result<LoginOutcome> {
        return try {
            val body = com.google.gson.JsonObject().apply {
                addProperty("handoff", handoff)
                addProperty("code_verifier", verifier)
            }
            val response = apiService.ssoExchange(body)
            if (response.code() == 401) Result.failure(Exception("O login pelo SSO expirou. Tente de novo."))
            else handleAuthResponse(response, email)
        } catch (e: java.io.IOException) {
            Result.failure(Exception("Sem conexão com a internet"))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Erro no login pelo SSO"))
        }
    }

    /** Cadastro self-service: cria usuário + empresa; o acesso começa após confirmar o e-mail. */
    suspend fun register(
        name: String, email: String, phone: String, password: String,
        companyName: String, cnpj: String?, segment: String?
    ): Result<Unit> {
        return try {
            val body = com.google.gson.JsonObject().apply {
                addProperty("name", name)
                addProperty("email", email)
                addProperty("phone_number", phone)
                addProperty("password", password)
                addProperty("accept_terms", true)
                addProperty("free_registration", true)
                addProperty("company_name", companyName)
                addProperty("corporate_name", companyName)
                cnpj?.let { addProperty("cpf_cnpj", it) }
                segment?.let { addProperty("segment", it) }
                addProperty("origin", "app_android")
                addProperty("utm_source", "app_android")
            }
            val response = apiService.register(body)
            val status = response.body()?.get("status")?.takeIf { it.isJsonPrimitive }?.asString
            when {
                response.isSuccessful && status != "error" -> Result.success(Unit)
                response.code() == 429 -> Result.failure(Exception("Muitas tentativas. Tente novamente mais tarde."))
                else -> {
                    val raw = runCatching { response.errorBody()?.string() }.getOrNull()
                    val msg = runCatching {
                        val o = com.google.gson.JsonParser.parseString(raw).asJsonObject
                        o.getAsJsonObject("errors")?.entrySet()?.firstOrNull()?.value?.asJsonArray?.firstOrNull()?.asString
                            ?: o.get("error")?.asString ?: o.get("message")?.asString
                    }.getOrNull()
                    Result.failure(Exception(msg ?: "Não foi possível criar a conta"))
                }
            }
        } catch (e: java.io.IOException) {
            Result.failure(Exception("Sem conexão com a internet"))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Não foi possível criar a conta"))
        }
    }

    /** Pede o link de redefinição; a troca da senha acontece pelo link do e-mail (web). */
    suspend fun requestPasswordReset(email: String): Result<String> {
        return try {
            val body = com.google.gson.JsonObject().apply { addProperty("email", email.trim()) }
            val response = apiService.requestPasswordResetLink(body)
            if (response.isSuccessful) {
                Result.success(
                    response.body()?.get("message")?.takeIf { it.isJsonPrimitive }?.asString
                        ?: "Se o e-mail existir, enviaremos um link para redefinir a senha."
                )
            } else if (response.code() == 422) {
                Result.failure(Exception("Informe um e-mail válido"))
            } else if (response.code() == 429) {
                Result.failure(Exception("Muitas tentativas. Aguarde alguns minutos e tente de novo."))
            } else {
                Result.failure(Exception(errorMessage(response, "Não foi possível enviar o link")))
            }
        } catch (e: java.io.IOException) {
            Result.failure(Exception("Sem conexão com a internet"))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Não foi possível enviar o link"))
        }
    }

    private suspend fun handleAuthResponse(response: retrofit2.Response<LoginResponse>, email: String): Result<LoginOutcome> {
        val body = response.body()
        if (response.isSuccessful && body != null) {
            if (body.status == "select_company" || (body.multipleCompanies && !body.companies.isNullOrEmpty())) {
                return Result.success(LoginOutcome.SelectCompany(body.companies.orEmpty()))
            }
            if (body.mfaRequired && !body.mfaToken.isNullOrBlank()) {
                return Result.success(LoginOutcome.MfaRequired(MfaChallenge(body.mfaToken, body.mfaMethod ?: "totp", body.emailHint)))
            }
            val token = body.token
            if (token.isNullOrBlank()) return Result.failure(Exception("Resposta invalida do servidor"))
            tokenManager.saveToken(token)
            try {
                val payload = decodeJwtPayload(token)
                val userId = payload.optInt("id", -1)
                val name = payload.optString("name", "")
                val userEmail = payload.optString("email", email)
                val companyId = payload.optInt("company_id", -1)
                if (userId > 0) {
                    tokenManager.saveUserInfo(
                        userId = userId,
                        name = name,
                        email = userEmail,
                        companyId = if (companyId > 0) companyId else null
                    )
                }
            } catch (_: Exception) { }
            return Result.success(LoginOutcome.LoggedIn)
        }
        val fallback = when (response.code()) {
            401 -> "E-mail ou senha incorretos"
            403 -> "Acesso negado"
            422 -> "Dados invalidos"
            429 -> "Muitas tentativas. Aguarde e tente novamente"
            500 -> "Erro interno do servidor"
            525 -> "Erro de conexao com o servidor. Tente novamente"
            else -> response.message().ifBlank { "Erro ao fazer login (${response.code()})" }
        }
        return Result.failure(Exception(errorMessage(response, fallback)))
    }

    // Mensagem do backend ({message} ou {errors.global.message}) quando existir.
    private fun errorMessage(response: retrofit2.Response<*>, fallback: String): String {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull() ?: return fallback
        return runCatching {
            val obj = JSONObject(raw)
            obj.optJSONObject("errors")?.optJSONObject("global")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull() ?: fallback
    }

    /** Revoga o token no servidor (com limite de tempo) e limpa a sessão local. */
    suspend fun logout() {
        try {
            kotlinx.coroutines.withTimeoutOrNull(5_000) { apiService.logout() }
        } catch (_: Exception) { }
        tokenManager.clearAll()
    }

    suspend fun isLoggedIn(): Boolean = tokenManager.isLoggedIn()

    suspend fun getCurrentUserId(): Int? = tokenManager.getUserId()

    suspend fun getUsers(): Result<List<User>> {
        return try {
            val response = apiService.getUsers()
            if (response.isSuccessful && response.body()?.data != null) {
                Result.success(response.body()!!.data!!)
            } else {
                Result.failure(Exception("Erro ao buscar usuarios"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun decodeJwtPayload(jwt: String): JSONObject {
        val parts = jwt.split(".")
        if (parts.size < 2) throw IllegalArgumentException("Invalid JWT")
        val payload = String(Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        return JSONObject(payload)
    }
}
