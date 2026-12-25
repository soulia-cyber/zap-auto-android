package com.zappecas.auto

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Resultado da IA: a mensagem e os preços que ela recebeu da consulta (para conferência). */
data class RespostaIA(val texto: String, val precosPermitidos: Set<Double>, val consultas: List<String>)

/** IA grátis do Google (Gemini), com a ferramenta de consultar preço no fornecedor. */
class Gemini(private val cfg: Config) {
    private val base = "https://generativelanguage.googleapis.com/v1beta"
    private val json = "application/json".toMediaType()

    private fun chamar(metodo: String, url: String, corpo: JSONObject? = null): JSONObject {
        val b = Request.Builder().url(url).header("x-goog-api-key", cfg.chaveGemini)
        if (corpo != null) b.post(corpo.toString().toRequestBody(json)) else b.get()
        Fornecedor.http.newCall(b.build()).execute().use { r ->
            val txt = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }.getOrNull()
                throw ErroGemini(r.code, msg ?: "erro ${r.code}")
            }
            return JSONObject(txt)
        }
    }

    class ErroGemini(val codigo: Int, msg: String) : Exception(msg)

    /**
     * Lista os modelos grátis em ordem de preferência:
     * Flash mais novo primeiro, depois os Flash-Lite (limite diário maior), depois os de teste.
     */
    fun listarModelos(forcar: Boolean = false): List<String> {
        if (!forcar && cfg.listaModelos.isNotBlank() && System.currentTimeMillis() - cfg.listaModelosEm < 24 * 3600_000L)
            return cfg.listaModelos.split(",")
        val j = chamar("GET", "$base/models?pageSize=200")
        val arr = j.optJSONArray("models") ?: JSONArray()
        val todos = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { "generateContent" in (it.optJSONArray("supportedGenerationMethods")?.toString() ?: "") }
            .map { it.getString("name").removePrefix("models/") }
            .filter { "flash" in it && listOf("image", "tts", "live", "audio", "embedding", "thinking", "native").none { r -> r in it } }
        val versao = { n: String -> Regex("""(\d+(?:\.\d+)?)""").find(n)?.value?.toDoubleOrNull() ?: 0.0 }
        val porVersao = compareByDescending<String> { versao(it) }.thenBy { it.length }
        val teste = { n: String -> "exp" in n || "preview" in n }
        val flash = todos.filter { "lite" !in it && !teste(it) }.sortedWith(porVersao)
        val lite = todos.filter { "lite" in it && !teste(it) }.sortedWith(porVersao)
        val resto = todos.filter { teste(it) }.sortedWith(porVersao)
        val lista = (flash + lite + resto).distinct()
        if (lista.isEmpty()) throw Exception("Nenhum modelo grátis disponível para esta chave.")
        cfg.listaModelos = lista.joinToString(",")
        return lista
    }

    /** Quanto tempo esperar, lendo "Please retry in 2h20m11s" da mensagem de erro. */
    private fun tempoDeEspera(msg: String, padraoMs: Long): Long {
        val m = Regex("""retry in (?:(\d+)h)?(?:(\d+)m)?(?:([\d.]+)s)?""").find(msg) ?: return padraoMs
        val h = m.groupValues[1].toLongOrNull() ?: 0
        val min = m.groupValues[2].toLongOrNull() ?: 0
        val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
        val total = (h * 3600 + min * 60) * 1000 + (s * 1000).toLong()
        return if (total > 0) total else padraoMs
    }

    /** Modelo que respondeu por último (aparece no quadro Atividade). */
    var modeloUsado = ""
        private set

    /** Tenta os modelos em ordem; pula o que estiver no limite ou sobrecarregado. */
    private fun gerar(corpo: JSONObject): JSONObject {
        val ordem = (listOf(cfg.modelo).filter { it.isNotBlank() } + listarModelos()).distinct()
        var ultimoErro = ""
        for (modelo in ordem) {
            if (cfg.modeloBloqueado(modelo)) continue
            for (tentativa in 1..2) {
                try {
                    val r = chamar("POST", "$base/models/$modelo:generateContent", corpo)
                    modeloUsado = modelo
                    return r
                } catch (e: ErroGemini) {
                    ultimoErro = "$modelo: ${e.message?.take(120)}"
                    when (e.codigo) {
                        429 -> { cfg.bloquearModelo(modelo, tempoDeEspera(e.message ?: "", 3600_000L)); break }
                        500, 503 -> {
                            if (tentativa == 1) { Thread.sleep(3000); continue }
                            cfg.bloquearModelo(modelo, 2 * 60_000L); break
                        }
                        404, 400 -> {
                            if (e.codigo == 400 && "API key" !in (e.message ?: "")) throw e
                            if (e.codigo == 404) { cfg.bloquearModelo(modelo, 24 * 3600_000L); cfg.listaModelos = ""; break }
                            throw Exception("Chave do Gemini inválida. Confira nos ajustes.")
                        }
                        401, 403 -> throw Exception("Chave do Gemini recusada (${e.codigo}). Confira nos ajustes.")
                        else -> throw e
                    }
                }
            }
        }
        throw Exception("Todos os modelos grátis estão no limite ou lotados agora. Último: $ultimoErro")
    }

    private fun instrucoes(): String = """
Você atende clientes no WhatsApp${if (cfg.nomeLoja.isNotBlank()) " da loja ${cfg.nomeLoja}" else ""}, uma assistência técnica de celulares.
Jeito de falar: ${cfg.tom}. Português do Brasil, frases curtas, como uma pessoa de verdade no WhatsApp. No máximo 1 emoji. Nada de listas longas nem negrito.

Informações da loja (use só o que estiver aqui):
${cfg.infoLoja.ifBlank { "(nenhuma informação cadastrada)" }}

Regras:
- Quando o cliente perguntar preço ou orçamento de peça/conserto, use a ferramenta consultar_preco com peça + modelo (ex.: "tela a12", "bateria iphone 11", "conector de carga moto g8").
- Os preços que a ferramenta devolve já são o PREÇO FINAL para o cliente. Use EXATAMENTE esses valores. Nunca invente preço, desconto, prazo ou garantia.
- Escolha só as peças do modelo que o cliente pediu. Ignore modelos diferentes. Se houver versões (com aro/sem aro, nacional/original), mostre até 3 e pergunte qual prefere.
- Se não souber o modelo exato, pergunte qual é o modelo do aparelho.
- Nunca fale em fornecedor, site, código de peça ou preço de custo.
- Se nada servir ou estiver indisponível, diga que vai confirmar a disponibilidade e já retorna, e coloque [ATENDENTE] no fim.
- Se o cliente mandar áudio, foto ou vídeo, você não consegue ver nem ouvir: peça com gentileza que ele escreva (ou diga o modelo do aparelho).
- Se perguntarem se é robô, diga com honestidade que é a assistente virtual da loja e que uma pessoa pode continuar a conversa.
- Reclamação, pagamento, Pix, combinar retirada/entrega ou algo que você não sabe: responda com educação que vai chamar um atendente e coloque [ATENDENTE] no fim.
""".trim()

    private val ferramenta = JSONObject("""
{"functionDeclarations":[{"name":"consultar_preco","description":"Consulta peças de celular disponíveis e devolve o preço final para o cliente.","parameters":{"type":"OBJECT","properties":{"busca":{"type":"STRING","description":"peça + modelo, minúsculas, sem acento. Ex.: tela a12"}},"required":["busca"]}}]}
""")

    private fun parteTexto(t: String) = JSONObject().put("text", t)

    /** Monta a conversa e pede a resposta. [conversa] = histórico em ordem, true = cliente. */
    fun responder(conversa: List<Pair<Boolean, String>>): RespostaIA {
        if (cfg.chaveGemini.isBlank()) throw Exception("Falta a chave do Gemini nos ajustes.")
        val contents = JSONArray()
        // Junta mensagens seguidas do mesmo lado; a conversa precisa começar pelo cliente.
        var ultimoPapel = ""
        conversa.dropWhile { !it.first }.forEach { (cliente, texto) ->
            val papel = if (cliente) "user" else "model"
            if (papel == ultimoPapel) {
                contents.getJSONObject(contents.length() - 1).getJSONArray("parts").put(parteTexto(texto))
            } else {
                contents.put(JSONObject().put("role", papel).put("parts", JSONArray().put(parteTexto(texto))))
                ultimoPapel = papel
            }
        }
        if (contents.length() == 0) throw Exception("Sem mensagem do cliente.")

        val permitidos = mutableSetOf<Double>()
        val consultas = mutableListOf<String>()

        repeat(4) {
            val corpo = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(parteTexto(instrucoes()))))
                .put("contents", contents)
                .put("tools", JSONArray().put(ferramenta))
                .put("generationConfig", JSONObject().put("temperature", 0.6))
            val r = gerar(corpo)
            val conteudo = r.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                ?: throw Exception("A IA não respondeu (pode ter sido bloqueado pelo filtro).")
            val partes = conteudo.optJSONArray("parts") ?: JSONArray()

            val chamadas = (0 until partes.length()).mapNotNull { partes.getJSONObject(it).optJSONObject("functionCall") }
            if (chamadas.isEmpty()) {
                val texto = (0 until partes.length())
                    .mapNotNull { partes.getJSONObject(it).optString("text").takeIf { t -> t.isNotBlank() } }
                    .joinToString("").trim()
                return RespostaIA(texto, permitidos, consultas)
            }

            contents.put(conteudo) // devolve exatamente o que a IA mandou
            val respostas = JSONArray()
            chamadas.forEach { fc ->
                val busca = fc.optJSONObject("args")?.optString("busca").orEmpty()
                consultas += busca
                val resultado = consultarParaIA(busca, permitidos)
                respostas.put(JSONObject().put("functionResponse",
                    JSONObject().put("name", fc.optString("name", "consultar_preco")).put("response", resultado)))
            }
            contents.put(JSONObject().put("role", "user").put("parts", respostas))
        }
        throw Exception("A IA ficou consultando sem terminar.")
    }

    /** Busca no fornecedor e entrega para a IA só o preço final (nunca o de custo). */
    private fun consultarParaIA(busca: String, permitidos: MutableSet<Double>): JSONObject {
        return try {
            val itens = Fornecedor.buscar(busca)
            val disp = JSONArray()
            val indisp = JSONArray()
            itens.forEach { p ->
                if (p.disponivel && p.preco != null) {
                    val v = cfg.precoCliente(p.preco)
                    permitidos += v
                    disp.put(JSONObject().put("peca", p.nome).put("preco_final", reais(v)))
                } else indisp.put(p.nome)
            }
            JSONObject().put("disponiveis", disp).put("indisponiveis", indisp)
        } catch (e: Exception) {
            JSONObject().put("erro", "não foi possível consultar agora; diga que vai confirmar o preço e coloque [ATENDENTE]")
        }
    }
}
