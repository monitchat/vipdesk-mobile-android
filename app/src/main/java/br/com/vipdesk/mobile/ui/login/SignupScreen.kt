package br.com.vipdesk.mobile.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.vipdesk.mobile.R
import br.com.vipdesk.mobile.di.AppContainer
import br.com.vipdesk.mobile.ui.components.VdButton
import br.com.vipdesk.mobile.ui.components.VdButtonStyle
import br.com.vipdesk.mobile.ui.components.VdInput
import br.com.vipdesk.mobile.ui.components.VdPill
import br.com.vipdesk.mobile.ui.components.VdSectionLabel
import br.com.vipdesk.mobile.ui.theme.AppTheme
import kotlinx.coroutines.launch

/** Dados do cadastro self-service (POST auth/register). */
data class SignupForm(
    val companyName: String = "",
    val cnpj: String = "",
    val segment: String? = null,
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    val password: String = "",
    val acceptTerms: Boolean = false
)

object SignupValidation {
    private val EMAIL = Regex("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$", RegexOption.IGNORE_CASE)

    fun step1(f: SignupForm): Map<String, String> = buildMap {
        if (f.companyName.trim().length < 2) put("companyName", "Informe o nome da empresa")
        val doc = f.cnpj.filter { it.isDigit() }
        if (doc.isNotEmpty() && doc.length != 14 && doc.length != 11) put("cnpj", "CNPJ com 14 dígitos (ou CPF com 11)")
    }

    fun step2(f: SignupForm): Map<String, String> = buildMap {
        if (f.name.trim().length < 3) put("name", "Informe seu nome")
        if (!EMAIL.matches(f.email.trim())) put("email", "E-mail inválido")
        // O backend exige ao menos 11 caracteres; DDD + número = 10 ou 11 dígitos, mais o 55
        if (f.phone.filter { it.isDigit() }.length < 10) put("phone", "Informe o celular com DDD")
        if (!passwordOk(f.password)) put("password", "Mínimo de 8 caracteres, com letras e números")
    }

    fun passwordOk(p: String) = p.length >= 8 && p.any { it.isLetter() } && p.any { it.isDigit() }

    /** 27 99999-8888 → 5527999998888 (o backend guarda com DDI). */
    fun phoneWithDdi(raw: String): String {
        val d = raw.filter { it.isDigit() }
        return if (d.startsWith("55") && d.length >= 12) d else "55$d"
    }

    /** 27999998888 → (27) 99999-8888, para exibir. */
    fun formatPhone(raw: String): String {
        val d = raw.filter { it.isDigit() }.let { if (it.startsWith("55") && it.length >= 12) it.drop(2) else it }
        return when (d.length) {
            11 -> "(${d.take(2)}) ${d.substring(2, 7)}-${d.substring(7)}"
            10 -> "(${d.take(2)}) ${d.substring(2, 6)}-${d.substring(6)}"
            else -> raw.trim()
        }
    }

    /** Formata dígitos como 00.000.000/0000-00 (exibição; o valor guarda só os dígitos). */
    fun maskCnpj(raw: String): String {
        val d = raw.filter { it.isDigit() }.take(14)
        val sb = StringBuilder()
        d.forEachIndexed { i, ch ->
            when (i) { 2, 5 -> sb.append('.'); 8 -> sb.append('/'); 12 -> sb.append('-') }
            sb.append(ch)
        }
        return sb.toString()
    }
}

private val SEGMENTS = listOf("Varejo", "Saúde", "Educação", "Serviços", "Tecnologia", "Indústria", "Imobiliário", "Financeiro", "Outro")

