package com.fpvplus.perverzijaplus

import com.lagradost.api.Log
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.net.URI
import java.net.URLEncoder

// Alguns vídeos do PerverZija usam o player PeePlayer (peeplayer.com / peestream.com) em vez do XtremeStream.
// A página do player (https://peeplayer.com/e/<código>) traz o número do vídeo (MSG_ID) e um token (STOK, vale ~3 h).
// O player do navegador baixa os pedaços com uma troca de chaves complicada, mas o site também oferece uma lista
// HLS comum para aparelhos sem MSE (iPhone):  <STRIM_BASE>/m/<MSG_ID>/native.m3u8?t=<STOK>
// Essa lista tem #EXT-X-KEY AES-128 (chave de 16 bytes, IV zero) e pedaços .ts normais (testado em dez/2026).
// Como no XtremeStream, a lista e a chave são baixadas aqui e servidas ao app pelo LocalResourceServer.
// Detalhe: se a página do player for aberta como página "solta" (não dentro de um iframe), o site manda para a
// página inicial do peestream. Por isso o pedido diz que é um iframe (Sec-Fetch-Dest) e vem do PerverZija.
class PeePlayerExtractor {
    private val nome = "PerverZija+ PeePlayer"
    private val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36"

    /** O que aconteceu em cada passo (vai para o log e, se o vídeo não abrir, aparece na tela). */
    val diag = StringBuilder()

    private fun nota(s: String) {
        Log.d("PVZ-PEE", s)
        diag.append(s.take(160)).append(" | ")
    }

    suspend fun extrair(url: String, referer: String, callback: (ExtractorLink) -> Unit) {
        nota("url = $url")
        try {
            resolve(url, referer, callback)
        } catch (e: Throwable) {
            nota("falhou: ${e::class.java.simpleName}: ${e.message}")
        }
    }

    private val rxStok = Regex("""var\s+STOK\s*=\s*"([^"]+)"""")
    private val rxMsg = Regex("""var\s+MSG_ID\s*=\s*(\d+)""")
    private val rxBase = Regex("""var\s+STRIM_BASE\s*=\s*"(https?://[^"]+)"""")
    private val rxAltura = Regex("""RESOLUTION=\d+x(\d+)""")
    private val rxUriChave = Regex("""URI="([^"]+)"""")

    private fun origemDe(u: String): String = URI(u).let { "${it.scheme}://${it.host}" }
    private fun absoluta(base: String, u: String): String = if (u.startsWith("http")) u else URI(base).resolve(u).toString()

    private suspend fun resolve(url: String, referer: String, callback: (ExtractorLink) -> Unit) {
        val resposta = app.get(
            url, referer = referer,
            headers = mapOf(
                "User-Agent" to userAgent,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Sec-Fetch-Dest" to "iframe",
                "Sec-Fetch-Mode" to "navigate",
                "Sec-Fetch-Site" to "cross-site",
                "Upgrade-Insecure-Requests" to "1"
            )
        )
        val html = resposta.text
        val final = resposta.okhttpResponse.request.url.toString()
        val stok = rxStok.find(html)?.groupValues?.get(1)
        val msg = rxMsg.find(html)?.groupValues?.get(1)
        nota("página ${html.length} letras em ${final.take(60)}, token=${stok != null}, vídeo=$msg")
        if (stok == null || msg == null) {
            nota("não achei o token do PeePlayer (o site pode ter mandado para a página inicial)")
            return
        }
        val origem = origemDe(final)
        val base = rxBase.find(html)?.groupValues?.get(1)?.trimEnd('/') ?: origem
        val t = URLEncoder.encode(stok, "UTF-8")
        val cabecalhos = mapOf("User-Agent" to userAgent, "Referer" to "$origem/", "Origin" to origem, "Accept" to "*/*")

        // Só para saber a altura do vídeo (a lista "master" diz RESOLUTION=1280x720); se falhar, segue sem.
        val altura = try {
            rxAltura.find(app.get("$base/m/$msg/master.m3u8?t=$t&aud=eng", headers = cabecalhos).text)
                ?.groupValues?.get(1)?.toIntOrNull()
        } catch (e: Throwable) { null }

        val endereco = "$base/m/$msg/native.m3u8?t=$t"
        val lista = app.get(endereco, headers = cabecalhos).text
        nota("lista nativa ${lista.length} letras, altura=$altura")
        if (!lista.trimStart().startsWith("#EXTM3U")) {
            nota("lista inválida: ${lista.take(80)}")
            return
        }

        // Chaves baixadas aqui (com Referer/Origin do player) e servidas localmente; pedaços com endereço completo.
        val chaves = HashMap<String, String>()
        val saida = StringBuilder()
        for (linha in lista.lines()) {
            val l = linha.trim()
            when {
                l.startsWith("#EXT-X-KEY") -> {
                    val uriChave = rxUriChave.find(l)?.groupValues?.get(1)
                    if (uriChave == null) { saida.append(l).append('\n'); continue }
                    val completa = absoluta(endereco, uriChave)
                    val local = chaves[completa] ?: run {
                        val bytes = app.get(completa, headers = cabecalhos).okhttpResponse.body.bytes()
                        if (bytes.size != 16) {
                            nota("chave com ${bytes.size} bytes: ${String(bytes).take(40)}")
                            return
                        }
                        LocalResourceServer.register(bytes, "application/octet-stream", "key").also { chaves[completa] = it }
                    }
                    saida.append(l.replace(uriChave, local)).append('\n')
                }
                l.isEmpty() -> {}
                l.startsWith("#") -> saida.append(l).append('\n')
                else -> saida.append(absoluta(endereco, l)).append('\n')
            }
        }
        val playlistUri = LocalResourceServer.register(saida.toString().toByteArray(), "application/vnd.apple.mpegurl", "m3u8")
        nota("entregando ${altura ?: "?"}p, chaves=${chaves.size}")

        callback.invoke(newExtractorLink(
            source = nome,
            name = if (altura != null) "$nome ${altura}p" else nome,
            url = playlistUri,
            type = ExtractorLinkType.M3U8
        ) {
            this.referer = "$origem/"
            this.quality = altura ?: Qualities.Unknown.value
            this.headers = cabecalhos
        })
    }
}
