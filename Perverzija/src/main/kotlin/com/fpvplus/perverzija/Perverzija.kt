package com.fpvplus.perverzija

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/*
 * Perverzija+  (tube.perverzija.com) — v1
 *
 * COMO FUNCIONA
 *  - O site é um WordPress com a API aberta (/wp-json/wp/v2/). As listas de vídeos vêm dela: um pedido
 *    pequeno traz até [porPagina] vídeos com título, data e miniatura.
 *  - Cada estúdio é uma "categoria" do WordPress, identificada por um número (ID). A API aceita vários IDs
 *    no mesmo pedido ("categories=1,2,3") e já devolve tudo misturado do mais novo para o mais antigo.
 *    Por isso a página inicial de família e a busca com vários estúdios custam UM pedido por página.
 *  - O site tem Cloudflare e bloqueia (erro 429) quem faz muitos pedidos seguidos. Por isso todos os
 *    pedidos ao site passam por uma fila: um de cada vez, com [intervalo] entre eles, e se o site bloquear
 *    a extensão espera [esperaBloqueio] e tenta mais uma vez.
 *  - A página do vídeo é lida em HTML (a API não traz o player). O vídeo fica no player xtremestream:
 *    a página dele tem "m3u8_loader_url" + "video_id", que juntos dão o endereço do vídeo (HLS).
 *    O player só responde se o pedido disser que veio do perverzija (Referer).
 *  - Atrizes não aparecem na API; a busca "atriz:" lê a página /stars/<nome>/ do site.
 */
