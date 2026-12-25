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
    /** Texto da última mensagem já tratada, por contato (evita responder duas vezes). */
    private val vistos = ConcurrentHashMap<String, String>()
    private var ultimoLog = ""

    /** Registra no quadro Atividade, sem repetir a mesma linha seguida. */
    private fun diag(txt: String) {
        if (txt == ultimoLog) return
        ultimoLog = txt
        Historico(this).log(txt)
    }

    override fun onListenerConnected() {
        diag("✅ Serviço conectado: lendo notificações do WhatsApp")
    }

    override fun onListenerDisconnected() {
        diag("⚠ Serviço desconectado pelo Android. Abra o app para religar.")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in pacotes) return
        try {
            tratar(sbn)
        } catch (e: Exception) {
            diag("Erro ao ler notificação: ${e.message}")
        }
    }

    private fun tratar(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val cfg = Config(this)
        val extras = n.extras
        val titulo = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "?"

        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return // resumo "3 conversas": ignora calado
        if (!cfg.ligado) { diag("Chegou mensagem de $titulo, mas o atendimento está DESLIGADO"); return }

        val estilo = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val grupo = estilo?.isGroupConversation == true ||
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        val contato = (estilo?.conversationTitle?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: titulo)
            .replace(Regex("\\s*\\(\\d+ (mensagens|messages|mensagem|message)\\)$"), "").trim()

        val nomesIgnorar = setOf("?", "whatsapp", "whatsapp business", "você", "voce", "you", "eu", "me")
        if (contato.isEmpty() || contato.lowercase() in nomesIgnorar) {
            diag("Notificação do WhatsApp sem nome de contato (\"$titulo\"): ignorada")
            return
        }
        if (grupo && !cfg.responderGrupos) { diag("$contato é grupo: ignorado (grupos desligados)"); return }
        if (contato.lowercase() in cfg.listaIgnorados()) { diag("$contato está na lista de nunca responder"); return }

        val acao = acaoResponder(n)
        if (acao == null) {
            diag("$contato: a notificação não tem botão Responder. Ative as notificações de conversa no WhatsApp.")
            return
        }

        // Mensagens do cliente nesta notificação (as suas próprias são ignoradas).
        val doCliente: List<String> = if (estilo != null && estilo.messages.isNotEmpty()) {
            val ultima = estilo.messages.last()
            if (ehMinha(ultima, estilo)) { diag("$contato: última mensagem é sua, não respondo"); return }
            estilo.messages.takeLastWhile { !ehMinha(it, estilo) }
                .mapNotNull { it.text?.toString()?.takeIf { t -> t.isNotBlank() } }
        } else {
            listOfNotNull(extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() })
        }
        if (doCliente.isEmpty()) { diag("$contato: notificação sem texto"); return }

        // Pega só o que ainda não foi tratado.
        val ja = vistos[contato]
        val idx = if (ja == null) -1 else doCliente.lastIndexOf(ja)
        val novas = if (idx >= 0) doCliente.drop(idx + 1) else doCliente.takeLast(3)
        if (novas.isEmpty()) return // mesma notificação atualizada, nada novo

        vistos[contato] = doCliente.last()
        diag("📩 $contato: \"${novas.last().take(40)}\" — respondo em ${cfg.esperaSegundos}s")
        Atendente.receber(this, contato, novas, acao)
    }

    /** No MessagingStyle, mensagem sem remetente (ou com o seu nome) é sua. */
    private fun ehMinha(m: NotificationCompat.MessagingStyle.Message, estilo: NotificationCompat.MessagingStyle): Boolean {
        // Se nenhuma mensagem tem remetente, o WhatsApp não informou: todas são do cliente.
        if (estilo.messages.all { it.person == null }) return false
        val nome = m.person?.name?.toString() ?: return true
        val eu = estilo.user.name?.toString()
        return nome == eu || nome == "Você" || nome == "You"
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
