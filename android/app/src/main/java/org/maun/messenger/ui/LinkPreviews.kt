package org.maun.messenger.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import org.jsoup.Jsoup
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

internal data class LinkPreview(val title: String, val description: String, val domain: String, val image: Bitmap?)

/** Only public HTTPS hosts, no credentials or nonstandard ports; message links are untrusted. */
internal fun previewUrl(value: String): HttpUrl? {
    if (value.length > 2048) return null
    val url = value.toHttpUrlOrNull() ?: return null
    if (url.scheme != "https" || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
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
    // Only globally routed IPv6 unicast; exclude documentation and translation prefixes.
    return b.size == 16 && b[0] in 0x20..0x3f &&
        !(b[0] == 0x20 && b[1] == 0x02) &&
        !(b[0] == 0x20 && b[1] == 0x01 && ((b[2] == 0x0d && b[3] == 0xb8) || (b[2] == 0 && b[3] == 0)))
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
        .connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()

    suspend fun get(link: String): LinkPreview? = withContext(Dispatchers.IO) {
        val url = previewUrl(link) ?: return@withContext null
        synchronized(cache) { cache.get(url.toString()) }?.let { return@withContext it }
        slots.withPermit {
            try {
                val html = getBytes(url, 128 * 1024, "text/html") ?: return@withPermit null
                val document = Jsoup.parse(String(html, Charsets.UTF_8), url.toString())
                fun meta(name: String) = document.selectFirst("meta[property=$name], meta[name=$name]")
                    ?.attr("content")?.trim()?.take(300).orEmpty()
                val title = meta("og:title").ifBlank { document.title().trim().take(200) }
                val description = meta("og:description")
                if (title.isBlank() && description.isBlank()) return@withPermit null
                val imageUrl = meta("og:image").takeIf { it.isNotBlank() }?.let { url.resolve(it) }?.toString()?.let(::previewUrl)
                val bitmap = imageUrl?.let { getBytes(it, 512 * 1024, "image/") }?.let { bytes ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 10000 || bounds.outHeight > 10000) null
                    else {
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 384) sample *= 2
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                }
                LinkPreview(title, description, url.host, bitmap).also { synchronized(cache) { cache.put(url.toString(), it) } }
            } catch (_: Exception) { null }
        }
    }

    private fun getBytes(initial: HttpUrl, limit: Int, type: String): ByteArray? {
        var url = initial
        repeat(4) {
            client.newCall(Request.Builder().url(url).header("Accept", if (type == "text/html") "text/html" else "image/*")
                .header("User-Agent", "Maun link preview").build()).execute().use { response ->
                if (response.code in 300..399) {
                    url = response.header("Location")?.let { url.resolve(it) }?.toString()?.let(::previewUrl) ?: return null
                } else {
                    if (!response.isSuccessful || !response.header("Content-Type").orEmpty().startsWith(type, ignoreCase = true)) return null
                    val body = response.body
                    if (body.contentLength() > limit) return null
                    val source = body.source()
                    val output = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = source.read(chunk)
                        if (n < 0) break
                        if (output.size() + n > limit) return null
                        output.write(chunk, 0, n)
                    }
                    return output.toByteArray()
                }
            }
        }
        return null
    }
}
