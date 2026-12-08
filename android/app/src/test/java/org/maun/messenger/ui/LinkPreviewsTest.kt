package org.maun.messenger.ui

import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewsTest {
    @Test fun `only safe https host URLs are eligible`() {
        assertNotNull(previewUrl("https://example.org/path#fragment"))
        assertNotNull(previewUrl("http://example.org/"))
        assertNull(previewUrl("https://user:password@example.org/"))
        assertNull(previewUrl("https://example.org:8443/"))
        assertNull(previewUrl("https://127.0.0.1/"))
        assertNull(previewUrl("https://router.local/"))
        assertNull(previewUrl("https://[::1]/"))
    }

    @Test fun `metadata falls back to standard twitter and relative icons`() {
        val page = "https://example.org/final/page".toHttpUrl()
        val plain = parsePreviewMetadata("""<title>Title</title><meta name="description" content="Summary"><link rel="icon" href="../icon.png">""", page)
        assertEquals("Title", plain.title)
        assertEquals("Summary", plain.description)
        assertEquals("https://example.org/icon.png", plain.imageUrl.toString())
        val twitter = parsePreviewMetadata("""<base href="/assets/"><meta name="twitter:title" content="Card"><meta name="twitter:description" content="Details"><meta name="twitter:image" content="cover.png">""", page)
        assertEquals("Card", twitter.title)
        assertEquals("Details", twitter.description)
        assertEquals("https://example.org/assets/cover.png", twitter.imageUrl.toString())
        val og = parsePreviewMetadata("""<meta property="og:title" content="OG"><meta property="og:description" content="Description"><meta property="og:image" content="/og.png">""", page)
        assertEquals("OG", og.title)
        assertEquals("https://example.org/og.png", og.imageUrl.toString())
    }

    @Test fun `private and special addresses are never fetched`() {
        for (ip in listOf("127.0.0.1", "10.1.2.3", "192.168.1.1", "169.254.169.254", "100.64.0.1", "::1", "fc00::1", "2002::1")) {
            assertFalse(ip, publicPreviewAddress(InetAddress.getByName(ip)))
        }
        assertTrue(publicPreviewAddress(InetAddress.getByName("8.8.8.8")))
    }
}
