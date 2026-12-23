// Baseado no PerverZijaExtractor da extensão PerverZija de @Kraptor123 (repo Kraptor123/Cs-GizliKeyif).
package com.fpvplus.perverzijaplus

import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest

// O player XtremeStream entrega o vídeo em HLS criptografado (AES-128), mas sem um arquivo de playlist:
// o player do site (ftk_engine.js) lê um token na página do iframe e pede ao proto_api.php a chave de 16 bytes
// e o "manifest" (durações dos pedaços + servidores CDN), embaralhado com XOR de SHA-256("M|<id>|<token>").
// Pedaço i na qualidade q:  https://<cdn[i % n]>/cdn/down/<id>/<q>_enc/<q><i>.html  (AES-CBC, IV = número do pedaço)
// Aqui montamos uma playlist HLS normal com #EXT-X-KEY e servimos a playlist e a chave pelo LocalResourceServer.
// Se a página ainda tiver o formato antigo (m3u8_loader_url + video_id), usa ele direto.
open class PerverZijaExtractor : ExtractorApi() {
    override var name = "PerverZija+"
    override var mainUrl = "https://pervl2.xtremestream.xyz"
    override val requiresReferer = true

    private val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36"

    /** O que aconteceu em cada passo (vai para o log e, se o vídeo não abrir, aparece na tela). */
    val diag = StringBuilder()

    private fun nota(s: String) {
        Log.d("PVZ", s)
        diag.append(s.take(160)).append(" | ")
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        nota("url = $url")
        try {
            resolve(url, referer, callback)
        } catch (e: Throwable) {
            nota("failed: ${e::class.java.name}: ${e.message}")
        }
    }

    private suspend fun resolve(url: String, referer: String?, callback: (ExtractorLink) -> Unit) {
        val uri = URI(url)
        val origin = "${uri.scheme}://${uri.host}"

        val page = app.get(url, referer = referer ?: "https://tube.perverzija.com/", headers = mapOf("User-Agent" to userAgent)).text
        nota("player ${page.length} letras, antigo=${page.contains("m3u8_loader_url")}, ftk=${page.contains("XSFTK.boot")}")
        val loader  = Regex("""m3u8_loader_url\s*=\s*`([^`]+)`""").find(page)?.groupValues?.get(1)
        val plainId = Regex("""video_id\s*=\s*`([^`]+)`""").find(page)?.groupValues?.get(1)
        if (loader != null && plainId != null) {
            classico("$loader$plainId", origin, callback)
            return
        }

        val boot = Regex("""XSFTK\.boot\(\s*["']([^"']+)["']\s*,\s*["']([^"']+)["']""").find(page)
        if (boot == null) {
            nota("player token not found")
            return
        }
        val videoId = boot.groupValues[1]
        val token = boot.groupValues[2]
        nota("boot videoId = $videoId")

        fun api(op: String) = "$origin/player/proto_api.php?data=$videoId&op=$op&vt=${URLEncoder.encode(token, "UTF-8")}"
        val apiHeaders = mapOf("User-Agent" to userAgent, "Referer" to url, "X-XS-P" to "1")

        val key = app.get(api("key"), headers = apiHeaders).okhttpResponse.body.bytes()
        val raw = app.get(api("manifest"), headers = apiHeaders).okhttpResponse.body.bytes()

        nota("key = ${key.size} bytes, manifest = ${raw.size} bytes")
        val mask = MessageDigest.getInstance("SHA-256").digest("M|$videoId|$token".toByteArray())
        val manifest = JSONObject(String(ByteArray(raw.size) { (raw[it].toInt() xor mask[it % mask.size].toInt()).toByte() }))

        val cdn = manifest.opt("cdn")
        val hosts: List<String> = when (cdn) {
            is JSONObject -> cdn.keys().asSequence().sortedBy { it.toIntOrNull() ?: 0 }.map { cdn.getString(it) }.toList()
            is JSONArray -> (0 until cdn.length()).map { cdn.getString(it) }
            else -> emptyList()
        }
        if (hosts.isEmpty()) {
            nota("CDN list not found")
            return
        }

        nota("cdn hosts = ${hosts.size}, qualities = ${manifest.keys().asSequence().toList()}")
        val keyUri = LocalResourceServer.register(key, "application/octet-stream", "key")
        val headers = mapOf("User-Agent" to userAgent, "Referer" to "$origin/", "Origin" to origin, "Accept" to "*/*")

        // Da maior qualidade para a menor: o app abre o primeiro link, então o vídeo começa na melhor qualidade
        manifest.keys().asSequence().mapNotNull { it.toIntOrNull() }.sortedDescending().forEach { q ->
            val entry = manifest.optJSONObject(q.toString()) ?: return@forEach
            val durs = entry.optJSONArray("durs") ?: return@forEach
            if (durs.length() == 0) return@forEach

            val playlist = buildString {
                append("#EXTM3U\n#EXT-X-VERSION:3\n")
                append("#EXT-X-TARGETDURATION:${entry.optInt("td", 10)}\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n")
                append("#EXT-X-KEY:METHOD=AES-128,URI=\"$keyUri\"\n")
                for (i in 0 until durs.length()) {
                    append("#EXTINF:${durs.get(i)},\nhttps://${hosts[i % hosts.size]}/cdn/down/$videoId/${q}_enc/$q$i.html\n")
                }
                append("#EXT-X-ENDLIST\n")
            }
            val playlistUri = LocalResourceServer.register(playlist.toByteArray(), "application/vnd.apple.mpegurl", "m3u8")

            nota("emit ${q}p playlist length = ${playlistUri.length}")
            callback.invoke(newExtractorLink(
                source = this.name,
                name = "${this.name} ${q}p",
                url = playlistUri,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = "$origin/"
                this.quality = q
                this.headers = headers
            })
        }
    }

