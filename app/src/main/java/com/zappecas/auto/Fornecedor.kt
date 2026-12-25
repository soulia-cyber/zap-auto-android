package com.zappecas.auto

import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class Peca(val nome: String, val preco: Double?, val disponivel: Boolean)

/** Consulta os preços no site da Nova Peças. */
object Fornecedor {
    private const val BASE = "https://novapecascell.com.br/pesquisa?busca="
    private const val CACHE_MS = 6 * 3600_000L

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, Pair<Long, List<Peca>>>()

    fun buscar(termo: String): List<Peca> {
        val chave = termo.trim().lowercase()
        cache[chave]?.let { (t, itens) -> if (System.currentTimeMillis() - t < CACHE_MS) return itens }

        val req = Request.Builder()
            .url(BASE + URLEncoder.encode(chave, "UTF-8"))
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) ZapPecasAuto")
            .build()
        val html = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("fornecedor respondeu ${r.code}")
            r.body?.string() ?: ""
        }
        val itens = extrair(html).take(15)
        cache[chave] = System.currentTimeMillis() to itens
        return itens
    }

    private val reBloco = Regex("""<div class=["']prod col-""")
    private val reNome = Regex("""<div class=["']nome[^"']*["']>\s*<a href=["'][^"']+["'][^>]*>([\s\S]*?)</a>""")
    private val rePreco = Regex("""class=["']precoCor["']>([^<]+)<""")
    private val reValor = Regex("""([\d.]+,\d{2})""")
    private val reComentario = Regex("""<!--[\s\S]*?-->""")

    fun extrair(html: String): List<Peca> =
        html.split(reBloco).drop(1).mapNotNull { b ->
            val nomeBruto = reNome.find(b)?.groupValues?.get(1) ?: return@mapNotNull null
            val nome = nomeBruto.replace(Regex("<[^>]*>"), "")
                .replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
                .replace(Regex("^\\d+\\s*-\\s*"), "")
            val preco = rePreco.find(b)?.groupValues?.get(1)
                ?.let { reValor.find(it)?.groupValues?.get(1) }
                ?.replace(".", "")?.replace(",", ".")?.toDoubleOrNull()
            val indisp = b.replace(reComentario, "").contains("Indispon", ignoreCase = true)
            Peca(nome, preco, preco != null && !indisp)
        }
}
