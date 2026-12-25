package com.zappecas.auto

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Lê as notificações do WhatsApp (só leitura) e entrega as mensagens novas ao Atendente.
 * Não toca na tela nem abre o WhatsApp: a resposta sai pelo botão "Responder" da notificação.
 */
class ZapListener : NotificationListenerService() {

    private val pacotes = setOf("com.whatsapp", "com.whatsapp.w4b")
    /** Horário da última mensagem já tratada, por contato (evita responder duas vezes). */
    private val vistos = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in pacotes) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val cfg = Config(this)
        if (!cfg.ligado) return

        val acao = acaoResponder(n) ?: return
        val estilo = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val extras = n.extras
        val grupo = estilo?.isGroupConversation == true ||
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        if (grupo && !cfg.responderGrupos) return

        val contato = (estilo?.conversationTitle?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: return).replace(Regex("\\s*\\(\\d+ (mensagens|messages)\\)$"), "").trim()
        if (contato.isEmpty() || contato.lowercase() in cfg.listaIgnorados()) return
        if (contato.equals("WhatsApp", true) || contato.equals("WhatsApp Business", true)) return

        val ultimo = vistos[contato] ?: (System.currentTimeMillis() - 10 * 60_000L)
        val novas: List<Pair<Long, String>> = if (estilo != null) {
            estilo.messages
                .filter { it.person != null && it.person?.name?.toString() != "Você" && it.person?.name?.toString() != "You" }
                .filter { it.timestamp > ultimo }
                .mapNotNull { m -> m.text?.toString()?.takeIf { it.isNotBlank() }?.let { m.timestamp to it } }
        } else {
            val t = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            if (t.isNullOrBlank() || sbn.postTime <= ultimo) emptyList() else listOf(sbn.postTime to t)
        }
        // Se a última mensagem da conversa é sua, não responde (você já está atendendo).
        val ultimaEhMinha = estilo?.messages?.lastOrNull()?.person == null && estilo != null
        if (novas.isEmpty() || ultimaEhMinha) return

        vistos[contato] = novas.maxOf { it.first }
        Atendente.receber(this, contato, novas.map { it.second }, acao)
    }

    /** Acha o botão "Responder" (com campo de texto) da notificação. */
    private fun acaoResponder(n: Notification): Notification.Action? {
        val todas = (n.actions?.toList().orEmpty()) + Notification.WearableExtender(n).actions
        return todas.firstOrNull { a ->
            !a.remoteInputs.isNullOrEmpty() &&
                ((android.os.Build.VERSION.SDK_INT >= 28 && a.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY) ||
                    a.title?.toString()?.let { t -> t.contains("respond", true) || t.contains("reply", true) } == true)
        } ?: todas.firstOrNull { !it.remoteInputs.isNullOrEmpty() }
    }
}
