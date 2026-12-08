package br.com.vipdesk.mobile.data

import br.com.vipdesk.mobile.data.model.TicketFilters
import br.com.vipdesk.mobile.data.repository.TicketListQuery
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TicketListQueryTest {

    @Test
    fun `abertos e meus usam as condicoes do web`() {
        val p = TicketListQuery.params("open", " impressora ", TicketFilters(owner = TicketFilters.Owner.ME, priority = "high", departmentId = 3658), myUserId = 8770, skip = 0, take = 50)
        assertEquals("""[["current_progress","<",100],["user_id","=",8770],["priority","=","high"]]""", p["filter"])
        assertEquals("impressora", p["search"])
        assertEquals("3658", p["department_id"])
        assertEquals("false", p["closed"])
        assertNull(p["ticket_status_id"])
    }

    @Test
    fun `sem responsavel filtra user_id nulo e todos nao filtra progresso`() {
        val p = TicketListQuery.params("all", "", TicketFilters(owner = TicketFilters.Owner.NONE, statusId = 7198), null, 50, 50)
        assertEquals("""[["user_id","=",null]]""", p["filter"])
        assertEquals("7198", p["ticket_status_id"])
        assertEquals("50", p["skip"])
        assertNull(p["search"])
    }

    @Test
    fun `linha do web vira item da lista`() {
        val row = JsonParser.parseString(
            """{"id":8170820,"ticket_number":"2026000049","title":"Impressora","priority":"high","status":"Novo Ticket",
               "closed_at":"","current_progress":"0","contact_name":"RICARDO","user":"","user_id":"","department":"Suporte",
               "created_at":"2026-12-08T22:33:00.000000Z","updated_at_ts":1796772780,"breached_resolution":true}"""
        ).asJsonObject
        val t = TicketListQuery.parseRow(row)!!
        assertTrue(t.isOpen)
        assertNull(t.ownerName)
        assertNull(t.ownerId)
        assertEquals("Suporte", t.departmentName)
        assertTrue(t.slaBreached)
        assertEquals("2026-12-08T23:33:00Z", t.updatedAt)

        val closed = TicketListQuery.parseRow(row.deepCopy().apply { addProperty("current_progress", "100"); addProperty("user_id", 8770) })!!
        assertFalse(closed.isOpen)
        assertFalse(closed.slaBreached) // SLA só conta em ticket aberto
        assertEquals(8770, closed.ownerId)
    }
}
