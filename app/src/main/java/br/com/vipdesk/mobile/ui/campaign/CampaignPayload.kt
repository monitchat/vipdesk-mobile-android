package br.com.vipdesk.mobile.ui.campaign

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Rascunho do wizard de campanha (tela 26/27). */
data class CampaignDraft(
    val title: String = "",
    val accountId: Int? = null,
    val official: Boolean = false,
    val groupIds: Set<Int> = emptySet(),
    val segmentId: Int? = null,
    val contactIds: Set<Int> = emptySet(),
    val message: String = "",
    /** Template da Meta como veio de social/{id}/templates; null = texto livre. */
    val template: JsonObject? = null,
    val templateParams: List<String> = emptyList(),
    val start: LocalDateTime = LocalDateTime.now().plusMinutes(30).withSecond(0).withNano(0),
    val minHour: Int = 8,
    val maxHour: Int = 18,
    val batchSize: Int = 100,
    val withoutResponsible: Boolean = false
)

/**
 * Monta o corpo de POST campaing exatamente como o web (Campaign.jsx::submit e
 * CampaignWizard.jsx): texto livre ou template da Meta com `template_data`.
 * Sem Android e sem rede: coberto por teste unitário.
 */
object CampaignPayload {
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val VAR = Regex("\\{\\{(\\d+)\\}\\}")

    fun build(d: CampaignDraft, myUserId: Int?): JsonObject = JsonObject().apply {
        addProperty("title", d.title.trim())
        addProperty("start_date", d.start.format(DATE))
        addProperty("min_time", "%02d:00".format(d.minHour))
        addProperty("max_time", "%02d:00".format(d.maxHour))
        addProperty("contacts_per_campaing", d.batchSize)
        add("contacts", JsonArray().apply { d.contactIds.forEach { add(it) } })
        add("groups", JsonArray().apply { d.groupIds.forEach { add(it) } })
        d.segmentId?.let { addProperty("segment_id", it) }
        if (d.withoutResponsible) addProperty("without_responsible", true)
        else myUserId?.let { addProperty("user_id", it) }

        val tpl = d.template
        if (tpl == null) {
            addProperty("template_campaign", false)
            addProperty("message", d.message.trim())
            add("accounts", JsonArray().apply { d.accountId?.let { add(it) } })
        } else {
            addProperty("template_campaign", true)
            d.accountId?.let { addProperty("accounts", it) }
            val data = templateData(tpl, d.templateParams)
            add("template_data", data)
            addProperty("message", data.get("message")?.asString.orEmpty())
        }
    }

    /** Quantas variáveis {{n}} o corpo do template tem (maior índice). */
    fun variableCount(template: JsonObject): Int =
        VAR.findAll(componentText(template, "BODY").orEmpty()).maxOfOrNull { it.groupValues[1].toInt() } ?: 0

    fun componentText(template: JsonObject, type: String): String? =
        template.getAsJsonArray("components")?.firstOrNull {
            it.isJsonObject && it.asJsonObject.get("type")?.asString.equals(type, ignoreCase = true)
        }?.asJsonObject?.get("text")?.takeIf { it.isJsonPrimitive }?.asString

    fun interpolate(text: String, params: List<String>): String =
        VAR.replace(text) { m -> params.getOrNull(m.groupValues[1].toInt() - 1)?.ifBlank { null } ?: m.value }

    /** Texto final do template (cabeçalho, corpo e rodapé) com as variáveis trocadas. */
    fun renderTemplate(template: JsonObject, params: List<String>): String =
        listOfNotNull(componentText(template, "HEADER"), componentText(template, "BODY"), componentText(template, "FOOTER"))
            .joinToString("\n") { interpolate(it, params) }

    /** `template_data` igual ao do web: o template + name/category/message/components/parameters. */
    fun templateData(template: JsonObject, params: List<String>): JsonObject {
        val data = template.deepCopy()
        // `components` aqui é o formato de ENVIO da Meta, não o do catálogo
        data.remove("components")
        data.addProperty("message", renderTemplate(template, params))
        val n = variableCount(template)
        val values = (0 until n).map { params.getOrNull(it).orEmpty() }
        data.add("components", JsonArray().apply {
            if (n > 0) add(JsonObject().apply {
                addProperty("type", "body")
                add("parameters", JsonArray().apply {
                    values.forEach { v -> add(JsonObject().apply { addProperty("type", "text"); addProperty("text", v) }) }
                })
            })
        })
        data.add("parameters", JsonArray().apply { values.forEach { add(it) } })
        return data
    }

    /** Validação por passo; retorna a mensagem do primeiro problema ou null. */
    fun validateAudience(d: CampaignDraft): String? = when {
        d.title.isBlank() -> "Dê um nome para a campanha"
        d.title.trim().length > 60 -> "O nome pode ter até 60 caracteres"
        d.accountId == null -> "Escolha o número que vai enviar"
        d.groupIds.isEmpty() && d.segmentId == null && d.contactIds.isEmpty() -> "Escolha o público: grupo, segmento ou contatos"
        else -> null
    }

    fun validateMessage(d: CampaignDraft): String? {
        val tpl = d.template
        return when {
            d.official && tpl == null -> "Escolha um template aprovado"
            tpl != null && (0 until variableCount(tpl)).any { d.templateParams.getOrNull(it).isNullOrBlank() } -> "Preencha todas as variáveis do template"
            tpl == null && d.message.isBlank() -> "Escreva a mensagem"
            else -> null
        }
    }

    fun validateSchedule(d: CampaignDraft, now: LocalDateTime = LocalDateTime.now()): String? = when {
        // O backend recusa início a menos de 5 minutos; folga para o envio chegar
        d.start.isBefore(now.plusMinutes(6)) -> "O início precisa ser daqui a pelo menos 6 minutos"
        d.minHour >= d.maxHour -> "A janela de envio precisa terminar depois de começar"
        d.batchSize < 1 -> "O lote precisa ter ao menos 1 contato"
        else -> null
    }
}
