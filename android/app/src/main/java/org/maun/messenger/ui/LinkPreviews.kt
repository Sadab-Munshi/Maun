package org.maun.messenger.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

internal data class LinkPreview(val title: String, val description: String, val domain: String, val image: Bitmap?)
internal data class PreviewMetadata(val title: String, val description: String, val imageUrl: HttpUrl?)

/** Only standard web ports and public hosts, no credentials; message links are untrusted. */
internal fun previewUrl(value: String): HttpUrl? {
    if (value.length > 2048) return null
    val url = value.toHttpUrlOrNull() ?: return null
    if ((url.scheme == "https" && url.port != 443) || (url.scheme == "http" && url.port != 80) ||
        url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    val host = url.host
    if (!host.contains('.') || host.endsWith(".local") || host.endsWith(".localhost") || host.contains(':') ||
        host.all { it.isDigit() || it == '.' }) return null
    return url.newBuilder().fragment(null).build()
}

internal fun publicPreviewAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val b = address.address.map { it.toInt() and 255 }
    if (address is Inet4Address) {
        val (a, c) = b
        return a in 1..223 && a != 10 && a != 127 && !(a == 100 && c in 64..127) &&
            !(a == 169 && c == 254) && !(a == 172 && c in 16..31) && !(a == 192 && c in listOf(0, 168)) &&
            !(a == 198 && c in 18..19)
    }
    return b.size == 16 && b[0] in 0x20..0x3f && !(b[0] == 0x20 && b[1] == 0x02) &&
        !(b[0] == 0x20 && b[1] == 0x01 && ((b[2] == 0x0d && b[3] == 0xb8) || (b[2] == 0 && b[3] == 0)))
}

internal fun parsePreviewMetadata(html: String, page: HttpUrl): PreviewMetadata {
    val doc = Jsoup.parse(html, page.toString())
    fun meta(name: String): String = doc.selectFirst("meta[property=\"$name\"], meta[name=\"$name\"]")
        ?.attr("content")?.trim()?.take(300).orEmpty()
    val title = meta("og:title").ifBlank { meta("twitter:title") }.ifBlank { doc.title().trim().take(200) }
    val description = meta("og:description").ifBlank { meta("twitter:description") }.ifBlank { meta("description") }
    val image = meta("og:image").ifBlank { meta("twitter:image") }.ifBlank {
        doc.select("link[href]").firstOrNull { link ->
            link.attr("rel").lowercase().split(Regex("\\s+")).any { it == "icon" || it == "apple-touch-icon" || it == "apple-touch-icon-precomposed" }
        }?.attr("href").orEmpty()
    }
    // Jsoup resolves an HTML base tag against the final redirected URL.
    val base = doc.selectFirst("base[href]")?.absUrl("href")?.let(::previewUrl) ?: page
    val imageUrl = image.takeIf { it.isNotBlank() }?.let { base.resolve(it) }?.toString()?.let(::previewUrl)
    return PreviewMetadata(title, description, imageUrl)
}

internal object LinkPreviews {
    private val slots = Semaphore(3)
    private val cache = LruCache<String, LinkPreview>(32)
    private val dns = Dns { host ->
        val addresses = Dns.SYSTEM.lookup(host)
        if (addresses.isEmpty() || addresses.any { !publicPreviewAddress(it) }) throw UnknownHostException("Not a public host")
        addresses
    }
    private val client = OkHttpClient.Builder().dns(dns).proxy(Proxy.NO_PROXY)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()

    suspend fun get(account: String, link: String, read: suspend (String) -> String?, write: suspend (String, String) -> Unit): LinkPreview? = withContext(Dispatchers.IO) {
        val url = previewUrl(link) ?: return@withContext null
        val key = url.toString()
        val cacheKey = "$account:$key"
        synchronized(cache) { cache.get(cacheKey) }?.let { return@withContext it }
        slots.withPermit {
            try {
                runCatching { read(key) }.getOrNull()?.let(::decode)?.let { saved ->
                    synchronized(cache) { cache.put(cacheKey, saved) }
                    return@withPermit saved
                }
                val html = getBytes(url, 256 * 1024, "text/html", truncate = true) ?: return@withPermit null
                val meta = parsePreviewMetadata(String(html.bytes, Charsets.UTF_8), html.url)
                if (meta.title.isBlank() && meta.description.isBlank()) return@withPermit null
                val image = try { meta.imageUrl?.let { getBytes(it, 512 * 1024, "image/", truncate = false)?.bytes } }
                    catch (_: Exception) { null }
                val bitmap = image?.let(::safeBitmap)
                val result = LinkPreview(meta.title, meta.description, html.url.host, bitmap)
                synchronized(cache) { cache.put(cacheKey, result) }
                // Persist only a small resized image, inside the encrypted database.
                val compressed = bitmap?.let {
                    val out = java.io.ByteArrayOutputStream()
                    it.compress(Bitmap.CompressFormat.JPEG, 75, out)
                    out.toByteArray().takeIf { data -> data.size <= 128 * 1024 }
                }
                val json = JSONObject().put("title", result.title).put("description", result.description).put("domain", result.domain)
                if (compressed != null) json.put("image", Base64.encodeToString(compressed, Base64.NO_WRAP))
                runCatching { write(key, json.toString()) }
                result
            } catch (_: Exception) { null }
        }
    }

    private fun decode(value: String): LinkPreview? = try {
        val json = JSONObject(value)
        val title = json.optString("title").take(300)
        val description = json.optString("description").take(300)
        val domain = json.optString("domain").take(253)
        val encoded = json.optString("image")
        val image = if (encoded.length <= 180000 && encoded.isNotEmpty()) safeBitmap(Base64.decode(encoded, Base64.DEFAULT)) else null
        if (domain.isBlank() || (title.isBlank() && description.isBlank())) null else LinkPreview(title, description, domain, image)
    } catch (_: Exception) { null }

    private fun safeBitmap(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 10000 || bounds.outHeight > 10000) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 384) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private data class Result(val url: HttpUrl, val bytes: ByteArray)
    private fun getBytes(initial: HttpUrl, limit: Int, type: String, truncate: Boolean): Result? {
        var url = initial
        repeat(6) {
            client.newCall(Request.Builder().url(url).header("Accept", if (type == "text/html") "text/html,application/xhtml+xml" else "image/*")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                .build()).execute().use { response ->
                if (response.code in 300..399) {
                    url = response.header("Location")?.let { url.resolve(it) }?.toString()?.let(::previewUrl) ?: return null
                } else {
                    if (!response.isSuccessful || !response.header("Content-Type").orEmpty().startsWith(type, ignoreCase = true)) return null
                    val body = response.body
                    if (!truncate && body.contentLength() > limit) return null
                    val source = body.source()
                    val output = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = source.read(chunk)
                        if (n < 0) break
                        val remaining = limit - output.size()
                        if (n > remaining) {
                            if (!truncate) return null
                            output.write(chunk, 0, remaining)
                            break
                        }
                        output.write(chunk, 0, n)
                    }
                    return Result(url, output.toByteArray())
                }
            }
        }
        return null
    }
}
