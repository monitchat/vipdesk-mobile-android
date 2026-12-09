package br.com.vipdesk.mobile.data.sso

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import br.com.vipdesk.mobile.BuildConfig
import br.com.vipdesk.mobile.di.AppContainer
import com.google.gson.JsonObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * SSO no app (OIDC/SAML do api-v2):
 * 1. descobre o provedor pelo e-mail (auth/sso/discover);
 * 2. abre o login do provedor numa Custom Tab, com
 *    return_to=https://<host da API>/sso/app?c=<desafio> (App Link verificado);
 * 3. o backend volta para o app com ?handoff=...; o app troca o handoff em
 *    auth/sso/exchange mandando o verificador (só este app o conhece).
 * Verificador e e-mail ficam em SharedPreferences: o Android pode matar o app
 * enquanto a Custom Tab está aberta.
 */
object SsoFlow {
    /** App Link verificado (assetlinks.json do host da API); um esquema próprio poderia ser registrado por outro app. */
    val RETURN_URI: String = Uri.parse(BuildConfig.API_BASE_URL).let { "https://${it.host}/sso/app" }
    private const val PREFS = "sso_flow"
    private const val TTL_MS = 10 * 60 * 1000L

    data class Provider(val slug: String, val name: String?)

    /** Handoff recebido pelo MainActivity, consumido pela tela de login. */
    var pendingHandoff by mutableStateOf<String?>(null)

    suspend fun discover(email: String): Result<Provider?> = runCatching {
        val r = AppContainer.apiService.postRaw("auth/sso/discover", JsonObject().apply { addProperty("email", email.trim()) })
        if (r.code() == 422) throw Exception("Informe um e-mail válido")
        if (!r.isSuccessful) throw Exception("Não foi possível verificar o SSO (${r.code()})")
        val o = r.body()?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        if (o.get("sso")?.asBoolean != true) null
        else Provider(o.get("slug").asString, o.get("name")?.takeIf { it.isJsonPrimitive }?.asString)
    }

    /** Gera o par verificador/desafio, guarda o estado e abre a Custom Tab. */
    fun launch(context: Context, provider: Provider, email: String) {
        val verifier = newVerifier()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("verifier", verifier)
            .putString("email", email.trim())
            .putLong("started_at", System.currentTimeMillis())
            .apply()
        val returnTo = "$RETURN_URI?c=${challengeOf(verifier)}"
        val url = Uri.parse(BuildConfig.API_BASE_URL).buildUpon()
            .appendEncodedPath("auth/sso/${Uri.encode(provider.slug)}/redirect")
            .appendQueryParameter("return_to", returnTo)
            .build()
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, url)
    }

    /** Verificador e e-mail do login em andamento (uso único). */
    fun consume(context: Context): Pair<String, String>? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val verifier = p.getString("verifier", null)
        val email = p.getString("email", null).orEmpty()
        val started = p.getLong("started_at", 0)
        p.edit().clear().apply()
        if (verifier == null || System.currentTimeMillis() - started > TTL_MS) return null
        return verifier to email
    }

    fun newVerifier(): String {
        val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    /** base64url(sha256(verificador)), igual ao MobileSsoReturn do backend. */
    fun challengeOf(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
