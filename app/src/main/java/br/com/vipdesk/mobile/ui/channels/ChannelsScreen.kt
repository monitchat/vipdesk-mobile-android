package br.com.vipdesk.mobile.ui.channels

import br.com.vipdesk.mobile.ui.theme.Tint
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.vipdesk.mobile.data.socket.SocketEvent
import br.com.vipdesk.mobile.di.AppContainer
import br.com.vipdesk.mobile.ui.common.sourceVisual
import br.com.vipdesk.mobile.ui.components.VdButton
import br.com.vipdesk.mobile.ui.components.VdButtonStyle
import br.com.vipdesk.mobile.ui.components.VdCard
import br.com.vipdesk.mobile.ui.components.VdEmptyState
import br.com.vipdesk.mobile.ui.components.VdSubHeader
import br.com.vipdesk.mobile.ui.components.VdTag
import br.com.vipdesk.mobile.ui.modules.apiGet
import br.com.vipdesk.mobile.ui.modules.apiPost
import br.com.vipdesk.mobile.ui.modules.bool
import br.com.vipdesk.mobile.ui.modules.int
import br.com.vipdesk.mobile.ui.modules.obj
import br.com.vipdesk.mobile.ui.modules.str
import br.com.vipdesk.mobile.ui.theme.AppTheme
import br.com.vipdesk.mobile.ui.theme.Brand
import com.google.gson.JsonObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** Um número de WhatsApp da empresa (GET social/whatsapp). */
data class WhatsAppChannel(
    val id: Int,
    val phone: String,
    val name: String?,
    val connected: Boolean,
    val official: Boolean
)

private const val QR_TTL_SECONDS = 60

/**
 * Canais (tela 32): números de WhatsApp com o status da conexão. Número
 * desconectado da API não oficial reconecta por QR (social/whatsapp/createQrCode),
 * como no web. O QR chega na resposta ou pelo socket (WhatsAppQRCodeCreated);
 * WhatsAppLoginSuccess confirma a leitura.
 */
@Composable
fun ChannelsScreen(onBack: () -> Unit) {
    val c = AppTheme.colors
    val scope = rememberCoroutineScope()
    var channels by remember { mutableStateOf<List<WhatsAppChannel>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var qrFor by remember { mutableStateOf<WhatsAppChannel?>(null) }

    suspend fun load() {
        apiGet("social/whatsapp").fold(
            onSuccess = { el ->
                val arr = when {
                    el.isJsonArray -> el.asJsonArray
                    el.isJsonObject && el.asJsonObject.get("data")?.isJsonArray == true -> el.asJsonObject.getAsJsonArray("data")
                    else -> com.google.gson.JsonArray()
                }
                channels = arr.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject?.let(::parseChannel) }
                error = null
            },
            onFailure = { error = it.message }
        )
    }
    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().background(c.background)) {
        VdSubHeader(title = "Canais", subtitle = "Configurações › Canais", onBack = onBack)
        when {
            error != null && channels == null -> VdEmptyState(Icons.Outlined.WifiOff, "Não foi possível carregar", error ?: "", ctaLabel = "Tentar de novo", onCta = { scope.launch { load() } })
            channels == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
            channels!!.isEmpty() -> VdEmptyState(Icons.Outlined.QrCode2, "Nenhum número de WhatsApp", "Os números são cadastrados no VipDesk web, em Configurações › Canais.")
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(channels!!, key = { it.id }) { ch -> ChannelCard(ch, onConnect = { qrFor = ch }) }
                item {
                    Text(
                        "Instagram, Facebook e números da API oficial (Meta) são conectados pelo VipDesk web.",
                        fontSize = 12.sp, color = c.muted, modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp)
                    )
                }
            }
        }
    }

    qrFor?.let { ch ->
        QrSheet(ch, onDismiss = { qrFor = null }, onConnected = { qrFor = null; scope.launch { load() } })
    }
}

private fun parseChannel(o: JsonObject): WhatsAppChannel? {
    val id = o.int("id") ?: return null
    return WhatsAppChannel(
        id = id,
        phone = o.str("phone_number") ?: return null,
        name = o.str("name") ?: o.str("description"),
        connected = o.bool("connected") == true,
        // Conta com chave da Cloud API (Meta) não usa QR
        official = o.str("whatsapp_account_key") != null || o.str("phone_number_id") != null
    )
}

/** Formata 5527998553591 → +55 27 99855-3591. */
fun formatPhone(raw: String): String {
    val d = raw.filter { it.isDigit() }
    return if (d.length == 13 && d.startsWith("55")) "+55 ${d.substring(2, 4)} ${d.substring(4, 9)}-${d.substring(9)}"
    else if (d.length == 12 && d.startsWith("55")) "+55 ${d.substring(2, 4)} ${d.substring(4, 8)}-${d.substring(8)}"
    else "+$d"
}

