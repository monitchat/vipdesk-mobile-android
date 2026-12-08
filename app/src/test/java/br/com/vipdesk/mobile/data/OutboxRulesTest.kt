package br.com.vipdesk.mobile.data

import br.com.vipdesk.mobile.data.network.Connectivity
import br.com.vipdesk.mobile.data.outbox.Outbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxRulesTest {
    @Test
    fun `espera crescente entre tentativas com teto de 60s`() {
        assertEquals(2_000L, Outbox.backoffMs(1))
        assertEquals(4_000L, Outbox.backoffMs(2))
        assertEquals(32_000L, Outbox.backoffMs(5))
        assertEquals(60_000L, Outbox.backoffMs(6))
        assertEquals(60_000L, Outbox.backoffMs(40))
    }

    @Test
    fun `so reenvia sozinho quando a mensagem certamente nao chegou`() {
        assertTrue(Connectivity.isDefinitelyNotSent(java.net.UnknownHostException("x")))
        assertTrue(Connectivity.isDefinitelyNotSent(java.net.ConnectException("x")))
        // Timeout é ambíguo: o servidor pode ter recebido (e não deduplica)
        assertFalse(Connectivity.isDefinitelyNotSent(java.net.SocketTimeoutException("x")))
        assertFalse(Connectivity.isDefinitelyNotSent(java.io.IOException("x")))
    }
}
