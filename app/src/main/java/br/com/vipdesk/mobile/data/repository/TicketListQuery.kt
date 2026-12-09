package br.com.vipdesk.mobile.data.repository

import br.com.vipdesk.mobile.data.model.TicketFilters
import br.com.vipdesk.mobile.data.model.TicketListItem
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

/**
 * Monta os parâmetros e lê as linhas da listagem de tickets do web (GET ticket),
 * para o app ter os mesmos filtros e permissões do web. Sem estado e sem rede:
 * coberto por teste unitário.
 */
object TicketListQuery {

    /** status: open | closed | all — mesma regra do web (current_progress < 100 = aberto). */
    fun params(status: String, query: String, filters: TicketFilters, myUserId: Int?, skip: Int, take: Int): Map<String, String> {
        val conds = JsonArray()
        when (status) {
            "open" -> conds.add(cond("current_progress", "<", JsonPrimitive(100)))
            "closed" -> conds.add(cond("current_progress", ">=", JsonPrimitive(100)))
        }
        when (filters.owner) {
            TicketFilters.Owner.ME -> myUserId?.let { conds.add(cond("user_id", "=", JsonPrimitive(it))) }
            TicketFilters.Owner.NONE -> conds.add(cond("user_id", "=", JsonNull.INSTANCE))
            TicketFilters.Owner.ANY -> Unit
        }
        filters.priority?.let { conds.add(cond("priority", "=", JsonPrimitive(it))) }

        val p = linkedMapOf(
            "skip" to skip.toString(),
            "take" to take.toString(),
            "order" to "id",
            "order_direction" to "desc",
            "closed" to (status != "open").toString(),
            "filter" to conds.toString()
        )
        query.trim().takeIf { it.isNotEmpty() }?.let { p["search"] = it }
        filters.departmentId?.let { p["department_id"] = it.toString() }
        filters.statusId?.let { p["ticket_status_id"] = it.toString() }
        return p
    }

    private fun cond(field: String, op: String, value: JsonElement) = JsonArray().apply {
        add(field); add(op); add(value)
    }

    /** Uma linha do GET ticket → item da lista. Campos vêm com tipos variados ('' / número / string). */
    fun parseRow(o: JsonObject): TicketListItem? {
        val id = o.int("id") ?: return null
        val progress = o.int("current_progress") ?: o.int("progress") ?: 0
        val closed = o.str("closed_at") != null || progress >= 100
        val updatedTs = o.long("updated_at_ts")
        return TicketListItem(
            id = id,
            ticketNumber = o.str("ticket_number"),
            title = o.str("title"),
            priority = o.str("priority"),
            status = o.str("status"),
            isOpen = !closed,
            contactName = o.str("contact_name") ?: "Contato",
            contactAvatar = o.str("contact_avatar"),
            ownerName = o.str("user"),
            createdAt = o.str("created_at"),
            updatedAt = updatedTs?.let { java.time.Instant.ofEpochSecond(it).toString() } ?: o.str("created_at"),
            ownerId = o.int("user_id"),
            departmentName = o.str("department"),
            slaBreached = !closed && (o.bool("breached_resolution") || o.bool("breached_first_response")),
            resolutionDueTs = o.long("resolution_due_ts")
        )
    }

    fun parsePage(body: JsonObject?): Pair<List<TicketListItem>, Int?> {
        val rows = body?.get("data")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList<TicketListItem>() to null
        val items = rows.mapNotNull { el -> el.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseRow) }
        return items to body.int("total_records")
    }

    private fun JsonObject.prim(key: String): JsonPrimitive? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive

    private fun JsonObject.str(key: String): String? =
        prim(key)?.asString?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    private fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()

    private fun JsonObject.long(key: String): Long? = str(key)?.toDoubleOrNull()?.toLong()

    private fun JsonObject.bool(key: String): Boolean {
        val p = prim(key) ?: return false
        return when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> p.asInt != 0
            else -> p.asString == "1" || p.asString.equals("true", true)
        }
    }
}