@Composable
private fun ChannelCard(ch: WhatsAppChannel, onConnect: () -> Unit) {
    val c = AppTheme.colors
    VdCard(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).background(Brand.whatsapp.copy(alpha = 0.12f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(sourceVisual("whatsapp").icon, null, tint = Brand.whatsapp, modifier = Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(ch.name ?: "WhatsApp", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                Text(formatPhone(ch.phone), fontSize = 13.sp, color = c.textTertiary)
                Text(if (ch.official) "API oficial (Meta)" else "API não oficial · QR Code", fontSize = 11.sp, color = c.muted)
            }
            if (ch.connected) VdTag("Conectado", color = Tint.greenFg, background = Tint.greenBg)
            else VdTag("Desconectado", color = Tint.redFg, background = Tint.redBg)
        }
        if (!ch.connected && !ch.official) {
            Spacer(Modifier.height(12.dp))
            VdButton("Conectar com QR Code", onClick = onConnect, icon = Icons.Outlined.QrCode2, modifier = Modifier.fillMaxWidth())
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun QrSheet(ch: WhatsAppChannel, onDismiss: () -> Unit, onConnected: () -> Unit) {
    val c = AppTheme.colors
    val scope = rememberCoroutineScope()
    var qr by remember { mutableStateOf<String?>(null) }
    var pairing by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var secondsLeft by remember { mutableStateOf(0) }
    var connected by remember { mutableStateOf(false) }

    fun request() {
        loading = true; error = null; qr = null; pairing = null
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        scope.launch {
            val body = JsonObject().apply {
                addProperty("connection_type", 2)
                addProperty("token", token)
                addProperty("phone_number", ch.phone)
            }
            apiPost("social/whatsapp/createQrCode", body).fold(
                onSuccess = { el ->
                    // Alguns servidores devolvem o QR na hora; os outros mandam pelo socket
                    el.takeIf { it.isJsonObject }?.asJsonObject?.str("base64")?.let { qr = it; loading = false; secondsLeft = QR_TTL_SECONDS }
                },
                onFailure = { loading = false; error = it.message ?: "Não foi possível gerar o QR Code" }
            )
        }
    }

    LaunchedEffect(Unit) {
        request()
        AppContainer.socketService.events.collect { ev ->
            when (ev) {
                is SocketEvent.WhatsAppQrCreated -> {
                    ev.data.obj("qrCode")?.str("file_name")?.let { qr = it; loading = false; secondsLeft = QR_TTL_SECONDS }
                    pairing = ev.data.str("paringCode")
                }
                is SocketEvent.WhatsAppLoginSuccess -> { connected = true; delay(1500); onConnected() }
                else -> Unit
            }
        }
    }
    // Contagem regressiva da validade do QR
    LaunchedEffect(qr) {
        while (qr != null && secondsLeft > 0) { delay(1000); secondsLeft-- }
    }
    // Sem resposta do servidor em 40 s: libera para tentar de novo
    LaunchedEffect(loading) {
        if (loading) { delay(40_000); if (loading) { loading = false; error = "O servidor não respondeu. Gere um novo QR Code." } }
    }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface, dragHandle = { br.com.vipdesk.mobile.ui.components.VdSheetHandle() }
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Conectar ${formatPhone(ch.phone)}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            Text(
                "No celular desse número, abra o WhatsApp › Aparelhos conectados › Conectar um aparelho e aponte a câmera para o código.",
                fontSize = 13.sp, color = c.muted, textAlign = TextAlign.Center, lineHeight = 19.sp
            )
            Box(
                Modifier.size(232.dp).border(1.dp, c.divider, RoundedCornerShape(14.dp)).padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                val current = qr
                when {
                    connected -> Text("Conectado!", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = c.success)
                    loading -> CircularProgressIndicator(color = c.primary)
                    current != null && secondsLeft > 0 -> QrImage(current)
                    current != null -> Text("QR Code expirado", fontSize = 14.sp, color = c.muted)
                    else -> Icon(Icons.Outlined.QrCode2, null, tint = c.placeholder, modifier = Modifier.size(96.dp))
                }
            }
            when {
                error != null -> Text(error ?: "", fontSize = 12.sp, color = c.danger, textAlign = TextAlign.Center)
                qr != null && secondsLeft > 0 && !connected -> Text("Expira em ${secondsLeft}s", fontSize = 12.sp, color = c.muted)
            }
            pairing?.let { Text("Código de pareamento: $it", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.text) }
            if (!connected) {
                VdButton(
                    "Gerar novo", onClick = { request() }, style = VdButtonStyle.Secondary,
                    icon = Icons.Outlined.QrCode2, modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** O QR vem como data URL base64 ou como URL de imagem. */
@Composable
private fun QrImage(src: String) {
    if (src.startsWith("data:")) {
        val bmp = remember(src) {
            runCatching {
                val bytes = android.util.Base64.decode(src.substringAfter(","), android.util.Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
        if (bmp != null) Image(bmp, "QR Code", Modifier.fillMaxSize())
        else Text("Não foi possível exibir o QR Code", fontSize = 12.sp, color = AppTheme.colors.danger)
    } else {
        coil.compose.AsyncImage(model = src, contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
    }
}
