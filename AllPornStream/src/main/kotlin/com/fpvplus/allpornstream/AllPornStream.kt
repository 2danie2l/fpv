package com.fpvplus.allpornstream

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/*
 * All Porn Stream+  (allpornstream.com) — v2
 *
 * POR QUE FICOU MAIS RÁPIDO
 *  - O site é feito em Next.js. Em vez de baixar a página HTML inteira (~1,4 MB), o plugin pede a versão
 *    "RSC" da mesma página (cabeçalho "RSC: 1"), que traz os mesmos dados em ~600 KB.
 *  - Na página do vídeo, os dados do vídeo e os players ficam logo no começo. O plugin lê só até
 *    pegar o vídeo + os primeiros relacionados e PARA de baixar (~250 KB em vez de 1,4 MB).
 *  - Os players (Doodstream, Mixdrop, Streamtape, Lulustream...) já vão prontos do load() para o
 *    loadLinks(): apertar "play" não baixa a página de novo, e todos os players são testados ao mesmo tempo.
 *  - O link HLS (b-cdn.net) que o site mostra responde "403 Forbidden" fora do player do site,
 *    então ele NÃO é mais oferecido (antes ele aparecia primeiro e falhava).
 *  - O site às vezes devolve erro 522 (Cloudflare): cada pedido tenta 2 vezes.
 */
