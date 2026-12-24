// Baseado na extensão PerverZija de @Kraptor123 (repo Kraptor123/Cs-GizliKeyif).
// O que veio dele: seções do site, busca por texto, tela do vídeo e o player (PerverZijaExtractor).
// O que foi acrescentado: página inicial só com estúdios de família, chips por grupo com os seus estúdios
// (lista em estudios.md) e a busca "estudio: a, b, c" / "atriz:" / "tag:" / "familia" / "lesbico" / "outros".
package com.fpvplus.perverzijaplus

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

class PerverZija : MainAPI() {
    override var mainUrl              = "https://tube.perverzija.com"
    override var name                 = "PerverZija+"
    override val hasMainPage          = true
    override var lang                 = "en"
    override val hasQuickSearch       = false
    override val supportedTypes       = setOf(TvType.NSFW)
    override val vpnStatus            = VPNStatus.MightBeNeeded

    // ================================================================ seus estúdios (arquivo Estudios.kt)
    // A lista vem de estudios.md (coluna Perverzija: "slug#ID"). Para mudar: edite estudios.md e rode
    // "python tools/gerar_estudios.py". Cada estúdio é uma categoria do site, identificada pelo número (ID).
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

    // ================================================================ chips (página inicial)
    // No Kototoro cada linha vira um chip. A primeira (Família) é a tela inicial.
    //   "grupo:<Grupo>"  vários estúdios misturados (um pedido só, pela API do site)
    //   "cat:<id>"       um estúdio (pela API do site)
    //   "api:<filtro>"   seções do site pela API (mesmas seções da extensão do Kraptor123, mas leves)
    //                    IDs do site: 18894 = Full Porn Movies, 10530 = Featured scenes, tag 40294 = 4K Quality
    private val marcaGrupo = "grupo:"
    private val marcaCat = "cat:"
    private val marcaApi = "api:"
    private val marcaFamilia = "${marcaGrupo}Família"

    override val mainPage = mainPageOf(
        *(listOf(
            marcaFamilia                         to "Família · (todos)",
            "${marcaApi}categories_exclude=18894" to "Site · Todos os vídeos (mais novos)",
            "${marcaGrupo}Lésbico"               to "Lésbico · (todos)",
            "${marcaGrupo}Outros"                to "Outros · (todos)",
            "${marcaGrupo}Lésbico+Outros"        to "Lésbico + Outros · (todos juntos)",
            "${marcaApi}categories=10530"        to "Site · Featured Scenes",
            "${marcaApi}tags=40294"              to "Site · 4K Quality",
            "${marcaApi}categories=18894"        to "Site · Full Movie",
        ) + grupos.flatMap { grupo ->
            estudios.filter { it.grupo == grupo }.sortedBy { it.nome.lowercase() }
                .map { "$marcaCat${it.ids.joinToString(",")}" to "$grupo · ${it.nome}" }
        }).distinctBy { it.second }.toTypedArray()
    )

    // ================================================================ rede
    // O site tem Cloudflare e bloqueia (429) quem faz muitos pedidos seguidos. Os pedidos ao site passam por
    // esta fila: um de cada vez, com [intervalo] entre eles; se bloquear, espera [esperaBloqueio] e tenta de novo.
    private val fila = Mutex()
    @Volatile private var ultimoPedido = 0L
    private val intervalo = 1200L
    private val esperaBloqueio = 15_000L

    private class Resposta(val codigo: Int, val texto: String, val totalPaginas: Int?)

