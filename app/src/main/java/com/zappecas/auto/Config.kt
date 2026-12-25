package com.zappecas.auto

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

/** Todas as configurações do app, salvas no próprio celular. */
class Config(context: Context) {
    private val p: SharedPreferences =
        context.applicationContext.getSharedPreferences("config", Context.MODE_PRIVATE)

    var ligado: Boolean
        get() = p.getBoolean("ligado", false)
        set(v) = p.edit().putBoolean("ligado", v).apply()

    var chaveGemini: String
        get() = p.getString("chave", "") ?: ""
        set(v) = p.edit().putString("chave", v.trim()).apply()

    /** Vazio = o app escolhe sozinho o modelo Flash mais novo. */
    var modelo: String
        get() = p.getString("modelo", "") ?: ""
        set(v) = p.edit().putString("modelo", v.trim()).apply()

    var multiplicador: Double
        get() = p.getFloat("mult", 2f).toDouble()
        set(v) = p.edit().putFloat("mult", v.toFloat()).apply()

    var somar: Double
        get() = p.getFloat("fixo", 50f).toDouble()
        set(v) = p.edit().putFloat("fixo", v.toFloat()).apply()

    var arredondar: Boolean
        get() = p.getBoolean("arred", false)
        set(v) = p.edit().putBoolean("arred", v).apply()

    var nomeLoja: String
        get() = p.getString("loja", "") ?: ""
        set(v) = p.edit().putString("loja", v.trim()).apply()

    var infoLoja: String
        get() = p.getString("info", "") ?: ""
        set(v) = p.edit().putString("info", v.trim()).apply()

    var tom: String
        get() = p.getString("tom", "simpático, direto e educado") ?: ""
        set(v) = p.edit().putString("tom", v.trim()).apply()

    var responderGrupos: Boolean
        get() = p.getBoolean("grupos", false)
        set(v) = p.edit().putBoolean("grupos", v).apply()

    var soNoHorario: Boolean
        get() = p.getBoolean("soHorario", false)
        set(v) = p.edit().putBoolean("soHorario", v).apply()

    var horaInicio: Int
        get() = p.getInt("hIni", 18)
        set(v) = p.edit().putInt("hIni", v.coerceIn(0, 23)).apply()

    var horaFim: Int
        get() = p.getInt("hFim", 8)
        set(v) = p.edit().putInt("hFim", v.coerceIn(0, 23)).apply()

    var esperaSegundos: Int
        get() = p.getInt("espera", 20)
        set(v) = p.edit().putInt("espera", v.coerceIn(5, 300)).apply()

    /** Um contato por linha, exatamente como aparece no WhatsApp. */
    var ignorados: String
        get() = p.getString("ignorados", "") ?: ""
        set(v) = p.edit().putString("ignorados", v).apply()

    fun listaIgnorados(): Set<String> =
        ignorados.lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    /** Dentro do horário em que a IA deve responder? */
    fun dentroDoHorario(agora: Calendar = Calendar.getInstance()): Boolean {
        if (!soNoHorario) return true
        val h = agora.get(Calendar.HOUR_OF_DAY)
        return if (horaInicio <= horaFim) h in horaInicio until horaFim
        else h >= horaInicio || h < horaFim // passa da meia-noite, ex.: 18h às 8h
    }

    // ---- Contatos pausados (pediram atendente) ----
    fun pausar(contato: String, horas: Int = 12) {
        p.edit().putLong("pausa:" + contato.lowercase(), System.currentTimeMillis() + horas * 3600_000L).apply()
    }
    fun despausar(contato: String) = p.edit().remove("pausa:" + contato.lowercase()).apply()
    fun pausado(contato: String): Boolean =
        p.getLong("pausa:" + contato.lowercase(), 0L) > System.currentTimeMillis()
    fun pausados(): List<String> = p.all.keys
        .filter { it.startsWith("pausa:") && (p.getLong(it, 0L) > System.currentTimeMillis()) }
        .map { it.removePrefix("pausa:") }

    // ---- Modelos da IA (troca automática quando um atinge o limite grátis) ----
    var listaModelos: String
        get() = p.getString("listaModelos", "") ?: ""
        set(v) = p.edit().putString("listaModelos", v).putLong("listaModelosEm", System.currentTimeMillis()).apply()
    val listaModelosEm: Long get() = p.getLong("listaModelosEm", 0L)

    fun bloquearModelo(modelo: String, ms: Long) =
        p.edit().putLong("bloq:$modelo", System.currentTimeMillis() + ms).apply()
    fun modeloBloqueado(modelo: String): Boolean = p.getLong("bloq:$modelo", 0L) > System.currentTimeMillis()

    // ---- Preço ----
    fun precoCliente(fornecedor: Double): Double {
        var v = fornecedor * multiplicador + somar
        if (arredondar) v = Math.ceil(v / 10.0) * 10.0
        return Math.round(v * 100.0) / 100.0
    }
}

fun reais(v: Double): String =
    java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR")).format(v).replace('\u00a0', ' ')