class AllPornStream : MainAPI() {
    override var mainUrl        = "https://allpornstream.com"
    override var name           = "All Porn Stream+"
    override val hasMainPage    = true
    override var lang           = "en"
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.NSFW)

    // ================================================================ MEUS ESTÚDIOS (edite aqui)
    // Endereço do estúdio no site (allpornstream.com/producers/<endereço>) e o nome que aparece.
    // Os primeiros [qtdNaInicio] da lista ganham uma seção própria na página inicial.
    // A seção "Meus estúdios" junta os vídeos mais novos desses mesmos estúdios.
    // Na busca, digite "meus" para ver todos os estúdios da lista juntos (mais devagar: um pedido por estúdio).
    private val meusEstudios = listOf(
        "perv-mom"                  to "PervMom",
        "family-therapy-xxx"        to "FamilyTherapyXXX",
        "dad-crush"                 to "Dad Crush",
        "sis-loves-me"              to "Sis Loves Me",
        "moms-teach-sex"            to "MomsTeachSex",
        "step-siblings-caught"      to "StepSiblingsCaught",
        "my-pervy-family"           to "MyPervyFamily",
        "bratty-sis"                to "BrattySis",
        "mom-comes-first"           to "MomComesFirst",
        "bratty-milf"               to "BrattyMILF",
        "mom-wants-creampie"        to "MomWantsCreampie",
        "mom-wants-to-breed"        to "MomWantsToBreed",
        "family-strokes"            to "FamilyStrokes",
        "my-family-pies"            to "MyFamilyPies",
        "family-xxx"                to "FamilyXXX",
        "my-friends-hot-mom"        to "My Friend's Hot Mom",
        "cum-swapping-sis"          to "CumSwappingSis",
        "family-strokes-the-series" to "Family Strokes: The Series",
        "family-swap"               to "FamilySwap",
        "moms-family-secrets"       to "MomsFamilySecrets",
        "moms-boy-toy"              to "MomsBoyToy",
    )
    private val qtdNaInicio = 8

    private fun caminhoEstudio(slug: String) = "/posts?studio=$slug&sort=date"
    private val marcaMeus = "meus-estudios"

    // ================================================================ PÁGINA INICIAL
    // Cada linha vira uma seção no Kototoro. Parâmetros que o site aceita em /posts:
    //   sort     = date (recentes) | views (mais vistos) | rating (mais curtidos) | vazio (relevância)
    //   date     = day | week | month | year
    //   duration = under_5m | 5_20m | 20_45m | over_45m
    //   category = slug da categoria (ex.: big-tits)   actor = slug da atriz   studio = slug do estúdio
    override val mainPage = mainPageOf(
        *(listOf(marcaMeus to "Meus estúdios (novos)") +
            meusEstudios.take(qtdNaInicio).map { (slug, nome) -> caminhoEstudio(slug) to nome } +
            listOf(
                "/posts?sort=date"            to "Novos (site todo)",
                "/posts?sort=views&date=week" to "Mais vistos da semana (site todo)",
            )).toTypedArray()
    )

    // Quantos vídeos relacionados mostrar na tela do vídeo (mais = carrega um pouco mais devagar)
    private val qtdRelacionados = 12

    // ================================================================ rede

    private val mapper = ObjectMapper()
    private val limiteRequisicoes = Semaphore(3)   // no máximo 3 pedidos ao mesmo tempo (o site não aguenta mais)
    private val marcaCard = "\"data-thumb-id\":\""
    private val maxPaginas = 100                   // o site não passa da página 100

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun absoluta(caminho: String): String =
        if (caminho.startsWith("http")) caminho else mainUrl + (if (caminho.startsWith("/")) "" else "/") + caminho

    private fun comPagina(caminho: String, page: Int): String =
        if (page <= 1) caminho else caminho + (if ('?' in caminho) "&" else "?") + "page=$page"

    /**
     * Baixa a versão RSC (formato interno do Next.js) de uma página do site.
     * [parar] é chamado a cada pedaço recebido; quando devolve true, o resto da página não é baixado.
     * Se o RSC falhar 2 vezes, tenta a página HTML normal e extrai dela o mesmo conteúdo.
     */
    private suspend fun baixa(caminho: String, parar: ((StringBuilder) -> Boolean)? = null): String {
        val url = absoluta(caminho)
        val rsc = url + (if ('?' in url) "&" else "?") + "_rsc=kototoro"
        var erro: Exception? = null
        for (tentativa in 1..2) {
            try {
                val t = limiteRequisicoes.withPermit {
                    leCorpo(rsc, mapOf("RSC" to "1"), parar, exigeRsc = true)
                }
                if (t != null) return t
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                erro = e
            }
            delay(700)
        }
        // Plano B: HTML normal (mais pesado), reconstruindo o mesmo conteúdo a partir dele
        try {
            val html = limiteRequisicoes.withPermit { leCorpo(url, emptyMap(), null, exigeRsc = false) }
            if (html != null) return rscDoHtml(html)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            erro = e
        }
        throw ErrorLoadingException("O site não respondeu (${erro?.message ?: "erro 522"}). Tente de novo.")
    }

    private suspend fun leCorpo(
        url: String,
        headers: Map<String, String>,
        parar: ((StringBuilder) -> Boolean)?,
        exigeRsc: Boolean
    ): String? {
        val resp = app.get(url, headers = headers, referer = "$mainUrl/", timeout = 30L)
        val corpo = resp.okhttpResponse.body
        try {
            val tipo = resp.headers["content-type"].orEmpty()
            if (!resp.isSuccessful) return null
            if (exigeRsc && !tipo.contains("x-component")) return null   // ex.: página de erro 522
            val entrada = corpo?.byteStream() ?: return null
            return withContext(Dispatchers.IO) {
                val sb = StringBuilder(512 * 1024)
                val buf = CharArray(32 * 1024)
                entrada.reader(Charsets.UTF_8).use { r ->
                    while (true) {
                        val n = r.read(buf)
                        if (n < 0) break
                        sb.append(buf, 0, n)
                        if (parar != null && parar(sb)) break
                    }
                }
                sb.toString()
            }
        } finally {
            try { corpo?.close() } catch (e: Exception) { /* ignora */ }
        }
    }

    // HTML -> junta os pedaços self.__next_f.push([1,"..."]) que contêm o mesmo conteúdo do RSC
    private val regexPush = Regex("""self\.__next_f\.push\(\[1,"([^"\\]*+(?:\\.[^"\\]*+)*+)"\]\)""")

    private fun rscDoHtml(html: String): String {
        val sb = StringBuilder(html.length / 2)
        for (m in regexPush.findAll(html)) sb.append(desescapaJson(m.groupValues[1]))
        return sb.toString()
    }

    private fun desescapaJson(s: String): String =
        if ('\\' !in s) s else try {
            mapper.readValue("\"$s\"", String::class.java)
        } catch (e: Exception) {
            s
        }

    // ================================================================ título: "Site - Atores - Título"

    private val regexSiteNoTitulo = Regex("""^\s*\[([^\]]*)]\s*""")
    private val regexDataNoFim = Regex("""\s*/\s*(?:\d{1,2}[.\-/]\d{1,2}[.\-/]\d{4}|\d{4}-\d{2}-\d{2})\s*\)?\s*$""")
    private val regexAtoresETitulo = Regex("""^([^(]*?)\s*\((.+)$""")

    // Formato comum do site: "[Site] Atriz1, Atriz2 (Título / data)". Títulos fora do padrão não quebram.
    private fun tituloLimpo(original: String): String {
        val temSite = regexSiteNoTitulo.containsMatchIn(original)
        var s = original.replace(regexSiteNoTitulo, "").replace(regexDataNoFim, "").trim()
        if (temSite) {
            val m = regexAtoresETitulo.find(s)
            if (m != null && m.groupValues[1].isNotBlank()) {
                var t = m.groupValues[2].trim()
                if (t.count { it == ')' } > t.count { it == '(' }) t = t.removeSuffix(")").trim()
                if (t.isNotBlank()) s = t
            }
        }
        return s.ifBlank { original.trim() }
    }

    private fun siteDoTitulo(original: String): String? =
        regexSiteNoTitulo.find(original)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

    private fun montaTitulo(original: String, site: String?, atores: List<String>): String {
        val partes = listOfNotNull(site?.trim()) + atores + listOf(tituloLimpo(original))
        return partes.filter { it.isNotBlank() }.distinct().joinToString(" - ").ifBlank { original }
    }

    // "BANG BROS" -> "Bang Bros" (o site manda o nome do estúdio em maiúsculas no card)
    private fun capitaliza(s: String): String =
        s.trim().lowercase().split(" ").filter { it.isNotBlank() }
            .joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }

    // ================================================================ cards (lista de vídeos)

    private val rxHref       = Regex(""""data-href":"([^"]+)"""")
    private val rxTitulo     = Regex(""""data-title":"((?:[^"\\]|\\.)*)"""")
    private val rxCandidato  = Regex(""""candidates":\["((?:[^"\\]|\\.)*)"""")
    private val rxImagens    = Regex(""""data-images":"((?:[^"\\]|\\.)*)"""")
    private val rxPrimeiraUrl = Regex("""https?:[^"\\]+""")
    private val rxAtor       = Regex(""""label-((?:[^"\\]|\\.)+?)-\d+"""")
    private val rxProdutora  = Regex(""""aria-label":"producer: ((?:[^"\\]|\\.)*)"""")
    private val rxDataCard   = Regex(""""dateTime":"([^"]+)"""")

    // Um vídeo da lista + a data de publicação (usada para misturar vários estúdios em ordem)
    private class Card(val r: SearchResponse, val data: String?)

    /** Lê todos os cards de vídeo de um texto RSC, a partir da posição [inicio]. */
    private fun leCards(texto: String, inicio: Int = 0, ignorar: String? = null): List<Card> {
        val posicoes = ArrayList<Int>()
        var i = texto.indexOf(marcaCard, inicio)
        while (i >= 0) {
            posicoes.add(i)
            i = texto.indexOf(marcaCard, i + marcaCard.length)
        }
        val vistos = HashSet<String>()
        val lista = ArrayList<Card>()
        for ((k, p) in posicoes.withIndex()) {
            val fim = if (k + 1 < posicoes.size) posicoes[k + 1] else minOf(texto.length, p + 20_000)
            val r = try {
                cardDe(texto.substring(p, fim))
            } catch (e: Exception) {
                Log.d("APS", "Card ignorado: ${e.message}")
                null
            } ?: continue
            if (r.r.url == ignorar || !vistos.add(r.r.url)) continue
            lista.add(r)
        }
        return lista
    }

    private fun cardDe(seg: String): Card? {
        val caminho = rxHref.find(seg)?.groupValues?.get(1) ?: return null
        val original = rxTitulo.find(seg)?.groupValues?.get(1)?.let { desescapaJson(it) }?.trim()
        if (original.isNullOrBlank()) return null

        val poster = rxCandidato.find(seg)?.groupValues?.get(1)?.let { desescapaJson(it) }
            ?: rxImagens.find(seg)?.groupValues?.get(1)?.let { rxPrimeiraUrl.find(desescapaJson(it))?.value }

        val atores = rxAtor.findAll(seg).map { desescapaJson(it.groupValues[1]).trim() }
            .filter { it.isNotBlank() }.distinct().toList()
        val site = siteDoTitulo(original)
            ?: rxProdutora.find(seg)?.groupValues?.get(1)?.let { capitaliza(desescapaJson(it)) }

        val r = newMovieSearchResponse(montaTitulo(original, site, atores), absoluta(caminho), TvType.NSFW) {
            this.posterUrl = poster
        }
        return Card(r, rxDataCard.find(seg)?.groupValues?.get(1))
    }

    private class Pagina(val itens: List<Card>, val temProxima: Boolean)

    private val rxTotal = Regex("""numberOfItems\\?":(\d+)""")

    // Guarda por 5 minutos as listas já baixadas. Assim a seção "Meus estúdios" e as seções de
    // cada estúdio usam o mesmo download, em vez de baixar duas vezes.
    private class Entrada(val hora: Long, val resultado: CompletableDeferred<Pagina>, val dono: AtomicBoolean)
    private val guardadas = ConcurrentHashMap<String, Entrada>()
    private val validade = 5 * 60 * 1000L

    private suspend fun listaDe(caminho: String, page: Int): Pagina {
        val pagina = page.coerceAtLeast(1)
        if (pagina > maxPaginas) return Pagina(emptyList(), false)
        val chave = comPagina(caminho, pagina)
        val agora = System.currentTimeMillis()
        val e = guardadas.compute(chave) { _, v ->
            if (v != null && agora - v.hora < validade) v
            else Entrada(agora, CompletableDeferred(), AtomicBoolean(false))
        }!!
        if (!e.dono.compareAndSet(false, true)) return e.resultado.await()   // outro já está baixando
        try {
            val r = baixaLista(chave, pagina)
            e.resultado.complete(r)
            return r
        } catch (ex: Throwable) {
            guardadas.remove(chave, e)
            // quem estava esperando recebe um erro comum (não um "cancelado")
            e.resultado.completeExceptionally(
                if (ex is CancellationException) Exception("pedido interrompido") else ex
            )
            throw ex
        }
    }

    private suspend fun baixaLista(caminhoComPagina: String, pagina: Int): Pagina {
        val texto = baixa(caminhoComPagina)
        val itens = leCards(texto)
        // Total de vídeos (JSON-LD). Só é usado se fizer sentido (maior que a página atual).
        val total = rxTotal.find(texto)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > itens.size }
        val temProxima = itens.size >= 20 && pagina < maxPaginas &&
            (total == null || pagina * itens.size < total)
        return Pagina(itens, temProxima)
    }

    /** Junta a página [page] de vários estúdios numa lista só, do mais novo para o mais antigo. */
    private suspend fun misturaEstudios(slugs: List<String>, page: Int): Pagina = coroutineScope {
        val paginas = slugs.map { slug ->
            async {
                try {
                    listaDe(caminhoEstudio(slug), page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d("APS", "Estúdio $slug falhou: ${e.message}")
                    null      // um estúdio com erro não derruba os outros
                }
            }
        }.awaitAll().filterNotNull()
        if (paginas.isEmpty()) throw ErrorLoadingException("O site não respondeu. Tente de novo.")
        val itens = paginas.flatMap { it.itens }.distinctBy { it.r.url }.sortedByDescending { it.data ?: "" }
        Pagina(itens, paginas.any { it.temProxima })
    }

    // ================================================================ home

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val r = try {
            if (request.data == marcaMeus) misturaEstudios(meusEstudios.take(qtdNaInicio).map { it.first }, page)
            else listaDe(request.data, page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (page <= 1) throw e         // na 1ª página o erro aparece pro usuário
            Pagina(emptyList(), false)     // depois dela é só "acabou a lista"
        }
        return newHomePageResponse(
            list = HomePageList(name = request.name, list = r.itens.map { it.r }, isHorizontalImages = true),
            hasNext = r.temProxima
        )
    }

    // ================================================================ busca
    //
    //  texto livre ............ busca normal do site (se o texto for o nome exato de uma atriz,
    //                           estúdio ou categoria, abre direto os vídeos dela/dele)
    //  atriz: nome ............ vídeos da atriz (mais recentes primeiro)
    //  estudio: nome .......... vídeos do estúdio
    //  tag: nome .............. vídeos da categoria
    //  meus ................... todos os "meus estúdios" juntos, do mais novo para o mais antigo
    //  No fim de qualquer busca dá para pôr a ordem:  "#vistos"  "#curtidos"  "#novos"  "#longos"
    //  Ex.: "atriz: cory chase #vistos"    "milf #longos"

    private enum class Tipo(val param: String, val chave: String) {
        ATRIZ("actor", "actors"), ESTUDIO("studio", "producers"), TAG("category", "categories")
    }

    private val regexFiltro = Regex(
        """^\s*(atriz|atrizes|ator|actress|actor|pornstar|model|modelo|estudio|estúdio|studio|site|produtora|producer|tag|tags|categoria|category)\s*:\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val regexOrdem = Regex("""\s#(vistos|curtidos|novos|longos)\s*$""", RegexOption.IGNORE_CASE)

    private fun tipoDe(palavra: String): Tipo = when (palavra.lowercase()) {
        "estudio", "estúdio", "studio", "site", "produtora", "producer" -> Tipo.ESTUDIO
        "tag", "tags", "categoria", "category" -> Tipo.TAG
        else -> Tipo.ATRIZ
    }

    private fun slugDe(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun normaliza(s: String) = slugDe(s).replace("-", "")

    /** Pergunta ao site (JSON pequeno) o slug certo de uma atriz/estúdio/categoria. */
    private suspend fun sugestao(termo: String, tipo: Tipo?, exato: Boolean): Pair<Tipo, String>? {
        val json = try {
            limiteRequisicoes.withPermit {
                app.get("$mainUrl/api/search/suggestions?q=${enc(termo)}", referer = "$mainUrl/", timeout = 15L).text
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val raiz = try { mapper.readTree(json) } catch (e: Exception) { return null }
        val alvo = normaliza(termo)
        for (t in (if (tipo != null) listOf(tipo) else Tipo.values().toList())) {
            val itens = raiz.path(t.chave).toList()
            val igual = itens.firstOrNull { normaliza(it.path("name").asText()) == alvo || it.path("slug").asText() == slugDe(termo) }
            val escolhido = igual ?: if (exato) null else itens.firstOrNull()
            val slug = escolhido?.path("slug")?.asText()?.takeIf { it.isNotBlank() }
            if (slug != null) return t to slug
        }
        return null
    }

    private val palavrasMeus = setOf("meus", "meus estudios", "meus estúdios", "#meus", "favoritos")

    override suspend fun search(query: String, page: Int): SearchResponseList {
        if (query.trim().lowercase() in palavrasMeus) {
            val r = misturaEstudios(meusEstudios.map { it.first }, page)
            return newSearchResponseList(r.itens.map { it.r }, hasNext = r.temProxima)
        }
        var q = query.trim()
        val ordem = regexOrdem.find(" $q")?.groupValues?.get(1)?.lowercase()
        if (ordem != null) q = q.replace(regexOrdem, "").trim().ifBlank { q }
        val extra = when (ordem) {
            "vistos" -> "&sort=views"
            "curtidos" -> "&sort=rating"
            "novos" -> "&sort=date"
            "longos" -> "&duration=over_45m"
            else -> ""
        }

        val m = regexFiltro.find(q)
        val caminho = if (m != null) {
            val tipo = tipoDe(m.groupValues[1])
            val termo = m.groupValues[2].trim()
            val slug = sugestao(termo, tipo, exato = false)?.second ?: slugDe(termo)
            "/posts?${tipo.param}=${enc(slug)}" + (if (extra.isEmpty()) "&sort=date" else extra)
        } else {
            // Nome exato de atriz/estúdio/categoria? Mostra os vídeos dela/dele em vez da busca por texto.
            val achado = sugestao(q, null, exato = true)
            if (achado != null) "/posts?${achado.first.param}=${enc(achado.second)}" + (if (extra.isEmpty()) "&sort=date" else extra)
            else "/posts?search=${enc(q)}$extra"
        }

        val r = listaDe(caminho, page)
        return newSearchResponseList(r.itens.map { it.r }, hasNext = r.temProxima)
    }

    // ================================================================ página do vídeo

    private class Fonte(val url: String, val provedor: String)

    private class Post(
        val titulo: String,
        val descricao: String?,
        val duracaoSeg: Int?,
        val data: String?,
        val categorias: List<String>,
        val atores: List<Actor>,
        val estudio: String?,
        val poster: String?,
        val views: Long?,
        val likes: Long?,
        val fontes: List<Fonte>
    )

    // Para de baixar a página do vídeo quando já tem o vídeo + [qtd] relacionados
    private class ParadaPost(val qtd: Int, val marca: String) : (StringBuilder) -> Boolean {
        private var desde = 0
        private var achouPost = false
        private var cards = 0
        override fun invoke(sb: StringBuilder): Boolean {
            if (!achouPost) {
                val i = sb.indexOf("\"initialPost\"", maxOf(0, desde - 20))
                if (i < 0) { desde = sb.length; return false }
                achouPost = true
                desde = i
            }
            while (true) {
                val j = sb.indexOf(marca, desde)
                if (j < 0) break
                cards++
                desde = j + marca.length
            }
            desde = maxOf(desde, sb.length - marca.length)
            return cards > qtd   // o card seguinte já começou, então os [qtd] primeiros estão completos
        }
    }

    // Pega o objeto {...} que começa em [ini] (respeitando textos entre aspas)
    private fun objetoEm(s: String, ini: Int): String? {
        if (ini < 0 || ini >= s.length || s[ini] != '{') return null
        var prof = 0
        var dentro = false
        var esc = false
        for (k in ini until s.length) {
            val c = s[k]
            if (dentro) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') dentro = false
            } else when (c) {
                '"' -> dentro = true
                '{' -> prof++
                '}' -> { prof--; if (prof == 0) return s.substring(ini, k + 1) }
            }
        }
        return null
    }

    private fun JsonNode?.txt(): String? =
        this?.takeIf { it.isTextual }?.asText()?.trim()?.takeIf { it.isNotBlank() && it != "\$undefined" }

    // Textos longos podem vir como referência "$2b": o conteúdo fica numa linha "2b:T<tamanho>,<texto>"
    private fun resolveRef(valor: String?, texto: String): String? {
        if (valor == null) return null
        val id = Regex("""^\$([0-9a-f]+)$""").find(valor)?.groupValues?.get(1) ?: return valor
        val m = Regex("""(?:^|\n)$id:T([0-9a-f]+),""").find(texto) ?: return null
        val bytes = m.groupValues[1].toInt(16)
        val ini = m.range.last + 1
        var usados = 0
        var k = ini
        while (k < texto.length && usados < bytes) {
            val c = texto[k]
            usados += when {
                c.code < 0x80 -> 1
                c.code < 0x800 -> 2
                Character.isHighSurrogate(c) -> { k++; 4 }
                else -> 3
            }
            k++
        }
        return texto.substring(ini, minOf(k, texto.length)).trim().takeIf { it.isNotBlank() }
    }

    private val rxOgImage = Regex(""""og:image","content":"([^"]+)"""")

    private fun lePost(texto: String): Post? {
        val i = texto.indexOf("\"initialPost\":")
        if (i < 0) return null
        val bloco = objetoEm(texto, texto.indexOf('{', i)) ?: return null
        val no = mapper.readTree(bloco)

        val titulo = no["video_title"].txt() ?: return null
        val atores = no.path("actors").mapNotNull { a ->
            a["item_name"].txt()?.let { Actor(it, a["item_thumb_url"].txt()) }
        }.distinctBy { it.name }
        val estudio = no.path("producers").firstNotNullOfOrNull { it["item_name"].txt() }
        val categorias = no.path("categories").mapNotNull { it.txt() }

        val urls = no.path("video_urls")
        val fontes = ArrayList<Fonte>()
        for (f in urls.path("iframe")) {
            val u = f["embed_url"].txt() ?: continue
            val st = f.path("status_code")
            if (!st.isMissingNode && !st.isNull && st.asInt() != 200) continue   // player fora do ar
            fontes.add(Fonte(u, f["hosting_provider"].txt() ?: "player"))
        }
        if (fontes.isEmpty()) {
            // Reserva: lista "link" ([["doodstream","https://..."], ...])
            for (par in urls.path("link")) {
                val u = par.path(1).txt() ?: continue
                fontes.add(Fonte(u, par.path(0).txt() ?: "player"))
            }
        }

        fun numero(campo: String): Long? = no.path(campo).takeIf { it.isNumber }?.asLong()

        return Post(
            titulo = titulo,
            descricao = resolveRef(no["video_description"].txt(), texto),
            duracaoSeg = no.path("video_duration").takeIf { it.isNumber }?.asInt(),
            data = no["item_publish_date"].txt()?.removePrefix("\$D"),
            categorias = categorias,
            atores = atores,
            estudio = estudio,
            poster = no.path("image_details").firstNotNullOfOrNull { it.txt() }
                ?: rxOgImage.find(texto)?.groupValues?.get(1),
            views = numero("views"),
            likes = numero("like"),
            fontes = fontes.distinctBy { it.url }
        )
    }

    private fun milhar(n: Long): String = String.format("%,d", n).replace(',', '.')

    override suspend fun load(url: String): LoadResponse {
        val texto = baixa(url, ParadaPost(qtdRelacionados, marcaCard))
        val post = lePost(texto) ?: throw ErrorLoadingException("Não consegui ler os dados deste vídeo.")

        val site = siteDoTitulo(post.titulo) ?: post.estudio
        val titulo = montaTitulo(post.titulo, site, post.atores.map { it.name })

        val data = post.data?.take(10)?.takeIf { it.length == 10 && it[4] == '-' && it[7] == '-' }
        val dataBr = data?.let { "${it.substring(8, 10)}/${it.substring(5, 7)}/${it.substring(0, 4)}" }
        val numeros = listOfNotNull(
            post.views?.let { "${milhar(it)} visualizações" },
            post.likes?.let { "${milhar(it)} curtidas" },
            dataBr?.let { "publicado em $it" }
        ).joinToString(" · ")
        val plot = listOfNotNull(
            numeros.ifBlank { null },
            post.descricao,
            post.titulo.takeIf { it != post.descricao }   // título original completo do site
        ).joinToString("\n\n").ifBlank { null }

        // Tags: atrizes + estúdio + categorias (limitadas: um vídeo pode ter 70 categorias)
        val tags = (post.atores.map { it.name } + listOfNotNull(post.estudio) + post.categorias.take(15))
            .filter { it.isNotBlank() }.distinct()

        val iPost = texto.indexOf("\"initialPost\":")
        val relacionados = leCards(texto, maxOf(0, iPost), ignorar = url).take(qtdRelacionados).map { it.r }

        // Os players vão junto (o loadLinks não precisa baixar nada de novo)
        val dados = mapper.writeValueAsString(
            mapOf("u" to url, "f" to post.fontes.map { listOf(it.url, it.provedor) })
        )

        return newMovieLoadResponse(titulo, url, TvType.NSFW, dados) {
            this.posterUrl = post.poster
            this.year = data?.take(4)?.toIntOrNull()
            this.plot = plot
            this.tags = tags
            this.recommendations = relacionados
            post.duracaoSeg?.takeIf { it > 0 }?.let { this.duration = (it + 30) / 60 }
            addActors(post.atores)
        }
    }

    // ================================================================ players

    // Domínios novos que o CloudStream talvez ainda não reconheça: troca pelo domínio conhecido [NÃO TESTADO]
    private fun espelhoConhecido(u: String): String? {
        val host = Regex("""https?://([^/]+)/""").find(u)?.groupValues?.get(1) ?: return null
        val h = host.lowercase()
        val novo = when {
            h.contains("mxdrop") || (h.contains("mixdrop") && h != "mixdrop.ag") -> "mixdrop.ag"
            h.contains("dsvplay") || (h.startsWith("dood") && h != "doodstream.com") -> "doodstream.com"
            h.startsWith("byse") && h != "byse.sx" -> "byse.sx"
            h.contains("lulu") && h != "lulustream.com" -> "lulustream.com"
            else -> return null
        }
        return u.replace(host, novo).takeIf { it != u }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // Itens antigos (salvos antes da v2) têm só o endereço do vídeo: aí baixa a página
        val fontes: List<Fonte> = if (data.trimStart().startsWith("{")) {
            val no = mapper.readTree(data)
            no.path("f").mapNotNull { par -> par.path(0).txt()?.let { Fonte(it, par.path(1).txt() ?: "player") } }
        } else {
            lePost(baixa(data, ParadaPost(0, marcaCard)))?.fontes.orEmpty()
        }

        val achou = AtomicBoolean(false)
        val entrega: (ExtractorLink) -> Unit = {
            achou.set(true)
            callback(it)
        }
        val referer = "$mainUrl/"

        // Todos os players ao mesmo tempo (antes era um de cada vez)
        coroutineScope {
            fontes.map { f ->
                async {
                    try {
                        var ok = loadExtractor(f.url, referer, subtitleCallback, entrega)
                        if (!ok) {
                            val espelho = espelhoConhecido(f.url)
                            if (espelho != null) ok = loadExtractor(espelho, referer, subtitleCallback, entrega)
                        }
                        if (!ok) Log.d("APS", "Nenhum extrator para ${f.provedor}: ${f.url}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d("APS", "Falha em ${f.provedor}: ${e.message}")
                    }
                }
            }.awaitAll()
        }
        return achou.get()
    }
}