    private suspend fun pede(url: String): Resposta {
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
                Log.d("PVZ+", "Bloqueado (${r.codigo}) em $url, tentativa $tentativa")
                if (tentativa == 1) { delay(esperaBloqueio); continue }
                throw ErrorLoadingException("O site pediu uma pausa (muitos pedidos seguidos). Espere uns segundos e tente de novo.")
            }
            return r
        }
        throw ErrorLoadingException("O site não respondeu. Tente de novo.")
    }

    private suspend fun documento(url: String): Document = Jsoup.parse(pede(url).texto, mainUrl)

    // ================================================================ listas pela API (estúdios)
    private val mapper = ObjectMapper()
    private val porPagina = 40

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun tituloLimpo(s: String): String =
        Parser.unescapeEntities(s, false).replace('\u2013', '-').replace('\u2014', '-').replace(Regex("\\s+"), " ").trim()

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

    private class Pagina(val itens: List<SearchResponse>, val temProxima: Boolean)

    /** Vídeos pela API do site. [filtro] ex.: "categories=1,2", "tags=5" ou "search=x". */
    private suspend fun listaApi(filtro: String, page: Int): Pagina {
        val pagina = page.coerceAtLeast(1)
        val r = pede(
            "$mainUrl/wp-json/wp/v2/posts?per_page=$porPagina&page=$pagina" +
                "&_embed=wp:featuredmedia&_fields=id,date,link,title,_links,_embedded&$filtro"
        )
        if (r.codigo == 400 && pagina > 1) return Pagina(emptyList(), false)   // passou da última página
        if (r.codigo !in 200..299) throw ErrorLoadingException("O site respondeu erro ${r.codigo}. Tente de novo.")
        val raiz = try { mapper.readTree(r.texto) } catch (e: Exception) {
            throw ErrorLoadingException("O site mandou uma resposta estranha (talvez a verificação do Cloudflare). Tente de novo.")
        }
        val itens = raiz.mapNotNull { post ->
            val link = post.path("link").asText("").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val titulo = tituloLimpo(post.path("title").path("rendered").asText("")).ifBlank { return@mapNotNull null }
            newMovieSearchResponse(titulo, link, TvType.NSFW) { this.posterUrl = posterDe(post) }
        }.distinctBy { it.url }
        val total = r.totalPaginas
        return Pagina(itens, if (total != null) pagina < total else itens.size >= porPagina)
    }

    private fun filtroCats(ids: List<String>) = "categories=" + ids.joinToString(",")

    // ================================================================ página inicial

    // Sem chip escolhido, o Kototoro pede todas as seções ao mesmo tempo (mais de 150). Nesse caso só a
    // seção Família carrega e as outras respondem vazio (senão o site bloquearia na hora).
    private val chegadas = ConcurrentLinkedQueue<Long>()

    private fun marcaChegada(): Long {
        val agora = System.currentTimeMillis()
        chegadas.add(agora)
        while (chegadas.peek()?.let { agora - it > 10_000 } == true) chegadas.poll()
        return agora
    }

    private suspend fun carregandoTudo(minhaHora: Long): Boolean {
        delay(400)
        return chegadas.count { abs(it - minhaHora) <= 1500 } >= 3
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val hora = marcaChegada()
        if (request.data != marcaFamilia && carregandoTudo(hora)) {
            return newHomePageResponse(HomePageList(request.name, emptyList(), true), hasNext = true)
        }
        val data = request.data
        val r: Pagina = try {
            when {
                data.startsWith(marcaGrupo) -> listaApi(filtroCats(idsDoGrupo(data.removePrefix(marcaGrupo))), page)
                data.startsWith(marcaCat) -> listaApi(filtroCats(data.removePrefix(marcaCat).split(",")), page)
                data.startsWith(marcaApi) -> listaApi(data.removePrefix(marcaApi), page)
                else -> {
                    // Endereço de página do site (reserva): lê a página, como na extensão do Kraptor123
                    val document = if (page == 1) documento("${data}/") else documento("${data}/page/$page/")
                    val home = document.select("div.col-md-3").mapNotNull { it.toMainPageResult() }
                    Pagina(home, home.isNotEmpty())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (page <= 1) throw e
            Pagina(emptyList(), false)
        }
        return newHomePageResponse(
            list = HomePageList(name = request.name, list = r.itens, isHorizontalImages = true),
            hasNext = r.temProxima
        )
    }

    private fun Element.toMainPageResult(): SearchResponse? {
        val title     = this.selectFirst("img")?.attr("title")?.takeIf { it.isNotBlank() } ?: return null
        val href      = fixUrlNull(this.selectFirst("a")?.attr("href")) ?: return null
        val posterUrl = fixUrlNull(this.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(tituloLimpo(title), href, TvType.NSFW) { this.posterUrl = posterUrl }
    }

    // ================================================================ busca
    //  texto livre ................. busca do site (igual à extensão do Kraptor123)
    //  estudio: nome1, nome2, nome3  vídeos desses estúdios juntos, do mais novo para o mais antigo
    //  atriz: nome ................. vídeos da atriz
    //  tag: nome (ou várias) ....... vídeos com a tag
    //  familia | lesbico | outros .. todos os estúdios do grupo

    private val regexFiltro = Regex(
        """^\s*(atriz|ator|actress|pornstar|star|stars|estudio|estudios|estúdio|estúdios|studio|studios|tag|tags|categoria|category)\s*:\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val palavrasGrupo = mapOf(
        "familia" to "Família", "família" to "Família", "#familia" to "Família",
        "lesbico" to "Lésbico", "lésbico" to "Lésbico", "#lesbico" to "Lésbico",
        "outros" to "Outros", "#outros" to "Outros",
        "lesbico e outros" to "Lésbico+Outros", "lesbico+outros" to "Lésbico+Outros"
    )

    private fun slugDe(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun normaliza(s: String) = slugDe(s).replace("-", "")

    /** Estúdio da sua lista com esse nome (ignora espaços, acentos e maiúsculas). */
    private fun estudioDaLista(nome: String): Estudio? {
        val alvo = normaliza(nome)
        if (alvo.isBlank()) return null
        return estudios.firstOrNull { normaliza(it.nome) == alvo }
            ?: estudios.filter { normaliza(it.nome).startsWith(alvo) || alvo.startsWith(normaliza(it.nome)) }
                .maxByOrNull { it.videos }
    }

    /** Pergunta ao site o ID de um estúdio (rota "categories") ou tag (rota "tags") pelo nome. */
    private suspend fun idNoSite(nome: String, rota: String): String? {
        val alvo = normaliza(nome)
        if (alvo.isBlank()) return null
        for (termo in listOf(nome.trim(), alvo).distinct()) {   // os estúdios do site têm nome colado ("PervMom")
            val r = try {
                pede("$mainUrl/wp-json/wp/v2/$rota?search=${enc(termo)}&per_page=20&_fields=id,name,slug,count")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return null
            }
            if (r.codigo !in 200..299) continue
            val lista = try { mapper.readTree(r.texto).toList() } catch (e: Exception) { continue }
            if (lista.isEmpty()) continue
            val igual = lista.firstOrNull {
                normaliza(tituloLimpo(it.path("name").asText(""))) == alvo || normaliza(it.path("slug").asText("")) == alvo
            }
            (igual ?: lista.maxByOrNull { it.path("count").asInt(0) })
                ?.path("id")?.asText()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    override suspend fun search(query: String, page: Int): SearchResponseList {
        val q = query.trim()

        palavrasGrupo[q.lowercase()]?.let { grupo ->
            val r = listaApi(filtroCats(idsDoGrupo(grupo)), page)
            return newSearchResponseList(r.itens, hasNext = r.temProxima)
        }

        val m = regexFiltro.find(q)
        if (m != null) {
            val tipo = m.groupValues[1].lowercase()
            val nomes = m.groupValues[2].split(",").map { it.trim() }.filter { it.isNotBlank() }
            val r: Pagina = when {
                tipo.startsWith("est") || tipo.startsWith("stu") -> {
                    val ids = ArrayList<String>()
                    val faltando = ArrayList<String>()
                    for (n in nomes) {
                        val achados = estudioDaLista(n)?.ids ?: idNoSite(n, "categories")?.let { listOf(it) }
                        if (achados == null) faltando.add(n) else ids.addAll(achados)
                    }
                    if (ids.isEmpty()) throw ErrorLoadingException("Não achei no site: ${faltando.joinToString(", ")}")
                    listaApi(filtroCats(ids.distinct()), page)
                }
                tipo.startsWith("tag") || tipo.startsWith("cat") -> {
                    val ids = nomes.mapNotNull { idNoSite(it, "tags") }.distinct()
                    if (ids.isEmpty()) throw ErrorLoadingException("Não achei essa tag no site: ${nomes.joinToString(", ")}")
                    listaApi("tags=" + ids.joinToString(","), page)
                }
                else -> {
                    // Atriz: página /stars/<nome>/ do site
                    val slug = slugDe(nomes.firstOrNull() ?: q)
                    val url = "$mainUrl/stars/$slug/" + (if (page > 1) "page/$page/" else "")
                    val resp = pede(url)
                    if (resp.codigo == 404) {
                        if (page > 1) Pagina(emptyList(), false)
                        else throw ErrorLoadingException("Não achei essa atriz no site: ${nomes.firstOrNull() ?: q}")
                    } else {
                        val doc = Jsoup.parse(resp.texto, mainUrl)
                        val itens = doc.select("div.col-md-3").mapNotNull { it.toMainPageResult() }.distinctBy { it.url }
                        Pagina(itens, doc.select("a.page-numbers").any { it.attr("href").contains("/page/${page + 1}/") })
                    }
                }
            }
            return newSearchResponseList(r.itens, hasNext = r.temProxima)
        }

        // Texto livre: pela API (leve, com miniatura e fim de lista certo). Se a API falhar, usa a página do site.
        try {
            val r = listaApi("search=${enc(q)}&orderby=relevance", page)
            return newSearchResponseList(r.itens, hasNext = r.temProxima)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("PVZ+", "busca pela API falhou (${e.message}), usando a página do site")
        }
        val document = if (page == 1) {
            documento("${mainUrl}/?s=${enc(q)}")
        } else {
            documento("${mainUrl}/page/$page/?s=${enc(q)}")
        }
        val aramaCevap = document.select("div.col-md-3").mapNotNull { it.toMainPageResult() }
        return newSearchResponseList(aramaCevap, hasNext = aramaCevap.isNotEmpty())
    }

    // ================================================================ tela do vídeo
    // Uma só leitura da página do vídeo: dela saem os detalhes e o endereço do player, que vai guardado nos
    // dados do vídeo. Assim, ao dar play, a extensão não baixa a página (500-800 KB) de novo.
    // Os detalhes vêm do cabeçalho da página: og:description = "Estúdios | Atrizes | Tags",
    // article:published_time = data, e o bloco JSON-LD traz a duração ("PT40M11S").

    private val rxDuracao = Regex(""""duration"\s*:\s*"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?"""")
    private val rxPlayer = Regex("""https?://[a-z0-9.-]+\.xtremestream\.xyz/player/index\.php\?data=[a-zA-Z0-9]+""")

    /** Endereço do player: o iframe do xtremestream; se não houver, o primeiro iframe da página (como no Kraptor123). */
    private fun playerDe(doc: Document): String? {
        val iframes = doc.select("iframe[src]").map { it.attr("abs:src").ifBlank { it.attr("src") } }
        return iframes.firstOrNull { it.contains("xtremestream") && it.contains("index.php") }
            ?: rxPlayer.find(doc.html())?.value
            ?: iframes.firstOrNull { it.startsWith("http") && !it.contains("discord.com") }
    }

    /**
     * Vídeos relacionados que a própria página do vídeo mostra. Hoje ficam em "div.xs-related-item": o título
     * certo é o texto do bloco (a imagem vem com o título do vídeo atual, erro do site). Reserva: "div.video-item".
     */
    private fun relacionadosDe(doc: Document, atual: String): List<SearchResponse> =
        (doc.select("div.xs-related-item").ifEmpty { doc.select("div.video-item") }).mapNotNull { el ->
            val a = el.selectFirst(".item-thumbnail a[href]") ?: el.selectFirst("a[href]") ?: return@mapNotNull null
            val link = a.attr("abs:href").ifBlank { return@mapNotNull null }
            if (link == atual || !link.startsWith(mainUrl)) return@mapNotNull null
            val img = el.selectFirst("img")
            val titulo = (if (el.hasClass("xs-related-item")) listOf(el.text()) else emptyList()) +
                listOf(a.attr("title"), img?.attr("title").orEmpty(), img?.attr("alt").orEmpty())
            val tituloBom = titulo.firstOrNull { it.isNotBlank() } ?: return@mapNotNull null
            newMovieSearchResponse(tituloLimpo(tituloBom), link, TvType.NSFW) {
                this.posterUrl = listOf("src", "data-src").map { img?.attr(it).orEmpty() }.firstOrNull { it.startsWith("http") }
            }
        }.distinctBy { it.url }.take(18)

    override suspend fun load(url: String): LoadResponse? {
        val document = documento(url)
        fun meta(p: String) = document.selectFirst("meta[property=$p]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }

        val title = (document.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: meta("og:title")?.removePrefix("Watch ")?.substringBeforeLast(" | Perverzija"))
            ?: return null

        // og:description = "Estúdios | Atrizes | Tags"
        val partes = meta("og:description")?.split(" | ").orEmpty()
        fun lista(i: Int) = partes.getOrNull(i)?.split(",")?.map { tituloLimpo(it) }?.filter { it.isNotBlank() }.orEmpty()
        val estudiosDoVideo = lista(0).filterNot { it.equals("Featured scenes", true) }
        val atrizes = lista(1)
        val tagsDoSite = lista(2)

        val data = meta("article:published_time")?.take(10)?.takeIf { it.length == 10 && it[4] == '-' }
        val minutos = rxDuracao.find(document.html())?.let { d ->
            val h = d.groupValues[1].toIntOrNull() ?: 0
            val mi = d.groupValues[2].toIntOrNull() ?: 0
            val s = d.groupValues[3].toIntOrNull() ?: 0
            (h * 3600 + mi * 60 + s + 30) / 60
        }?.takeIf { it > 0 }

        val plot = listOfNotNull(
            data?.let { "Publicado em ${it.substring(8, 10)}/${it.substring(5, 7)}/${it.substring(0, 4)}" },
            estudiosDoVideo.takeIf { it.isNotEmpty() }?.let { "Estúdio: ${it.joinToString(", ")}" },
            atrizes.takeIf { it.isNotEmpty() }?.let { "Atrizes: ${it.joinToString(", ")}" }
        ).joinToString("\n").ifBlank { null }

        val player = playerDe(document)
        val dados = mapper.writeValueAsString(mapOf("u" to url, "p" to (player ?: "")))

        return newMovieLoadResponse(tituloLimpo(title), url, TvType.NSFW, dados) {
            this.posterUrl       = fixUrlNull(meta("og:image"))
            this.plot            = plot
            this.year            = data?.take(4)?.toIntOrNull()
            this.tags            = (estudiosDoVideo + tagsDoSite.take(25)).distinct()
            this.duration        = minutos
            this.recommendations = relacionadosDe(document, url)
            addActors(atrizes.map { Actor(it) })
        }
    }

    // ================================================================ player (do Kraptor123)

    override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        Log.d("PVZ+", "data = ${data}")
        // Dados novos: {"u": página, "p": player}. Dados antigos (favoritos de antes): só o endereço da página.
        val no = if (data.trimStart().startsWith("{")) try { mapper.readTree(data) } catch (e: Exception) { null } else null
        val pagina = no?.path("u")?.asText("")?.ifBlank { null } ?: data
        val iframe = no?.path("p")?.asText("")?.ifBlank { null }
            ?: playerDe(documento(pagina))
            ?: throw ErrorLoadingException("PerverZija+: não achei o player nesta página.")

        Log.d("PVZ+", "iframe = ${iframe}")

        // Conta os links entregues: se nenhum sair, mostra na tela o motivo em vez de "An error occurred"
        var links = 0
        val contar: (ExtractorLink) -> Unit = { links++; callback(it) }

        // O endereço do XtremeStream muda (perv., moviekh., pervl2.); não dá para confiar num só
        if (iframe.contains("xtremestream") && iframe.contains("index.php")) {
            val extrator = PerverZijaExtractor()
            extrator.getUrl(iframe, "${mainUrl}/", subtitleCallback, contar)
            if (links == 0) throw ErrorLoadingException("PerverZija+ não conseguiu o vídeo: ${extrator.diag}".take(600))
        } else if (iframe.contains("peeplayer.") || iframe.contains("peestream.")) {
            // Alguns vídeos usam o player PeePlayer (peeplayer.com/e/<código>) em vez do XtremeStream
            val extrator = PeePlayerExtractor()
            extrator.extrair(iframe, "${mainUrl}/", contar)
            if (links == 0) throw ErrorLoadingException("PerverZija+ (PeePlayer) não conseguiu o vídeo: ${extrator.diag}".take(600))
        } else {
            loadExtractor(iframe, "${mainUrl}/", subtitleCallback, contar)
            if (links == 0) throw ErrorLoadingException("PerverZija+: player desconhecido nesta página: ${iframe.take(120)}")
        }
        Log.d("PVZ+", "links entregues: $links")

        return true
    }
}
