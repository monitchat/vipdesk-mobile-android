package br.com.vipdesk.mobile.ui

import br.com.vipdesk.mobile.ui.campaign.CampaignDraft
import br.com.vipdesk.mobile.ui.campaign.CampaignPayload
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CampaignPayloadTest {

    private val start = LocalDateTime.of(2026, 12, 10, 14, 30)

    @Test
    fun `texto livre gera o payload do web`() {
        val d = CampaignDraft(
            title = "  Natal  ", accountId = 12, contactIds = setOf(1, 2), groupIds = setOf(7),
            message = " Olá! ", start = start, minHour = 8, maxHour = 18, batchSize = 100
        )
        val p = CampaignPayload.build(d, myUserId = 99)
        assertEquals("Natal", p["title"].asString)
        assertEquals("2026-12-10 14:30", p["start_date"].asString)
        assertEquals("08:00", p["min_time"].asString)
        assertEquals("18:00", p["max_time"].asString)
        assertEquals(12, p["accounts"].asJsonArray[0].asInt)
        assertEquals(2, p["contacts"].asJsonArray.size())
        assertEquals(7, p["groups"].asJsonArray[0].asInt)
        assertEquals("Olá!", p["message"].asString)
        assertFalse(p["template_campaign"].asBoolean)
        assertEquals(99, p["user_id"].asInt)
        assertNull(p["without_responsible"])
    }

    @Test
    fun `sem responsavel nao manda user_id`() {
        val p = CampaignPayload.build(CampaignDraft(title = "x", accountId = 1, withoutResponsible = true, start = start), 99)
        assertTrue(p["without_responsible"].asBoolean)
        assertNull(p["user_id"])
    }

    private val template = JsonParser.parseString(
        """{"name":"promo_natal","category":"MARKETING","language":"pt_BR","components":[
            {"type":"HEADER","format":"TEXT","text":"Oferta"},
            {"type":"BODY","text":"Olá {{1}}, use o cupom {{2}}."},
            {"type":"FOOTER","text":"Loja X"}]}"""
    ).asJsonObject

    @Test
    fun `template monta template_data com componentes de envio e mensagem interpolada`() {
        assertEquals(2, CampaignPayload.variableCount(template))
        val d = CampaignDraft(title = "t", accountId = 5, official = true, template = template, templateParams = listOf("cliente", "NATAL10"), start = start, batchSize = 500)
        val p = CampaignPayload.build(d, 1)
        assertTrue(p["template_campaign"].asBoolean)
        assertEquals(5, p["accounts"].asInt)
        val td = p["template_data"].asJsonObject
        assertEquals("promo_natal", td["name"].asString)
        assertEquals("MARKETING", td["category"].asString)
        assertEquals("Oferta\nOlá cliente, use o cupom NATAL10.\nLoja X", td["message"].asString)
        assertEquals(td["message"].asString, p["message"].asString)
        val body = td["components"].asJsonArray[0].asJsonObject
        assertEquals("body", body["type"].asString)
        assertEquals("NATAL10", body["parameters"].asJsonArray[1].asJsonObject["text"].asString)
        assertEquals(listOf("cliente", "NATAL10"), td["parameters"].asJsonArray.map { it.asString })
    }

    @Test
    fun `validacoes por passo`() {
        assertNotNull(CampaignPayload.validateAudience(CampaignDraft(title = "", accountId = 1, contactIds = setOf(1))))
        assertNotNull(CampaignPayload.validateAudience(CampaignDraft(title = "x", accountId = null, contactIds = setOf(1))))
        assertNotNull(CampaignPayload.validateAudience(CampaignDraft(title = "x", accountId = 1)))
        assertNull(CampaignPayload.validateAudience(CampaignDraft(title = "x", accountId = 1, segmentId = 3)))

        assertNotNull(CampaignPayload.validateMessage(CampaignDraft(official = true)))
        assertNotNull(CampaignPayload.validateMessage(CampaignDraft(template = template, templateParams = listOf("a", ""))))
        assertNull(CampaignPayload.validateMessage(CampaignDraft(message = "oi")))

        val now = LocalDateTime.of(2026, 12, 10, 10, 0)
        assertNotNull(CampaignPayload.validateSchedule(CampaignDraft(start = now.plusMinutes(5)), now))
        assertNotNull(CampaignPayload.validateSchedule(CampaignDraft(start = now.plusHours(1), minHour = 18, maxHour = 8), now))
        assertNull(CampaignPayload.validateSchedule(CampaignDraft(start = now.plusHours(1)), now))
    }
}
