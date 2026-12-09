package br.com.vipdesk.mobile.ui

import br.com.vipdesk.mobile.ui.login.SignupForm
import br.com.vipdesk.mobile.ui.login.SignupValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignupValidationTest {
    @Test
    fun `mascara de cnpj e telefone`() {
        assertEquals("12.345.678/0001-95", SignupValidation.maskCnpj("12345678000195"))
        assertEquals("12.345", SignupValidation.maskCnpj("12345"))
        assertEquals("5527999998888", SignupValidation.phoneWithDdi("(27) 99999-8888"))
        assertEquals("5527999998888", SignupValidation.phoneWithDdi("5527999998888"))
        assertEquals("(27) 99999-8888", SignupValidation.formatPhone("27999998888"))
    }

    @Test
    fun `validacao dos passos`() {
        assertTrue(SignupValidation.step1(SignupForm(companyName = "A")).containsKey("companyName"))
        assertTrue(SignupValidation.step1(SignupForm(companyName = "Padaria", cnpj = "123")).containsKey("cnpj"))
        assertTrue(SignupValidation.step1(SignupForm(companyName = "Padaria", cnpj = "12345678000195")).isEmpty())
        val ok = SignupForm(name = "Ana Souza", email = "ana@example.com", phone = "27999998888", password = "Teste1234")
        assertTrue(SignupValidation.step2(ok).isEmpty())
        assertTrue(SignupValidation.step2(ok.copy(password = "abcdefgh")).containsKey("password"))
        assertTrue(SignupValidation.step2(ok.copy(email = "ana@")).containsKey("email"))
        assertFalse(SignupValidation.passwordOk("1234567"))
    }
}
