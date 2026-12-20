// Based on the FreePornVideos extension by @kerimmkirac.
// Reescrito com base no mapa do site (dez/2026): pedidos "async" do KVS, busca por sugestão,
// metadados do <head> e estúdios de família na página inicial.

package com.kerimmkirac

import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

class FreePornVideos : MainAPI() {
    override var mainUrl        = "https://www.freepornvideos.xxx"
    override var name           = "Free Porn Videos+"
    override val hasMainPage    = true
    override var lang           = "en"
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.NSFW)

    // ================================================================ ESTÚDIOS DE FAMÍLIA (edite aqui)
    // Endereço do estúdio no site (freepornvideos.xxx/sites/<endereço>/) e o nome que aparece.
    // - Os primeiros [qtdNaInicio] ganham uma seção própria na página inicial.
    // - A seção "Família (novos)" junta os vídeos mais novos desses mesmos estúdios.
    // - Na busca, digite "familia" para ver TODOS os estúdios da lista juntos
    //   (mais devagar: é um pedido por estúdio).
    // Para mudar a ordem da página inicial, basta mudar a ordem das linhas.
    private val estudiosFamilia = listOf(
        "family-therapy"        to "Family Therapy XXX",
        "pure-taboo"            to "Pure Taboo",
        "my-pervy-family"       to "My Pervy Family",
        "family-strokes"        to "Family Strokes",
        "perv-mom"              to "Perv Mom",
        "brattysis"             to "Bratty Sis",
        "sis-loves-me"          to "Sis Loves Me",
        "dad-crush"             to "Dad Crush",
        "my-family-pies"        to "My Family Pies",
        "step-siblings-caught"  to "Step Siblings Caught",
        "moms-teach-sex"        to "Moms Teach Sex",
        "mom-comes-first"       to "Mom Comes First",
        "family-sinners"        to "Family Sinners",
        "familyswap"            to "Family Swap",
        "mom.xxx"               to "MOM XXX",
        "momswap"               to "Mom Swap",
        "sis-swap"              to "Sis Swap",
        "daughter-swap"         to "Daughter Swap",
        "cumswappingsis.com"    to "Cum Swapping Sis",
        "step-siblings"         to "Step Siblings",
        "bad-milfs"             to "Bad Milfs",
        "mommys-girl"           to "Mommy's Girl",
        "momishorny"            to "Mom Is Horny",
        "brattymilf"            to "Bratty MILF",
        "momwantstobreed"       to "Mom Wants To Breed",
        "momwantscreampie"      to "Mom Wants Creampie",
        "momsfamilysecrets"     to "Moms Family Secrets",
        "out-of-the-family"     to "Out Of The Family",
        "family-hookups"        to "Family Hookups",
        "freeusemilf"           to "FreeUse Milf",
        "freeusefantasy"        to "FreeUse Fantasy",
        "baddaddypov"           to "BadDaddyPOV",
        "stepmom-lessons"       to "Stepmom Lessons",
        "dating-my-stepson"     to "Dating My Stepson",
        "open-family"           to "Open Family",
        "family-sex-massage"    to "Family Sex Massage",
    )
    private val qtdNaInicio = 8

    // Quantos estúdios entram na seção "Família (novos)" (mais = mais variado, mas mais lento)
    private val qtdNaMistura = 12

    private val marcaFamilia = "#familia"

    // ================================================================ PÁGINA INICIAL
    // Cada linha vira uma seção (e um chip de filtro) no Kototoro. Sem chip escolhido o Kototoro
    // carrega TODAS as seções, por isso a lista é curta. Formato do caminho:
    //   sites/<slug>        vídeos de um estúdio      categories/<slug>   vídeos de uma categoria
    //   networks/<slug>     vídeos de uma rede        latest-updates      site todo
    // Depois de "|" vem a ordem: post_date (novos), video_viewed (vistos), rating (votados), duration (longos)
    override val mainPage = mainPageOf(
        *(listOf(marcaFamilia to "Família (novos)") +
            estudiosFamilia.take(qtdNaInicio).map { (slug, nome) -> "sites/$slug|post_date" to nome } +
            listOf(
                "categories/taboo|post_date"         to "Taboo (todos os estúdios)",
                "categories/stepfamily|video_viewed" to "Stepfamily (mais vistos)",
                "latest-updates|post_date"           to "Novos (site todo)",
                "most-popular/week|video_viewed"     to "Mais vistos da semana (site todo)",
            )).toTypedArray()
    )

    // ================================================================ rede

    private val mapper = ObjectMapper()
    private val limiteRequisicoes = Semaphore(3)   // no máximo 3 pedidos ao mesmo tempo
    private val blocoLista = "list_videos_common_videos_list"
    private val blocoBusca = "custom_list_videos_videos_list_search_result"
    private val porPagina = 24

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private suspend fun baixa(url: String): String =
        limiteRequisicoes.withPermit { app.get(url, referer = "$mainUrl/", timeout = 20L).text }

    // ================================================================ cards

    private class Pagina(val itens: List<SearchResponse>, val temProxima: Boolean)

    private val regexDataNoTitulo = Regex("""\s*/\s*\d{1,2}\.\d{1,2}\.\d{4}\s*$""")

    /**
     * Monta "Estúdio - Atriz1 - Atriz2 - Título". Tira do título original a data do fim e os nomes
     * do estúdio/atrizes que já estejam no começo, pra não repetir.
     */
    private fun montaTitulo(tituloOriginal: String, site: String?, atores: List<String>): String {
        val semData = tituloOriginal.replace(regexDataNoTitulo, "").trim()
        val nomes = (listOfNotNull(site) + atores).map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val resto = semData.split(" - ").map { it.trim() }
            .dropWhile { it.lowercase() in nomes }
            .joinToString(" - ")
        return (listOfNotNull(site?.trim()) + atores + listOf(resto))
            .filter { it.isNotBlank() }.joinToString(" - ").ifBlank { tituloOriginal }
    }

    private fun imagemDe(img: Element?): String? {
        if (img == null) return null
        // lazy-load: as primeiras vêm em src; as demais têm um gif vazio em src e a real em data-src
        return listOf("data-src", "data-original", "src")
            .map { img.attr(it) }
            .firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
            ?.let { fixUrlNull(it) }
    }

    // Monta a miniatura só com o ID (padrão do site) para quando o card não tiver imagem
    private fun imagemPeloId(id: String?): String? {
        val n = id?.toLongOrNull() ?: return null
        return "https://img.freepornvideos.xxx/${n / 1000 * 1000}/$n/medium@2x/1.jpg"
    }

    private fun Element.paraCard(): SearchResponse? {
        try {
            if (hasClass("ourdreamai-native") || selectFirst("iframe") != null) return null   // anúncio
            val link = selectFirst("a.thumb_img") ?: selectFirst("a[href*=/videos/]") ?: return null
            val href = fixUrlNull(link.attr("href").takeIf { it.isNotBlank() }) ?: return null
            val id = Regex("""/videos/(\d+)/""").find(href)?.groupValues?.get(1)

            val tituloOriginal = selectFirst(".thumb_title .title")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: link.attr("title").trim().takeIf { it.isNotBlank() }
                ?: return null
            val site = selectFirst("a.thumb_cs span, a.thumb_cs")?.text()?.trim()?.takeIf { it.isNotBlank() }
            val atores = select("a.thumb_model").map { it.text().trim() }.filter { it.isNotBlank() }.distinct()

            val poster = imagemDe(selectFirst("img.thumb")) ?: imagemPeloId(id)
            val nota = selectFirst(".rating")?.text()?.filter { it.isDigit() }?.toIntOrNull()

            return newMovieSearchResponse(montaTitulo(tituloOriginal, site, atores), href, TvType.NSFW) {
                this.posterUrl = poster
                if (nota != null) this.score = Score.from10((nota / 10f).toString())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("FPV", "Card ignorado: ${e.message}")
            return null
        }
    }

    private fun Document.cards(): List<SearchResponse> =
        select("div.item").mapNotNull { it.paraCard() }.distinctBy { it.url }

    private fun Document.temProxima(qtd: Int): Boolean {
        val paginacao = selectFirst(".pagination")
        return if (paginacao != null) paginacao.selectFirst("li.next a[href]") != null
        else qtd >= porPagina    // o bloco async às vezes vem sem a paginação
    }

    // ================================================================ listas (com cache de 5 min)

    // Guarda por 5 minutos as listas já baixadas: a seção "Família (novos)" e as seções de cada
    // estúdio usam o mesmo download em vez de baixar duas vezes.
    private class Entrada(val hora: Long, val resultado: CompletableDeferred<Pagina>, val dono: AtomicBoolean)
    private val guardadas = ConcurrentHashMap<String, Entrada>()
    private val validade = 5 * 60 * 1000L

    /** caminho = "sites/x", "categories/y", "latest-updates"...; ordem = post_date / video_viewed / rating / duration */
    private suspend fun lista(caminho: String, ordem: String, page: Int): Pagina {
        val pagina = page.coerceAtLeast(1)
        val chave = "$caminho|$ordem|$pagina"
        val agora = System.currentTimeMillis()
        if (guardadas.size > 200) guardadas.entries.removeIf { agora - it.value.hora > validade }
        val e = guardadas.compute(chave) { _, v ->
            if (v != null && agora - v.hora < validade) v
            else Entrada(agora, CompletableDeferred(), AtomicBoolean(false))
        }!!
        if (!e.dono.compareAndSet(false, true)) return e.resultado.await()   // outro já está baixando
        try {
            val r = baixaLista(caminho, ordem, pagina)
            e.resultado.complete(r)
            return r
        } catch (ex: Throwable) {
            guardadas.remove(chave, e)
            e.resultado.completeExceptionally(if (ex is CancellationException) Exception("pedido interrompido") else ex)
            throw ex
        }
    }

    private suspend fun baixaLista(caminho: String, ordem: String, pagina: Int): Pagina {
        val base = "$mainUrl/${caminho.trim('/')}/"
        // 1) Só o bloco de vídeos (bem mais leve e sem anúncio)
        try {
            val doc = Jsoup.parse(
                baixa("$base?mode=async&function=get_block&block_id=$blocoLista&sort_by=$ordem&from=$pagina"),
                base
            )
            val itens = doc.cards()
            if (itens.isNotEmpty() || pagina > 1) return Pagina(itens, itens.isNotEmpty() && doc.temProxima(itens.size))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("FPV", "async falhou em $caminho: ${e.message}")
        }
        // 2) Plano B: a página normal (ordem padrão do site)
        val resp = limiteRequisicoes.withPermit {
            app.get(if (pagina <= 1) base else "$base$pagina/", referer = "$mainUrl/", timeout = 20L)
        }
        if (resp.url.contains("/404")) return Pagina(emptyList(), false)   // o 404 do site também mostra cards
        val doc = resp.document
        val itens = doc.cards()
        return Pagina(itens, itens.isNotEmpty() && doc.temProxima(itens.size))
    }

    /** Junta a página [page] de vários estúdios numa lista só, alternando um vídeo de cada. */
    private suspend fun misturaEstudios(slugs: List<String>, page: Int): Pagina = coroutineScope {
        val paginas = slugs.map { slug ->
            async {
                try {
                    lista("sites/$slug", "post_date", page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d("FPV", "Estúdio $slug falhou: ${e.message}")
                    null      // um estúdio com erro não derruba os outros
                }
            }
        }.awaitAll().filterNotNull()
        if (paginas.isEmpty()) throw ErrorLoadingException("O site não respondeu. Tente de novo.")
        // O card não traz a data, então intercala: 1º de cada estúdio, depois o 2º de cada...
        val maior = paginas.maxOf { it.itens.size }
        val itens = (0 until maior).flatMap { i -> paginas.mapNotNull { it.itens.getOrNull(i) } }.distinctBy { it.url }
        Pagina(itens, paginas.any { it.temProxima })
    }

    // ================================================================ home

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val r = try {
            if (request.data == marcaFamilia) {
                misturaEstudios(estudiosFamilia.take(qtdNaMistura).map { it.first }, page)
            } else {
                val (caminho, ordem) = request.data.split("|", limit = 2).let { it[0] to (it.getOrNull(1) ?: "post_date") }
                lista(caminho, ordem, page)
            }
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
    //  texto livre ....... se o site reconhecer o texto como atriz/estúdio/categoria, mostra os vídeos
    //                      dela(e) primeiro; depois vem a busca normal do site (título, código etc.)
    //  atriz: nome ....... só vídeos da atriz          estudio: nome .... só vídeos do estúdio
    //  tag: nome ......... só vídeos da categoria      familia .......... todos os estúdios de família
    //  No fim dá para pôr a ordem:  #novos  #vistos  #votados  #longos     (ex.: "atriz: cory chase #longos")

    private enum class Tipo(val conteudo: String, val raiz: String) {
        ATRIZ("pornstars", "models"), ESTUDIO("channels", "sites"), TAG("categories", "categories")
    }

    private val regexFiltro = Regex(
        """^\s*(atriz|atrizes|ator|actress|pornstar|model|estudio|estúdio|studio|site|canal|tag|tags|categoria|category)\s*:\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val regexOrdem = Regex("""\s#(novos|vistos|votados|curtidos|longos)\s*$""", RegexOption.IGNORE_CASE)
    private val palavrasFamilia = setOf("familia", "família", "#familia", "meus", "meus estudios", "meus estúdios")

    private fun tipoDe(palavra: String): Tipo = when (palavra.lowercase()) {
        "estudio", "estúdio", "studio", "site", "canal" -> Tipo.ESTUDIO
        "tag", "tags", "categoria", "category" -> Tipo.TAG
        else -> Tipo.ATRIZ
    }

    private fun slugDe(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private class Sugestao(val tipo: Tipo, val slug: String, val nome: String)

    /** Pergunta ao site (JSON pequeno) quais atrizes/estúdios/categorias batem com o texto. */
    private suspend fun sugestoes(termo: String): List<Sugestao> {
        val json = try {
            baixa("$mainUrl/search_suggestion.php?query=${enc(termo)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("FPV", "Sugestões falharam: ${e.message}")
            return emptyList()
        }
        val raiz = try { mapper.readTree(json) } catch (e: Exception) { return emptyList() }
        return raiz.path("suggestions").mapNotNull { s ->
            val conteudo = s.path("data").path("content").asText()
            val dir = s.path("data").path("dir").asText().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val tipo = Tipo.values().firstOrNull { it.conteudo == conteudo } ?: return@mapNotNull null
            Sugestao(tipo, dir, s.path("value").asText())
        }
    }

    private fun normaliza(s: String) = slugDe(s).replace("-", "")

    override suspend fun search(query: String, page: Int): SearchResponseList {
        val pagina = page.coerceAtLeast(1)
        if (query.trim().lowercase() in palavrasFamilia) {
            val r = misturaEstudios(estudiosFamilia.map { it.first }, pagina)
            return newSearchResponseList(r.itens, hasNext = r.temProxima)
        }

        var q = query.trim()
        val ordemTexto = regexOrdem.find(" $q")?.groupValues?.get(1)?.lowercase()
        if (ordemTexto != null) q = q.replace(regexOrdem, "").trim().ifBlank { q }
        val ordem = when (ordemTexto) {
            "vistos" -> "video_viewed"
            "votados", "curtidos" -> "rating"
            "longos" -> "duration"
            else -> "post_date"
        }

        // ---- "atriz: nome", "estudio: nome", "tag: nome"
        regexFiltro.find(q)?.let { m ->
            val tipo = tipoDe(m.groupValues[1])
            val termo = m.groupValues[2].trim()
            val sug = sugestoes(termo).filter { it.tipo == tipo }
            val escolhido = sug.firstOrNull { normaliza(it.nome) == normaliza(termo) } ?: sug.firstOrNull()
            val slug = escolhido?.slug ?: slugDe(termo)
            val r = lista("${tipo.raiz}/$slug", ordem, pagina)
            return newSearchResponseList(r.itens, hasNext = r.temProxima)
        }

        // ---- texto livre: atriz/estúdio reconhecido exatamente + busca normal do site
        val alvo = normaliza(q)
        val exatos = if (pagina == 1 || ordemTexto != null) {
            sugestoes(q).filter { normaliza(it.nome) == alvo }.take(2)
        } else emptyList()
        val diretas = exatos.amap { s ->
            try { lista("${s.tipo.raiz}/${s.slug}", ordem, pagina) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        }.filterNotNull()

        val termoBusca = q.replace(Regex("\\s+"), "-")
        val urlBusca = "$mainUrl/search/${enc(termoBusca)}/"
        val daBusca = try {
            val ordemBusca = if (ordemTexto == null) "" else "&sort_by=$ordem"
            val doc = Jsoup.parse(
                baixa("$urlBusca?mode=async&function=get_block&block_id=$blocoBusca&from=$pagina$ordemBusca"),
                urlBusca
            )
            val itens = doc.cards()
            Pagina(itens, itens.isNotEmpty() && doc.temProxima(itens.size))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("FPV", "Busca falhou: ${e.message}")
            Pagina(emptyList(), false)
        }

        val todos = (diretas.flatMap { it.itens } + daBusca.itens).distinctBy { it.url }
        return newSearchResponseList(todos, hasNext = daBusca.temProxima || diretas.any { it.temProxima })
    }

    // ================================================================ load (vídeo)

    private class FonteVideo(val url: String, val label: String)

    // Fontes já lidas no load(), pra loadLinks não baixar a página de novo (os links expiram: 5 min)
    private val cacheFontes = ConcurrentHashMap<String, Pair<Long, List<FonteVideo>>>()
    private val validadeFontes = 5 * 60 * 1000L

    private fun Document.fontesDeVideo(): List<FonteVideo> =
        select("video source[src]").mapNotNull {
            val src = it.attr("src").takeIf { s -> s.isNotBlank() } ?: return@mapNotNull null
            FonteVideo(fixUrl(src), it.attr("label"))
        }

    override suspend fun load(url: String): LoadResponse {
        if (!url.contains("/videos/")) return loadColecao(url)

        val doc = app.get(url, referer = "$mainUrl/").document
        if (cacheFontes.size > 30) cacheFontes.clear()
        cacheFontes[url] = System.currentTimeMillis() to doc.fontesDeVideo()

        fun meta(p: String) = doc.selectFirst("meta[property='$p']")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }
        fun textos(sel: String) = doc.select(sel).map { it.text().trim() }.filter { it.isNotBlank() }.distinct()

        val canal = doc.selectFirst(".block-details a.btn_sponsor")?.text()?.trim()?.takeIf { it.isNotBlank() }
        val rede = doc.selectFirst(".block-details a.btn_sponsor_group")?.text()?.trim()?.takeIf { it.isNotBlank() }
        val atores = textos(".block-details a.btn_model")
        val categorias = textos(".block-details a.btn_tag")   // inclui as escondidas (classe "hidden")

        val tituloOriginal = meta("og:title") ?: doc.selectFirst("h1")?.text()?.trim() ?: "Sem título"
        val titulo = montaTitulo(tituloOriginal, canal, atores)

        // O Kototoro só mostra "tags" como chips: atrizes, depois estúdio/rede, depois categorias
        val chips = (atores + listOfNotNull(canal, rede) + categorias).distinct()

        val ano = meta("video:release_date")?.take(4)?.toIntOrNull()
        val minutos = meta("video:duration")?.toIntOrNull()?.let { (it + 30) / 60 }

        val likes = doc.selectFirst(".rate-like + .count")?.text()?.filter { it.isDigit() }?.toIntOrNull()
        val dislikes = doc.selectFirst(".rate-dislike + .count")?.text()?.filter { it.isDigit() }?.toIntOrNull()
        val nota = if (likes != null && dislikes != null && likes + dislikes > 0)
            (likes * 10f / (likes + dislikes)).toString() else null

        val plot = listOfNotNull(
            canal?.let { "Estúdio: $it" + (rede?.let { r -> " ($r)" } ?: "") },
            atores.takeIf { it.isNotEmpty() }?.let { "Elenco: ${it.joinToString(", ")}" },
        ).joinToString("\n").ifBlank { null }

        val relacionados = doc.select("#list_videos_related_videos_items div.item").mapNotNull { it.paraCard() }

        return newMovieLoadResponse(titulo, url, TvType.NSFW, url) {
            this.posterUrl       = meta("og:image") ?: doc.selectFirst("video[poster]")?.attr("poster")
            this.year            = ano
            this.plot            = plot
            this.tags            = chips
            this.recommendations = relacionados
            this.score           = Score.from10(nota)
            if (minutos != null) this.duration = minutos
            addActors(atores)
        }
    }

    // Atriz / estúdio / rede / categoria aberto como "série": cada vídeo vira um episódio
    private val maxPaginasColecao = 5

    private suspend fun loadColecao(url: String): LoadResponse {
        val caminho = url.substringBefore("?").removePrefix(mainUrl).trim('/')
            .replace(Regex("""^[a-z]{2}/"""), "")      // tira o /pt/, /fr/... se tiver
        val primeira = lista(caminho, "post_date", 1)
        val demais = if (primeira.temProxima) {
            (2..maxPaginasColecao).toList().amap { p ->
                try { lista(caminho, "post_date", p).itens } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            }.flatten()
        } else emptyList()
        val videos = (primeira.itens + demais).distinctBy { it.url }

        val episodios = videos.mapIndexed { i, v ->
            newEpisode(v.url) {
                this.name = v.name
                this.posterUrl = v.posterUrl
                this.episode = i + 1
            }
        }
        val nome = caminho.substringAfterLast('/').replace('-', ' ')
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

        return newTvSeriesLoadResponse(nome, url, TvType.NSFW, episodios) {
            this.posterUrl = videos.firstOrNull()?.posterUrl
            this.plot = "${videos.size} vídeos mais recentes"
        }
    }

    // ================================================================ links

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val agora = System.currentTimeMillis()
        val doCache = cacheFontes[data]?.takeIf { agora - it.first < validadeFontes }?.second
        val fontes = doCache?.takeIf { it.isNotEmpty() }
            ?: app.get(data, referer = "$mainUrl/").document.fontesDeVideo()
        if (fontes.isEmpty()) return false

        // O link get_file é preso ao IP de quem abriu a página (o próprio celular) e redireciona para o
        // servidor de vídeo com um link que vale 1 hora. Resolve o redirecionamento só com HEAD.
        fontes.amap { fonte ->
            val finalUrl = try {
                app.head(fonte.url, referer = data, allowRedirects = true).url
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d("FPV", "HEAD falhou pra ${fonte.label}, usando a URL original: ${e.message}")
                fonte.url
            }
            val ehM3u8 = finalUrl.substringBefore("?").trimEnd('/').endsWith(".m3u8")
            callback.invoke(
                newExtractorLink(
                    source = "FPV",
                    name = "FPV ${fonte.label}".trim(),
                    url = finalUrl,
                    type = if (ehM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = data
                    this.quality = getQualityFromName(fonte.label)
                }
            )
        }
        return true
    }
}
