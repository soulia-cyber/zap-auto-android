package com.zappecas.auto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Recebe as mensagens novas, espera o cliente terminar de escrever,
 * pede a resposta à IA e responde pela notificação.
 */
object Atendente {
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendentes = ConcurrentHashMap<String, MutableList<String>>()
    private val acoes = ConcurrentHashMap<String, Notification.Action>()
    private val timers = ConcurrentHashMap<String, Job>()

    private val reMidia = Regex(
        "^\\s*(🎤|🎙|📷|📹|📄|🎥|👾|mensagem de voz|áudio|audio|foto|vídeo|video|figurinha|sticker|documento|gif)",
        RegexOption.IGNORE_CASE
    )

    fun receber(ctx: Context, contato: String, mensagens: List<String>, acao: Notification.Action) {
        val cfg = Config(ctx)
        if (!cfg.ligado) return
        acoes[contato] = acao
        pendentes.getOrPut(contato) { mutableListOf() }.addAll(mensagens)
        timers[contato]?.cancel()
        timers[contato] = escopo.launch {
            delay(cfg.esperaSegundos * 1000L) // espera o cliente terminar de escrever
            val lote = pendentes.remove(contato)?.toList().orEmpty()
            val a = acoes[contato]
            if (lote.isNotEmpty() && a != null) processar(ctx.applicationContext, contato, lote, a)
        }
    }

    private fun processar(ctx: Context, contato: String, lote: List<String>, acao: Notification.Action) {
        val cfg = Config(ctx)
        val hist = Historico(ctx)
        lote.forEach { hist.salvar(contato, true, it) }

        if (!cfg.ligado) { hist.log("$contato: atendimento foi desligado, não respondi"); return }
        if (cfg.pausado(contato)) { hist.log("$contato: está com você (IA pausada), não respondi"); return }
        if (!cfg.dentroDoHorario()) { hist.log("$contato: fora do horário configurado, não respondi"); return }
        hist.log("🤖 $contato: pedindo resposta à IA…")

        // Cliente pediu atendente: para a IA por 12h e avisa você.
        if (lote.any { it.contains("atendente", ignoreCase = true) }) {
            cfg.pausar(contato)
            enviar(ctx, contato, acao, "Certo! Já chamei um atendente, ele te responde em breve 😊", hist)
            alertar(ctx, "$contato pediu atendente", lote.last())
            return
        }

        try {
            val conversa = hist.ultimas(contato, 15).map { it.deCliente to textoParaIA(it.texto) }
            val ia = Gemini(cfg)
            val r = ia.responder(conversa)
            var texto = r.texto
            val precisaHumano = texto.contains("[ATENDENTE]")
            texto = texto.replace("[ATENDENTE]", "").trim()
            if (texto.isBlank()) throw Exception("resposta vazia")

            // Trava de segurança: só envia preço que veio da consulta.
            val errados = precosNoTexto(texto).filter { v -> r.precosPermitidos.none { Math.abs(it - v) < 0.01 } }
            if (errados.isNotEmpty()) {
                cfg.pausar(contato, 2)
                hist.log("NÃO enviado para $contato: preço ${errados.joinToString { reais(it) }} não confere. Texto: $texto")
                alertar(ctx, "Responda $contato você mesmo", "A IA citou um preço que não confere. Nada foi enviado.")
                return
            }

            enviar(ctx, contato, acao, texto, hist)
            hist.log("   (IA usada: ${ia.modeloUsado})")
            if (r.consultas.isNotEmpty()) hist.log("$contato: consultou ${r.consultas.joinToString()}")
            if (precisaHumano) {
                cfg.pausar(contato)
                alertar(ctx, "$contato precisa de você", lote.last())
            }
        } catch (e: Exception) {
            hist.log("Erro com $contato: ${e.message}")
            alertar(ctx, "Não consegui responder $contato", e.message ?: "erro")
        }
    }

    private fun textoParaIA(t: String): String =
        if (t.length < 40 && reMidia.containsMatchIn(t)) "[o cliente enviou mídia: \"$t\" — você não consegue ver nem ouvir]" else t

    fun precosNoTexto(texto: String): List<Double> =
        Regex("""R\$\s?([\d.]+(?:,\d{1,2})?)""").findAll(texto).mapNotNull {
            it.groupValues[1].replace(".", "").replace(",", ".").toDoubleOrNull()
        }.toList()

    private fun enviar(ctx: Context, contato: String, acao: Notification.Action, texto: String, hist: Historico) {
        val entradas = acao.remoteInputs ?: run { hist.log("$contato: botão Responder sem campo de texto"); return }
        val intent = Intent()
        val dados = Bundle()
        entradas.forEach { dados.putCharSequence(it.resultKey, texto) }
        RemoteInput.addResultsToIntent(entradas, intent, dados)
        try {
            acao.actionIntent.send(ctx, 0, intent)
            hist.salvar(contato, false, texto)
            hist.log("✅ Respondido $contato")
        } catch (e: PendingIntent.CanceledException) {
            hist.log("Não deu para responder $contato (notificação expirou)")
        }
    }

    fun alertar(ctx: Context, titulo: String, texto: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("alertas", "Alertas do atendimento", NotificationManager.IMPORTANCE_HIGH))
        val abrir = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(ctx, "alertas")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(Notification.BigTextStyle().bigText(texto))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify((System.currentTimeMillis() % 100000).toInt(), n) }
    }
}