    // ---------------------------------------------------------------- player antigo (m3u8_loader_url)
    // O player do app não consegue abrir as listas do xtremestream (xs1.php) direto: elas só respondem com
    // Referer do player e o app não toca esses vídeos (testado em dez/2026, também na extensão do Kraptor123).
    // Então a extensão baixa a lista principal e a lista de cada qualidade aqui mesmo (com Referer + navegador)
    // e entrega ao player cópias servidas pelo LocalResourceServer. Os pedaços do vídeo (xspcdnNN.click/....html)
    // são vídeo comum e abrem sem nada especial.
    private val rxAltura = Regex("""RESOLUTION=\d+x(\d+)""")
    private val rxUriChave = Regex("""URI="([^"]+)"""")

    private fun absoluta(base: String, u: String): String = if (u.startsWith("http")) u else URI(base).resolve(u).toString()

    private suspend fun classico(master: String, origin: String, callback: (ExtractorLink) -> Unit) {
        val cab = mapOf("User-Agent" to userAgent, "Referer" to "$origin/", "Accept" to "*/*")
        val respMaster = app.get(master, headers = cab)
        val textoMaster = respMaster.text
        nota("lista principal ${respMaster.code}, ${textoMaster.length} letras")
        if (!textoMaster.contains("#EXTM3U")) {
            nota("lista principal estranha: ${textoMaster.take(80)}")
            return
        }

        // Pares (altura, endereço da lista daquela qualidade). Se a lista já for de pedaços, usa ela mesma.
        val linhas = textoMaster.lines().map { it.trim() }
        val variantes = ArrayList<Pair<Int, String>>()
        for ((i, l) in linhas.withIndex()) {
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val u = linhas.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
            variantes.add((rxAltura.find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0) to absoluta(master, u))
        }
        if (variantes.isEmpty()) variantes.add(0 to master)

        val cabPedacos = mapOf("User-Agent" to userAgent, "Referer" to "$origin/", "Origin" to origin, "Accept" to "*/*")
        for ((altura, url) in variantes.distinctBy { it.first }.sortedByDescending { it.first }) {
            try {
                val texto = if (url == master) textoMaster else app.get(url, headers = cab).let { r ->
                    nota("lista ${altura}p ${r.code}")
                    r.text
                }
                if (!texto.contains("#EXTINF")) { nota("lista ${altura}p sem pedaços: ${texto.take(60)}"); continue }
                // Pedaços com endereço completo; chave (se houver) servida localmente
                val lista = StringBuilder()
                for (linha in texto.lines()) {
                    val l = linha.trim()
                    val saida = when {
                        l.isBlank() -> l
                        l.startsWith("#EXT-X-KEY") -> {
                            val uri = rxUriChave.find(l)?.groupValues?.get(1)
                            if (uri == null || uri.startsWith("http://127.0.0.1")) l
                            else {
                                val chave = app.get(absoluta(url, uri), headers = cab).okhttpResponse.body.bytes()
                                l.replace(uri, LocalResourceServer.register(chave, "application/octet-stream", "key"))
                            }
                        }
                        l.startsWith("#") -> l
                        else -> absoluta(url, l)
                    }
                    lista.append(saida).append('\n')
                }
                val local = LocalResourceServer.register(lista.toString().toByteArray(), "application/vnd.apple.mpegurl", "m3u8")
                callback.invoke(newExtractorLink(
                    source = this.name,
                    name = if (altura > 0) "${this.name} ${altura}p" else this.name,
                    url = local,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = "$origin/"
                    if (altura > 0) this.quality = altura
                    this.headers = cabPedacos
                })
            } catch (e: Throwable) {
                if (e is kotlin.coroutines.cancellation.CancellationException) throw e
                nota("qualidade ${altura}p falhou: ${e.message}")
            }
        }
    }
}
