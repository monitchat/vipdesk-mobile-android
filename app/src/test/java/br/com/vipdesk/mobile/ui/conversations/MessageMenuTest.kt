package br.com.vipdesk.mobile.ui.conversations

import br.com.vipdesk.mobile.data.model.Message
import br.com.vipdesk.mobile.ui.conversations.MessageMenu.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageMenuTest {
    private val now = 1_800_000_000_000L
    private fun ctx(ageMs: Long = 60_000, deskflow: Boolean = false, reveal: Boolean = false) =
        MessageMenu.Context(now, now - ageMs, deskflow, reveal)

    private fun msg(
        sender: Int = 1, type: Int = 0, text: String? = "<p>Olá</p>", status: Int = 1,
        official: Boolean = false, wamid: String? = "wamid.1", deleted: Boolean = false,
        src: String? = null, pinned: Boolean = false, source: String? = "whatsapp"
    ) = Message(
        id = 1, message = text, messageType = type, sender = sender, status = status, src = src, source = source,
        whatsappOfficial = official, providerMessageId = wamid, deleted = deleted, pinned = pinned
    )

    private fun actions(m: Message, c: MessageMenu.Context = ctx()) = MessageMenu.build(m, c).actions

    @Test fun enviada_de_texto_tem_responder_copiar_fixar_apagar() {
        assertEquals(listOf(Action.REPLY, Action.COPY, Action.PIN, Action.HIDE_SENSITIVE, Action.DELETE), actions(msg()))
    }

    @Test fun recebida_tem_comentar_e_nao_tem_apagar() {
        val a = actions(msg(sender = 0, status = 3))
        assertTrue(Action.COMMENT in a)
        assertFalse(Action.DELETE in a)
    }

    @Test fun apagar_some_depois_de_2h_e_em_conta_oficial() {
        assertFalse(Action.DELETE in actions(msg(), ctx(ageMs = MessageMenu.DELETE_WINDOW_MS + 1)))
        assertFalse(Action.DELETE in actions(msg(official = true)))
    }

    @Test fun reagir_so_em_conta_oficial_com_wamid() {
        assertTrue(MessageMenu.build(msg(official = true), ctx()).canReact)
        assertFalse(MessageMenu.build(msg(official = false), ctx()).canReact)
        assertFalse(MessageMenu.build(msg(official = true, wamid = "-1"), ctx()).canReact)
        assertFalse(MessageMenu.build(msg(official = true, deleted = true), ctx()).canReact)
        // Webchat também vem como "oficial", mas o backend recusa a reação
        assertFalse(MessageMenu.build(msg(official = true).copy(accountNumber = "webchat", source = "webchat"), ctx()).canReact)
        assertTrue(MessageMenu.build(msg(official = true).copy(accountNumber = "5527998553591"), ctx()).canReact)
    }

    @Test fun apagada_so_copiar() {
        assertEquals(listOf(Action.COPY), actions(msg(deleted = true)))
    }

    @Test fun reenviar_em_erro_ou_travada() {
        assertTrue(Action.RESEND in actions(msg(status = -1)))
        assertTrue(Action.RESEND in actions(msg(status = 15)))
        assertTrue(Action.RESEND in actions(msg(status = 0, wamid = "", text = "x"), ctx(ageMs = 120_000)))
        assertFalse(Action.RESEND in actions(msg(status = 0, wamid = "", text = "x"), ctx(ageMs = 10_000)))
        assertFalse(Action.RESEND in actions(msg(sender = 0, status = -1)))
    }

    @Test fun midia_imagem_baixar_compartilhar_encaminhar() {
        val a = actions(msg(type = 4, text = "", src = "app/x.jpg"))
        assertTrue(a.containsAll(listOf(Action.DOWNLOAD_MEDIA, Action.SHARE_MEDIA, Action.FORWARD_MEDIA)))
        assertFalse(Action.COPY in a)
    }

    @Test fun audio_transcrever_e_baixar() {
        val a = actions(msg(type = 5, text = "", src = "app/a.ogg"))
        assertTrue(Action.TRANSCRIBE in a && Action.DOWNLOAD_AUDIO in a)
        val transcrito = msg(type = 5, text = "", src = "app/a.ogg").copy(transcription = "oi")
        assertFalse(Action.TRANSCRIBE in actions(transcrito))
    }

    @Test fun flow_agent_so_recebida_com_deskflow() {
        assertTrue(Action.RERUN_FLOW in actions(msg(sender = 0, status = 3), ctx(deskflow = true)))
        assertFalse(Action.RERUN_FLOW in actions(msg(sender = 0, status = 3), ctx(deskflow = false)))
        assertFalse(Action.RERUN_FLOW in actions(msg(sender = 1), ctx(deskflow = true)))
    }

    @Test fun conteudo_sensivel() {
        val oculto = msg().copy(hasSensitiveContent = true)
        assertTrue(Action.REVEAL_SENSITIVE in actions(oculto, ctx(reveal = true)))
        assertFalse(Action.REVEAL_SENSITIVE in actions(oculto, ctx(reveal = false)))
        assertFalse(Action.HIDE_SENSITIVE in actions(oculto))
        assertTrue(Action.REVEAL_CPF in actions(msg().copy(hasMaskedCpf = true)))
    }

    @Test fun desafixar_quando_fixada() {
        val a = actions(msg(pinned = true))
        assertTrue(Action.UNPIN in a && Action.PIN !in a)
    }

    @Test fun comentario_e_sistema_sem_menu() {
        assertTrue(actions(msg(source = "comment")).isEmpty())
        assertTrue(actions(msg(source = "system_log")).isEmpty())
    }

    @Test fun reacoes_agrupadas_pela_mais_recente_de_cada_lado() {
        fun r(id: Int, sender: Int, emoji: String) = Message(id = id, messageType = 13, sender = sender, message = emoji, providerMessageId = "r$id", quotedProviderId = "wamid.1")
        val map = MessageMenu.reactionsByTarget(listOf(r(1, 1, "👍"), r(2, 1, "❤️"), r(3, 0, "❤️")))
        assertEquals(listOf(MessageMenu.Reaction("❤️", 2, true)), map["wamid.1"])
        assertEquals("", MessageMenu.reactionToSend("❤️", "❤️"))
        assertEquals("👍", MessageMenu.reactionToSend("❤️", "👍"))
    }
}
