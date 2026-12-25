package com.zappecas.auto

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Verde = Color(0xFF0F7A4A)

class MainActivity : ComponentActivity() {
    private val atualizar = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Verde)) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFFF3F5F4)) { Tela(atualizar.intValue) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        atualizar.intValue++
        // Religa a leitura de notificações (o Android às vezes desliga depois de instalar ou atualizar).
        if (temAcessoNotificacoes()) runCatching {
            android.service.notification.NotificationListenerService.requestRebind(
                android.content.ComponentName(this, ZapListener::class.java)
            )
        }
    }

    private fun temAcessoNotificacoes() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun semEconomiaBateria() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    @Composable
    private fun Tela(tick: Int) {
        val cfg = remember { Config(this) }
        val hist = remember { Historico(this) }
        val escopo = rememberCoroutineScope()

        var ligado by remember { mutableStateOf(cfg.ligado) }
        var chave by remember { mutableStateOf(cfg.chaveGemini) }
        var mult by remember { mutableStateOf(cfg.multiplicador.toString().removeSuffix(".0")) }
        var fixo by remember { mutableStateOf(cfg.somar.toString().removeSuffix(".0")) }
        var arred by remember { mutableStateOf(cfg.arredondar) }
        var loja by remember { mutableStateOf(cfg.nomeLoja) }
        var info by remember { mutableStateOf(cfg.infoLoja) }
        var tom by remember { mutableStateOf(cfg.tom) }
        var grupos by remember { mutableStateOf(cfg.responderGrupos) }
        var soHorario by remember { mutableStateOf(cfg.soNoHorario) }
        var hIni by remember { mutableStateOf(cfg.horaInicio.toString()) }
        var hFim by remember { mutableStateOf(cfg.horaFim.toString()) }
        var espera by remember { mutableStateOf(cfg.esperaSegundos.toString()) }
        var ignorados by remember { mutableStateOf(cfg.ignorados) }
        var salvo by remember { mutableStateOf("") }

        var teste by remember { mutableStateOf("quanto fica a tela do oppo a12?") }
        var resultadoTeste by remember { mutableStateOf("") }
        var testando by remember { mutableStateOf(false) }

        val acesso = remember(tick) { temAcessoNotificacoes() }
        val bateria = remember(tick) { semEconomiaBateria() }
        var recarregar by remember { mutableIntStateOf(0) }
        val pausados = remember(tick, recarregar) { cfg.pausados() }
        val logs = remember(tick, recarregar) { hist.logs(25) }
        val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

        fun salvar() {
            cfg.chaveGemini = chave
            cfg.multiplicador = mult.replace(",", ".").toDoubleOrNull() ?: 2.0
            cfg.somar = fixo.replace(",", ".").toDoubleOrNull() ?: 0.0
            cfg.arredondar = arred
            cfg.nomeLoja = loja; cfg.infoLoja = info; cfg.tom = tom
            cfg.responderGrupos = grupos; cfg.soNoHorario = soHorario
            cfg.horaInicio = hIni.toIntOrNull() ?: 18; cfg.horaFim = hFim.toIntOrNull() ?: 8
            cfg.esperaSegundos = espera.toIntOrNull() ?: 20
            cfg.ignorados = ignorados
            salvo = "Salvo ✔"
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).systemBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Zap Peças Auto", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Verde)

            // ---------- Liga / desliga ----------
            Cartao {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (ligado) "Respondendo sozinho" else "Desligado", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (ligado) "A IA responde quem te chamar no WhatsApp." else "Ninguém recebe resposta automática.",
                            fontSize = 16.sp
                        )
                    }
                    Switch(checked = ligado, onCheckedChange = {
                        salvar(); ligado = it; cfg.ligado = it
                    })
                }
                if (ligado && !acesso) Text("⚠ Falta a permissão de notificações (abaixo).", color = Color(0xFFB54708))
                if (ligado && chave.isBlank()) Text("⚠ Falta a chave do Gemini (abaixo).", color = Color(0xFFB54708))
            }

            // ---------- Permissões ----------
            Cartao {
                Titulo("1. Permissões")
                Passo(acesso, "Acesso às notificações", "Dar permissão") {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                if (!acesso) Text(
                    "Se aparecer \"configuração restrita\": abra Configurações → Apps → Zap Peças Auto → ⋮ (canto de cima) → Permitir configurações restritas. Depois volte e toque em Dar permissão.",
                    fontSize = 15.sp
                )
                Passo(bateria, "Funcionar com a tela desligada", "Liberar") {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }
            }

            // ---------- IA ----------
            Cartao {
                Titulo("2. Inteligência artificial (grátis)")
                Text("Crie a chave grátis no Google AI Studio e cole aqui.", fontSize = 16.sp)
                OutlinedButton(onClick = {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                }) { Text("Abrir Google AI Studio") }
                Campo("Chave do Gemini", chave) { chave = it }
                Text("Se um modelo grátis atingir o limite do dia, o app passa sozinho para outro.", fontSize = 14.sp, color = Color.Gray)
            }

            // ---------- Margem ----------
            Cartao {
                Titulo("3. Margem")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { Campo("Multiplicar por", mult, KeyboardType.Decimal) { mult = it } }
                    Box(Modifier.weight(1f)) { Campo("Somar R$", fixo, KeyboardType.Decimal) { fixo = it } }
                }
                Linha("Arredondar para cima (termina em 0)", arred) { arred = it }
                val m = mult.replace(",", ".").toDoubleOrNull() ?: 2.0
                val f = fixo.replace(",", ".").toDoubleOrNull() ?: 0.0
                var ex = 80 * m + f
                if (arred) ex = Math.ceil(ex / 10) * 10
                Text("Exemplo: peça de R$ 80,00 → cliente paga ${reais(ex)}", fontSize = 16.sp)
            }

            // ---------- Loja ----------
            Cartao {
                Titulo("4. Sua loja")
                Campo("Nome da loja", loja) { loja = it }
                Campo("Informações (garantia, horário, endereço, pagamento)", info, linhas = 5) { info = it }
                Campo("Jeito de falar", tom) { tom = it }
            }

            // ---------- Regras ----------
            Cartao {
                Titulo("5. Regras")
                Linha("Responder grupos", grupos) { grupos = it }
                Linha("Responder só em um horário", soHorario) { soHorario = it }
                if (soHorario) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { Campo("Das (hora)", hIni, KeyboardType.Number) { hIni = it } }
                    Box(Modifier.weight(1f)) { Campo("Até (hora)", hFim, KeyboardType.Number) { hFim = it } }
                }
                Campo("Esperar o cliente terminar (segundos)", espera, KeyboardType.Number) { espera = it }
                Campo("Nunca responder (um nome por linha, igual ao WhatsApp)", ignorados, linhas = 4) { ignorados = it }
                Text("Se o cliente escrever ATENDENTE, a IA para de responder ele por 12 horas e te avisa.", fontSize = 15.sp)
            }

            Button(onClick = { salvar() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Salvar", fontSize = 18.sp)
            }
            if (salvo.isNotEmpty()) Text(salvo, color = Verde)

            // ---------- Teste ----------
            Cartao {
                Titulo("Testar (não envia nada)")
                Campo("Mensagem de cliente", teste, linhas = 2) { teste = it }
                Button(enabled = !testando, onClick = {
                    salvar(); testando = true; resultadoTeste = "Pensando…"
                    escopo.launch {
                        resultadoTeste = withContext(Dispatchers.IO) {
                            try {
                                val ia = Gemini(cfg)
                                val r = ia.responder(listOf(true to teste))
                                val extra = (if (r.consultas.isNotEmpty()) "\n\n(consultou: ${r.consultas.joinToString()})" else "") +
                                    "\n(IA usada: ${ia.modeloUsado})"
                                r.texto + extra
                            } catch (e: Exception) { "Erro: ${e.message}" }
                        }
                        testando = false
                    }
                }) { Text("Testar resposta") }
                if (resultadoTeste.isNotEmpty()) Text(resultadoTeste, fontSize = 17.sp)
            }

            // ---------- Pausados ----------
            if (pausados.isNotEmpty()) Cartao {
                Titulo("Atendimento com você (IA pausada)")
                pausados.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c, Modifier.weight(1f), fontSize = 17.sp)
                        TextButton(onClick = { cfg.despausar(c); recarregar++ }) { Text("Devolver para a IA") }
                    }
                }
            }

            // ---------- Atividade ----------
            Cartao {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Titulo("Atividade", Modifier.weight(1f))
                    TextButton(onClick = { recarregar++ }) { Text("Atualizar") }
                }
                if (logs.isEmpty()) Text("Nada ainda.", color = Color.Gray)
                logs.forEach { (t, txt) -> Text("${fmt.format(Date(t))} · $txt", fontSize = 15.sp) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    @Composable
    private fun Cartao(conteudo: @Composable ColumnScope.() -> Unit) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = conteudo) }
    }

    @Composable
    private fun Titulo(t: String, modifier: Modifier = Modifier) =
        Text(t, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = modifier)

    @Composable
    private fun Campo(
        rotulo: String, valor: String, teclado: KeyboardType = KeyboardType.Text, linhas: Int = 1, mudou: (String) -> Unit
    ) = OutlinedTextField(
        value = valor, onValueChange = mudou, label = { Text(rotulo) },
        singleLine = linhas == 1, minLines = linhas,
        keyboardOptions = KeyboardOptions(keyboardType = teclado),
        textStyle = LocalTextStyle.current.copy(fontSize = 17.sp),
        modifier = Modifier.fillMaxWidth()
    )

    @Composable
    private fun Linha(t: String, marcado: Boolean, mudou: (Boolean) -> Unit) =
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t, Modifier.weight(1f), fontSize = 17.sp)
            Switch(checked = marcado, onCheckedChange = mudou)
        }

    @Composable
    private fun Passo(ok: Boolean, nome: String, botao: String, acao: () -> Unit) =
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (ok) "✅ " else "❌ ") + nome, Modifier.weight(1f), fontSize = 17.sp)
            if (!ok) Button(onClick = acao) { Text(botao) }
        }
}