/**
 * Cadastro self-service (tela 07) em 3 passos: empresa, seus dados e revisão.
 * Termina pedindo a confirmação do e-mail, como no web.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignupScreen(onBack: () -> Unit) {
    val c = AppTheme.colors
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var step by remember { mutableStateOf(1) }
    var form by remember { mutableStateOf(SignupForm()) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var general by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler { if (step > 1 && !done) step-- else onBack() }

    fun submit() {
        busy = true; general = null
        scope.launch {
            AppContainer.authRepository.register(
                name = form.name.trim(), email = form.email.trim(), phone = SignupValidation.phoneWithDdi(form.phone),
                password = form.password, companyName = form.companyName.trim(),
                cnpj = form.cnpj.filter { it.isDigit() }.ifEmpty { null }, segment = form.segment
            ).fold(
                onSuccess = { done = true },
                onFailure = { general = it.message }
            )
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().background(c.surface).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(R.drawable.logo_vipdesk), contentDescription = "VipDesk", modifier = Modifier.height(28.dp))
            Text("VipDesk", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))

        if (done) {
            Column(Modifier.fillMaxWidth().weight(1f).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(52.dp).background(c.primarySurface, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.MarkEmailRead, null, tint = c.primary, modifier = Modifier.size(26.dp))
                }
                Text("Confirme seu e-mail", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                Text(
                    "Criamos a conta da ${form.companyName.trim()}. Enviamos um link para ${form.email.trim()}: abra o e-mail e confirme para entrar. Seu teste grátis de 14 dias começa agora.",
                    fontSize = 13.sp, color = c.muted, lineHeight = 19.sp
                )
                Spacer(Modifier.weight(1f))
                VdButton("Ir para o login", onClick = onBack, modifier = Modifier.fillMaxWidth())
            }
            return@Column
        }

        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Stepper(step)
            Spacer(Modifier.height(4.dp))
            when (step) {
                1 -> {
                    Text("Sobre a empresa", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text("14 dias grátis, sem cartão. Você pode completar os dados depois.", fontSize = 13.sp, color = c.muted)
                    VdInput(label = "Nome da empresa", value = form.companyName, onValueChange = { form = form.copy(companyName = it); errors = errors - "companyName" },
                        placeholder = "Loja Vida Saudável", error = errors["companyName"],
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    VdInput(label = "CNPJ (opcional)", value = form.cnpj, onValueChange = { form = form.copy(cnpj = it.filter { ch -> ch.isDigit() }.take(14)); errors = errors - "cnpj" },
                        placeholder = "00.000.000/0000-00", error = errors["cnpj"],
                        visualTransformation = CnpjTransformation,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
                    VdSectionLabel("Segmento")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SEGMENTS.forEach { s -> VdPill(s, form.segment == s, { form = form.copy(segment = if (form.segment == s) null else s) }) }
                    }
                }
                2 -> {
                    Text("Seus dados", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text("Você será o administrador da conta.", fontSize = 13.sp, color = c.muted)
                    VdInput(label = "Seu nome", value = form.name, onValueChange = { form = form.copy(name = it); errors = errors - "name" },
                        placeholder = "Nome e sobrenome", error = errors["name"], keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    VdInput(label = "E-mail", value = form.email, onValueChange = { form = form.copy(email = it); errors = errors - "email" },
                        placeholder = "voce@empresa.com.br", error = errors["email"],
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
                    VdInput(label = "Celular com DDD", value = form.phone, onValueChange = { form = form.copy(phone = it); errors = errors - "phone" },
                        placeholder = "27 99999-8888", error = errors["phone"],
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next))
                    VdInput(label = "Senha", value = form.password, onValueChange = { form = form.copy(password = it); errors = errors - "password" },
                        placeholder = "Mínimo de 8 caracteres", error = errors["password"],
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        trailing = {
                            Icon(if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, "Mostrar senha",
                                tint = c.muted, modifier = Modifier.size(18.dp).clickable { showPassword = !showPassword })
                        })
                }
                else -> {
                    Text("Revise e crie a conta", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    ReviewRow("Empresa", form.companyName.trim())
                    if (form.cnpj.isNotBlank()) ReviewRow("CNPJ", SignupValidation.maskCnpj(form.cnpj))
                    form.segment?.let { ReviewRow("Segmento", it) }
                    ReviewRow("Administrador", form.name.trim())
                    ReviewRow("E-mail", form.email.trim())
                    ReviewRow("Celular", SignupValidation.formatPhone(form.phone))
                    Spacer(Modifier.height(4.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { form = form.copy(acceptTerms = !form.acceptTerms); errors = errors - "terms" },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier.size(20.dp).background(if (form.acceptTerms) c.primary else c.surface, RoundedCornerShape(5.dp))
                                .border(1.dp, if (form.acceptTerms) c.primary else c.placeholder, RoundedCornerShape(5.dp)),
                            contentAlignment = Alignment.Center
                        ) { if (form.acceptTerms) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                        Text("Li e aceito os termos de uso e a política de privacidade", fontSize = 13.sp, color = c.text, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(start = 30.dp)) {
                        Text("Termos de uso", fontSize = 12.sp, color = c.primary, modifier = Modifier.clickable { uri.openUri("https://app.vipdesk.chat/terms") })
                        Text("Privacidade", fontSize = 12.sp, color = c.primary, modifier = Modifier.clickable { uri.openUri("https://app.vipdesk.chat/privacy") })
                    }
                    errors["terms"]?.let { Text(it, fontSize = 12.sp, color = c.danger) }
                    general?.let { Text(it, fontSize = 13.sp, color = c.danger) }
                }
            }
        }

        // Rodapé fixo com a ação do passo
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VdButton(if (step == 1) "Cancelar" else "Voltar", onClick = { if (step == 1) onBack() else step-- },
                style = VdButtonStyle.Secondary, modifier = Modifier.weight(1f))
            if (busy) {
                Box(Modifier.weight(1f).height(46.dp).background(c.primary, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                }
            } else {
                VdButton(if (step == 3) "Criar conta" else "Continuar", modifier = Modifier.weight(1f), onClick = {
                    when (step) {
                        1 -> SignupValidation.step1(form).let { errors = it; if (it.isEmpty()) step = 2 }
                        2 -> SignupValidation.step2(form).let { errors = it; if (it.isEmpty()) step = 3 }
                        else -> if (!form.acceptTerms) errors = mapOf("terms" to "Aceite os termos para continuar") else submit()
                    }
                })
            }
        }
    }
}

@Composable
private fun Stepper(step: Int) {
    val c = AppTheme.colors
    val labels = listOf("Empresa", "Seus dados", "Revisão")
    Row(verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            val n = i + 1
            val active = n <= step
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(24.dp).background(if (active) c.primary else c.surface, CircleShape)
                        .border(1.dp, if (active) c.primary else c.border, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (n < step) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    else Text("$n", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else c.muted)
                }
                Text(label, fontSize = 10.sp, color = if (n == step) c.primary else c.muted, modifier = Modifier.padding(top = 4.dp))
            }
            if (n < labels.size) Box(Modifier.weight(1f).padding(horizontal = 6.dp).padding(bottom = 16.dp).height(2.dp).background(if (n < step) c.primary else c.divider))
        }
    }
}

@Composable
private fun ReviewRow(label: String, value: String) {
    val c = AppTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 13.sp, color = c.muted, modifier = Modifier.weight(0.4f))
        Text(value, fontSize = 13.sp, color = c.text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(0.6f))
    }
}


/** Máscara visual de CNPJ: o campo guarda só dígitos e o cursor acompanha. */
private object CnpjTransformation : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val digits = text.text
        val out = SignupValidation.maskCnpj(digits)
        // Um separador entra antes dos dígitos de índice 2, 5, 8 e 12
        val mapping = object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = (offset + listOf(2, 5, 8, 12).count { it < offset }).coerceAtMost(out.length)
            override fun transformedToOriginal(offset: Int): Int {
                var digitsSeen = 0
                for (i in 0 until offset.coerceAtMost(out.length)) if (out[i].isDigit()) digitsSeen++
                return digitsSeen.coerceAtMost(digits.length)
            }
        }
        return androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(out), mapping)
    }
}