class Perverzija : MainAPI() {
    override var mainUrl        = "https://tube.perverzija.com"
    override var name           = "Perverzija+"
    override val hasMainPage    = true
    override var lang           = "en"
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.NSFW)

    // ================================================================ ESTÚDIOS (arquivo Estudios.kt)
    // A lista vem de estudios.md (coluna Perverzija). Para mudar: edite estudios.md e rode
    // "python tools/gerar_estudios.py". Aqui cada estúdio tem os IDs das categorias do site.
    private class Estudio(val grupo: String, val nome: String, val ids: List<String>, val videos: Int)

    private val estudios: List<Estudio> = Estudios.lista.mapNotNull { linha ->
        val p = linha.split("|")
        if (p.size < 4) null
        else Estudio(p[0], p[1], p[2].split(",").map { it.trim() }.filter { it.isNotBlank() }, p[3].toIntOrNull() ?: 0)
    }.filter { it.ids.isNotEmpty() }

    private val grupos = listOf("Família", "Lésbico", "Outros")

    // "Lésbico+Outros" = os dois grupos juntos
    private fun idsDoGrupo(grupo: String): List<String> {
        val nomes = grupo.split("+").map { it.trim() }
        return estudios.filter { it.grupo in nomes }.flatMap { it.ids }.distinct()
    }

    // ================================================================ PÁGINA INICIAL E CHIPS
    // No Kototoro cada linha abaixo vira um chip. Sem chip escolhido ele pede TODAS as linhas ao mesmo
    // tempo; por isso só a primeira (Família) carrega nesse caso, e os chips respondem vazio (veja
    // carregandoTudo()). Isso também evita o bloqueio do site, que não aguenta 150 pedidos juntos.
    //   "grupo:<Grupo>"     todos os estúdios do grupo, misturados (um pedido só)
    //   "cat:<id1>,<id2>"   vídeos do estúdio
    //   "tag:<id>"          vídeos de uma tag do site      "novos"   site todo
    private val marcaGrupo = "grupo:"
    private val marcaCat = "cat:"
    private val marcaTag = "tag:"
    private val marcaFamilia = "${marcaGrupo}Família"

    // Ordem dos chips: primeiro os que juntam muita coisa (Família, site todo, grupos), depois um por estúdio.
    // A primeira linha (Família) é a que aparece ao abrir a extensão.
    override val mainPage = mainPageOf(
        *(listOf(
            marcaFamilia                to "Família · (todos)",
            "novos"                     to "Site · Todos os vídeos (mais novos)",
            "${marcaGrupo}Lésbico"      to "Lésbico · (todos)",
            "${marcaGrupo}Outros"       to "Outros · (todos)",
            "${marcaGrupo}Lésbico+Outros" to "Lésbico + Outros · (todos juntos)",
            "${marcaTag}12668"          to "Site · Family Taboo (todos os estúdios)",
        ) + grupos.flatMap { grupo ->
            estudios.filter { it.grupo == grupo }.sortedBy { it.nome.lowercase() }
                .map { "$marcaCat${it.ids.joinToString(",")}" to "$grupo · ${it.nome}" }
        }).distinctBy { it.second }.toTypedArray()
    )

    // Vídeos por página (a API aceita até 100; 40 é um bom meio-termo entre rapidez e tamanho)
    private val porPagina = 40

    // Quantos vídeos relacionados mostrar na tela do vídeo
    private val qtdRelacionados = 12

    // ================================================================ rede (com fila por causa do Cloudflare)

    private val mapper = ObjectMapper()
    private val fila = Mutex()
    @Volatile private var ultimoPedido = 0L
    private val intervalo = 1500L          // tempo mínimo entre dois pedidos ao site
    private val esperaBloqueio = 15_000L   // quanto esperar quando o site bloqueia (429)

    private class Resposta(val codigo: Int, val texto: String, val totalPaginas: Int?)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun absoluta(caminho: String): String =
        if (caminho.startsWith("http")) caminho else mainUrl + (if (caminho.startsWith("/")) "" else "/") + caminho

    /** Pede uma página do site respeitando a fila. Bloqueio (429/503) = espera e tenta mais uma vez. */
    private suspend fun pede(caminho: String): Resposta {
        val url = absoluta(caminho)
        for (tentativa in 1..2) {
            val r = fila.withLock {
                val espera = intervalo - (System.currentTimeMillis() - ultimoPedido)
                if (espera > 0) delay(espera)
                try {
                    val resp = app.get(url, referer = "$mainUrl/", timeout = 30L)
                    Resposta(resp.code, resp.text, resp.headers["x-wp-totalpages"]?.toIntOrNull())
                } finally {
                    ultimoPedido = System.currentTimeMillis()
                }
            }
            if (r.codigo == 429 || r.codigo == 503) {
                Log.d("PVZ", "Bloqueado (${r.codigo}) em $url, tentativa $tentativa")
                if (tentativa == 1) { delay(esperaBloqueio); continue }
                throw ErrorLoadingException("O site pediu uma pausa (muitos pedidos seguidos). Espere uns segundos e tente de novo.")
            }
            return r
        }
        throw ErrorLoadingException("O site não respondeu. Tente de novo.")
    }

    // ================================================================ títulos

    private fun semEntidades(s: String): String = Parser.unescapeEntities(s, false)

    // "MommysGirl – Penny Barber – Título" -> "MommysGirl - Penny Barber - Título"
    private fun tituloLimpo(s: String): String =
        semEntidades(s).replace('\u2013', '-').replace('\u2014', '-').replace(Regex("\\s+"), " ").trim()

    // ================================================================ listas pela API

    // Um vídeo da lista
    private class Pagina(val itens: List<SearchResponse>, val temProxima: Boolean)

    private val camposLista = "_embed=wp:featuredmedia&_fields=id,date,link,title,_links,_embedded"

    private fun caminhoApi(filtro: String, page: Int): String =
        "/wp-json/wp/v2/posts?per_page=$porPagina&page=$page&$camposLista" + (if (filtro.isBlank()) "" else "&$filtro")

    // Miniatura: prefere 520x293 (mesmo tamanho do site); se não houver, a próxima razoável
    private val tamanhosPreferidos = listOf("thumb_520x293", "thumb_370x208", "thumb_356x200", "medium", "medium_large")

    private fun posterDe(post: JsonNode): String? {
        val midia = post.path("_embedded").path("wp:featuredmedia").path(0)
        val tamanhos = midia.path("media_details").path("sizes")
        for (t in tamanhosPreferidos) {
            val u = tamanhos.path(t).path("source_url").asText("")
            if (u.startsWith("http")) return u
        }
        return midia.path("source_url").asText("").takeIf { it.startsWith("http") }
    }

    private fun itemDaApi(post: JsonNode): SearchResponse? {
        val link = post.path("link").asText("").takeIf { it.startsWith("http") } ?: return null
        val titulo = tituloLimpo(post.path("title").path("rendered").asText("")).ifBlank { return null }
        return newMovieSearchResponse(titulo, link, TvType.NSFW) {
            this.posterUrl = posterDe(post)
        }
    }

    // Guarda por 5 minutos as listas já baixadas (voltar para uma tela não gasta pedido do site)
    private class Entrada(val hora: Long, val resultado: CompletableDeferred<Pagina>, val dono: AtomicBoolean)
    private val guardadas = ConcurrentHashMap<String, Entrada>()
    private val validade = 5 * 60 * 1000L

    private suspend fun guardado(chave: String, baixar: suspend () -> Pagina): Pagina {
        val agora = System.currentTimeMillis()
        val e = guardadas.compute(chave) { _, v ->
            if (v != null && agora - v.hora < validade) v
            else Entrada(agora, CompletableDeferred(), AtomicBoolean(false))
        }!!
        if (!e.dono.compareAndSet(false, true)) return e.resultado.await()   // outro já está baixando
        try {
            val r = baixar()
            e.resultado.complete(r)
            return r
        } catch (ex: Throwable) {
            guardadas.remove(chave, e)
            e.resultado.completeExceptionally(
                if (ex is CancellationException) Exception("pedido interrompido") else ex
            )
            throw ex
        }
    }

    /** Lista de vídeos pela API. [filtro] é o pedaço extra da URL, ex.: "categories=1,2" ou "search=x". */
    private suspend fun listaApi(filtro: String, page: Int): Pagina {
        val pagina = page.coerceAtLeast(1)
        val caminho = caminhoApi(filtro, pagina)
        return guardado(caminho) {
            val r = pede(caminho)
            // Página depois da última: o WordPress responde 400 (rest_post_invalid_page_number)
            if (r.codigo == 400 && pagina > 1) return@guardado Pagina(emptyList(), false)
            if (r.codigo !in 200..299) throw ErrorLoadingException("O site respondeu erro ${r.codigo}. Tente de novo.")
            val raiz = try { mapper.readTree(r.texto) } catch (e: Exception) {
                throw ErrorLoadingException("O site mandou uma resposta estranha (talvez a verificação do Cloudflare). Tente de novo.")
            }
            val itens = raiz.mapNotNull { p ->
                try { itemDaApi(p) } catch (e: Exception) { null }
            }.distinctBy { it.url }
            val total = r.totalPaginas
            Pagina(itens, if (total != null) pagina < total else itens.size >= porPagina)
        }
    }

    private fun filtroCats(ids: List<String>) = "categories=" + ids.joinToString(",")

    // ================================================================ listas em HTML (atrizes e relacionados)

    private fun itensDoHtml(doc: Document, ignorar: String? = null): List<SearchResponse> {
        val vistos = HashSet<String>()
        return doc.select("div.video-item").mapNotNull { el ->
            val a = el.selectFirst(".item-thumbnail a[href]") ?: el.selectFirst("a[href]") ?: return@mapNotNull null
            val link = a.absUrl("href").ifBlank { absoluta(a.attr("href")) }
            if (!link.startsWith(mainUrl) || link == ignorar || !vistos.add(link)) return@mapNotNull null
            val img = el.selectFirst("img")
            val titulo = listOf(
                a.attr("title"),
                el.selectFirst("h3 a, .item-head a, h2 a")?.text().orEmpty(),
                img?.attr("alt").orEmpty()
            ).firstOrNull { it.isNotBlank() }?.let { tituloLimpo(it) } ?: return@mapNotNull null
            val poster = img?.let { i ->
                listOf("src", "data-src", "data-lazy-src").map { i.attr(it) }.firstOrNull { it.startsWith("http") }
            }
            newMovieSearchResponse(titulo, link, TvType.NSFW) { this.posterUrl = poster }
        }
    }

    /** Vídeos de uma atriz (página /stars/<slug>/ do site). null = a atriz não existe no site. */
    private suspend fun listaAtriz(slug: String, page: Int): Pagina? {
        val pagina = page.coerceAtLeast(1)
        val caminho = "/stars/$slug/" + (if (pagina > 1) "page/$pagina/" else "")
        return try {
            guardado(caminho) {
                val r = pede(caminho)
                if (r.codigo == 404) throw NaoAchou()
                if (r.codigo !in 200..299) throw ErrorLoadingException("O site respondeu erro ${r.codigo}. Tente de novo.")
                val doc = Jsoup.parse(r.texto, mainUrl)
                val itens = itensDoHtml(doc)
                val temProxima = doc.select("a.page-numbers, .wp-pagenavi a").any {
                    it.attr("href").contains("/page/${pagina + 1}/")
                }
                Pagina(itens, temProxima)
            }
        } catch (e: NaoAchou) {
            if (pagina > 1) Pagina(emptyList(), false) else null
        }
    }

    private class NaoAchou : Exception("não achou")

    // ================================================================ home

    // Hora em que cada seção foi pedida. Sem chip escolhido, o Kototoro pede todas as seções de uma vez
    // (mais de 150); com um chip, pede uma só. Assim dá para saber qual dos dois está acontecendo.
    private val chegadas = ConcurrentLinkedQueue<Long>()

    private fun marcaChegada(): Long {
        val agora = System.currentTimeMillis()
        chegadas.add(agora)
        while (chegadas.peek()?.let { agora - it > 10_000 } == true) chegadas.poll()
        return agora
    }

    /** true quando o Kototoro está pedindo todas as seções juntas (nenhum chip escolhido). */
    private suspend fun carregandoTudo(minhaHora: Long): Boolean {
        delay(400)   // dá tempo de os outros pedidos do mesmo lote chegarem
        return chegadas.count { abs(it - minhaHora) <= 1500 } >= 3
    }

    private suspend fun listaDoChip(data: String, page: Int): Pagina = when {
        data.startsWith(marcaGrupo) -> listaApi(filtroCats(idsDoGrupo(data.removePrefix(marcaGrupo))), page)
        data.startsWith(marcaCat) -> listaApi(filtroCats(data.removePrefix(marcaCat).split(",")), page)
        data.startsWith(marcaTag) -> listaApi("tags=" + data.removePrefix(marcaTag), page)
        else -> listaApi("", page)
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val hora = marcaChegada()
        if (request.data != marcaFamilia && carregandoTudo(hora)) {
            // Nenhum chip escolhido: só a seção Família carrega. "hasNext = true" para o Kototoro não
            // marcar este chip como terminado (senão ele não abriria a página 2 quando você o escolher).
            return newHomePageResponse(HomePageList(request.name, emptyList(), true), hasNext = true)
        }
        val r = try {
            listaDoChip(request.data, page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (page <= 1) throw e         // na 1ª página o erro aparece pro usuário
            Pagina(emptyList(), false)     // depois dela é só "acabou a lista"
        }
        return newHomePageResponse(
            list = HomePageList(name = request.name, list = r.itens, isHorizontalImages = true),
            hasNext = r.temProxima
        )
    }

    // ================================================================ busca
    //
    //  texto livre ................. busca do site (se for o nome de um estúdio da lista, abre o estúdio)
    //  estudio: nome ............... vídeos do estúdio
    //  estudio: nome1, nome2, nome3  vídeos desses estúdios juntos, do mais novo para o mais antigo
    //  atriz: nome ................. vídeos da atriz
    //  tag: nome  (ou várias) ...... vídeos com a tag (ex.: "tag: stepmom")
    //  familia | lesbico | outros .. todos os estúdios do grupo (igual aos chips "(todos)")
    //  No fim dá para pôr "#antigos" (do mais antigo para o mais novo). Ex.: "estudio: perv mom #antigos"

    private enum class Tipo { ATRIZ, ESTUDIO, TAG }

    private val regexFiltro = Regex(
        """^\s*(atriz|atrizes|ator|actress|actor|pornstar|star|stars|model|modelo|estudio|estudios|estúdio|estúdios|studio|studios|site|tag|tags|categoria|category)\s*:\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val regexOrdem = Regex("""\s#(antigos|novos)\s*$""", RegexOption.IGNORE_CASE)

    private fun tipoDe(palavra: String): Tipo = when (palavra.lowercase()) {
        "estudio", "estudios", "estúdio", "estúdios", "studio", "studios", "site" -> Tipo.ESTUDIO
        "tag", "tags", "categoria", "category" -> Tipo.TAG
        else -> Tipo.ATRIZ
    }

    private fun slugDe(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun normaliza(s: String) = slugDe(s).replace("-", "")

    private val palavrasGrupo = mapOf(
        "familia" to "Família", "#familia" to "Família", "meus" to "Família",
        "lesbico" to "Lésbico", "lesbicos" to "Lésbico", "#lesbico" to "Lésbico",
        "outros" to "Outros", "#outros" to "Outros",
        "lesbico e outros" to "Lésbico+Outros", "lesbico+outros" to "Lésbico+Outros"
    )

    /** Estúdio da lista com esse nome (ignora espaços, acentos e maiúsculas). Exato primeiro, depois "começa com". */
    private fun estudioDaLista(nome: String): Estudio? {
        val alvo = normaliza(nome)
        if (alvo.isBlank()) return null
        return estudios.firstOrNull { normaliza(it.nome) == alvo }
            ?: estudios.filter { normaliza(it.nome).startsWith(alvo) || alvo.startsWith(normaliza(it.nome)) }
                .maxByOrNull { it.videos }
    }

    /** Pergunta ao site o ID de uma categoria (estúdio) ou tag pelo nome. Prefere nome igual; senão a maior. */
    private suspend fun idNoSite(nome: String, rota: String): String? {
        val alvo = normaliza(nome)
        if (alvo.isBlank()) return null
        // Os estúdios do site têm nomes colados ("PervMom"): procura sem espaços também
        val termos = listOf(nome.trim(), alvo).distinct()
        for (termo in termos) {
            val r = try {
                pede("/wp-json/wp/v2/$rota?search=${enc(termo)}&per_page=20&_fields=id,name,slug,count")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return null
            }
            if (r.codigo !in 200..299) continue
            val lista = try { mapper.readTree(r.texto).toList() } catch (e: Exception) { continue }
            if (lista.isEmpty()) continue
            val igual = lista.firstOrNull {
                normaliza(semEntidades(it.path("name").asText(""))) == alvo || normaliza(it.path("slug").asText("")) == alvo
            }
            val escolhido = igual ?: lista.maxByOrNull { it.path("count").asInt(0) }
            escolhido?.path("id")?.asText()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    override suspend fun search(query: String, page: Int): SearchResponseList {
        var q = query.trim()
        val ordem = regexOrdem.find(" $q")?.groupValues?.get(1)?.lowercase()
        if (ordem != null) q = q.replace(regexOrdem, "").trim().ifBlank { q }
        val extra = if (ordem == "antigos") "&order=asc" else ""

        palavrasGrupo[q.lowercase()]?.let { grupo ->
            val r = listaApi(filtroCats(idsDoGrupo(grupo)) + extra, page)
            return newSearchResponseList(r.itens, hasNext = r.temProxima)
        }

        val m = regexFiltro.find(q)
        val r: Pagina = if (m == null) {
            // Nome de um estúdio da lista? Abre o estúdio. Senão, busca por texto no site.
            val est = estudios.firstOrNull { normaliza(it.nome) == normaliza(q) }
            if (est != null) listaApi(filtroCats(est.ids) + extra, page)
            else listaApi("search=${enc(q)}" + extra, page)
        } else {
            val tipo = tipoDe(m.groupValues[1])
            val nomes = m.groupValues[2].split(",").map { it.trim() }.filter { it.isNotBlank() }
            when (tipo) {
                Tipo.ESTUDIO -> {
                    val ids = ArrayList<String>()
                    val faltando = ArrayList<String>()
                    for (n in nomes) {
                        val daLista = estudioDaLista(n)?.ids
                        val achados = daLista ?: idNoSite(n, "categories")?.let { listOf(it) }
                        if (achados == null) faltando.add(n) else ids.addAll(achados)
                    }
                    if (faltando.isNotEmpty()) Log.d("PVZ", "Estúdios não encontrados: $faltando")
                    if (ids.isEmpty()) throw ErrorLoadingException("Não achei no site: ${faltando.joinToString(", ")}")
                    listaApi(filtroCats(ids.distinct()) + extra, page)
                }
                Tipo.TAG -> {
                    val ids = nomes.mapNotNull { idNoSite(it, "tags") }.distinct()
                    if (ids.isEmpty()) throw ErrorLoadingException("Não achei essa tag no site: ${nomes.joinToString(", ")}")
                    listaApi("tags=" + ids.joinToString(",") + extra, page)
                }
                Tipo.ATRIZ -> {
                    val nome = nomes.firstOrNull() ?: q
                    listaAtriz(slugDe(nome), page)
                        ?: listaApi("search=${enc(nome)}" + extra, page)   // atriz sem página: busca por texto
                }
            }
        }
        return newSearchResponseList(r.itens, hasNext = r.temProxima)
    }

    // ================================================================ página do vídeo

    private val rxDuracao = Regex(""""duration"\s*:\s*"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?"""")

    private fun playerDe(doc: Document): String? {
        val iframes = doc.select("iframe[src]").map { it.absUrl("src").ifBlank { it.attr("src") } }
        return iframes.firstOrNull { it.contains("xtremestream") || it.contains("/player/index.php") }
            ?: iframes.firstOrNull {
                it.startsWith("http") && !it.contains("discord.com") && !it.contains("about:blank") && !it.contains(mainUrl)
            }
    }

    override suspend fun load(url: String): LoadResponse {
        val r = pede(url)
        if (r.codigo == 404) throw ErrorLoadingException("Este vídeo não existe mais no site.")
        if (r.codigo !in 200..299) throw ErrorLoadingException("O site respondeu erro ${r.codigo}. Tente de novo.")
        val doc = Jsoup.parse(r.texto, mainUrl)

        fun meta(p: String) = doc.selectFirst("meta[property=$p]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }

        val titulo = (meta("og:title")?.removePrefix("Watch ")?.substringBeforeLast(" | Perverzija")
            ?: doc.selectFirst("h1")?.text() ?: doc.title()).let { tituloLimpo(it) }

        // og:description = "Estúdios | Atrizes | Tags"
        val partes = meta("og:description")?.split(" | ").orEmpty()
        fun lista(i: Int) = partes.getOrNull(i)?.split(",")?.map { tituloLimpo(it) }?.filter { it.isNotBlank() }.orEmpty()
        val estudiosDoVideo = lista(0).filterNot { it.equals("Featured scenes", true) }
        val atrizes = lista(1)
        val tagsDoSite = lista(2)

        val data = meta("article:published_time")?.take(10)?.takeIf { it.length == 10 && it[4] == '-' }
        val dataBr = data?.let { "${it.substring(8, 10)}/${it.substring(5, 7)}/${it.substring(0, 4)}" }
        val minutos = rxDuracao.find(r.texto)?.let { d ->
            val h = d.groupValues[1].toIntOrNull() ?: 0
            val mi = d.groupValues[2].toIntOrNull() ?: 0
            val s = d.groupValues[3].toIntOrNull() ?: 0
            (h * 3600 + mi * 60 + s + 30) / 60
        }?.takeIf { it > 0 }

        val player = playerDe(doc)
        val relacionados = itensDoHtml(doc, ignorar = url).take(qtdRelacionados)
        // Vídeos no player novo (protegido) não tocam fora do site: avisa já na tela do vídeo.
        // (O player fica em outro domínio, então esse pedido não conta no limite do perverzija.)
        val protegido = player != null && try {
            ehProtegido(htmlDoPlayer(player))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

        val plot = listOfNotNull(
            dataBr?.let { "Publicado em $it" },
            estudiosDoVideo.takeIf { it.isNotEmpty() }?.let { "Estúdio: ${it.joinToString(", ")}" },
            if (player == null) "Aviso: não achei o player nesta página." else null,
            if (protegido) "⚠ Este vídeo usa o player protegido do site e não toca no app. Assista pelo site: $url" else null
        ).joinToString("\n").ifBlank { null }

        // Os dados do player vão junto (o loadLinks não precisa baixar a página de novo)
        val dados = mapper.writeValueAsString(mapOf("u" to url, "p" to (player ?: "")))

        return newMovieLoadResponse(titulo, url, TvType.NSFW, dados) {
            this.posterUrl = meta("og:image")
            this.year = data?.take(4)?.toIntOrNull()
            this.plot = plot
            this.tags = (estudiosDoVideo + tagsDoSite.take(20)).distinct()
            this.recommendations = relacionados
            this.duration = minutos
            addActors(atrizes.map { Actor(it) })
        }
    }

    // ================================================================ player (xtremestream)

    private val rxLoader = Regex("""m3u8_loader_url\s*=\s*[`'"]([^`'"]+)[`'"]""")
    private val rxVideoId = Regex("""video_id\s*=\s*[`'"]([^`'"]+)[`'"]""")

    // Identificação de navegador (Chrome no Android) para o player não achar que é robô
    private val agenteNavegador =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val rxResolucao = Regex("""RESOLUTION=\d+x(\d+)""")

    /** Página do player (só responde direito com Referer do perverzija e cara de navegador). */
    private suspend fun htmlDoPlayer(player: String): String =
        app.get(player, referer = "$mainUrl/", headers = mapOf("User-Agent" to agenteNavegador), timeout = 30L).text

    // Desde dez/2026 parte dos vídeos usa um player novo ("FTK"): o vídeo chega embaralhado e só é
    // montado dentro do navegador. Esses vídeos não tocam no app.
    private fun ehProtegido(htmlPlayer: String): Boolean =
        htmlPlayer.contains("XSFTK.boot") && !htmlPlayer.contains("m3u8_loader_url")

    /** Lista principal .m3u8 -> pares (altura, endereço da lista daquela qualidade). */
    private fun variantesDe(m3u8: String): List<Pair<Int, String>> {
        val linhas = m3u8.lines().map { it.trim() }
        val lista = ArrayList<Pair<Int, String>>()
        for ((i, l) in linhas.withIndex()) {
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val url = linhas.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
            if (!url.startsWith("http")) continue
            val altura = rxResolucao.find(l)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            lista.add(altura to url)
        }
        return lista.distinctBy { it.first }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val no = if (data.trimStart().startsWith("{")) mapper.readTree(data) else null
        val pagina = no?.path("u")?.asText("")?.ifBlank { null } ?: data
        val player: String = no?.path("p")?.asText("")?.ifBlank { null }
            ?: playerDe(Jsoup.parse(pede(pagina).texto, mainUrl))
            ?: throw ErrorLoadingException("Não achei o player deste vídeo.")

        // A página do player só mostra o vídeo quando o pedido diz que veio do perverzija
        val html = try {
            htmlDoPlayer(player)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("PVZ", "Player não respondeu: ${e.message}")
            ""
        }
        if (ehProtegido(html)) {
            throw ErrorLoadingException("Este vídeo usa o player protegido do site e só toca no navegador. Abra pelo site: $pagina")
        }
        val loader = rxLoader.find(html)?.groupValues?.get(1)
        val videoId = rxVideoId.find(html)?.groupValues?.get(1)
            ?: Regex("""[?&]data=([^&]+)""").find(player)?.groupValues?.get(1)

        if (loader != null && videoId != null) {
            val m3u8 = if (loader.contains(videoId)) loader else loader + videoId
            // O Cloudflare do player bloqueia (403) as listas .m3u8 pedidas sem "Referer" do player ou com
            // cara de robô. Os pedaços do vídeo (MPEG-TS com nome .html, em xspcdnNN.click) não exigem nada.
            // Por isso todos os links levam Referer + User-Agent de navegador.
            val cabecalhos = mapOf("Referer" to player, "User-Agent" to agenteNavegador, "Accept" to "*/*")

            // Lê a lista principal aqui mesmo e entrega cada qualidade separada (1080p, 720p, 480p...)
            val qualidades = try {
                val resp = app.get(m3u8, headers = cabecalhos, timeout = 30L)
                if (resp.code != 200 || !resp.text.contains("#EXTM3U")) {
                    Log.d("PVZ", "Lista principal respondeu ${resp.code}: ${resp.text.take(80)}")
                    emptyList<Pair<Int, String>>()
                } else variantesDe(resp.text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d("PVZ", "Lista principal falhou: ${e.message}")
                emptyList<Pair<Int, String>>()
            }

            for ((altura, url) in qualidades.sortedByDescending { it.first }) {
                callback.invoke(
                    newExtractorLink(
                        source = "Perverzija",
                        name = "Perverzija ${altura}p",
                        url = url,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = player
                        this.quality = altura
                        this.headers = cabecalhos
                    }
                )
            }
            // A lista principal também (o player escolhe a qualidade sozinho)
            callback.invoke(
                newExtractorLink(
                    source = "Perverzija",
                    name = "Perverzija (automático)",
                    url = m3u8,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = player
                    this.headers = cabecalhos
                }
            )
            return true
        }

        // Reserva: talvez o CloudStream conheça o player
        Log.d("PVZ", "Não achei m3u8_loader_url no player: $player")
        return loadExtractor(player, "$mainUrl/", subtitleCallback, callback)
    }
}
