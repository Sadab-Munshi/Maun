package org.maun.messenger.ui

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewsTest {
    @Test fun `only safe https host URLs are eligible`() {
        assertNotNull(previewUrl("https://example.org/path#fragment"))
        assertNull(previewUrl("http://example.org/"))
        assertNull(previewUrl("https://user:password@example.org/"))
        assertNull(previewUrl("https://example.org:8443/"))
        assertNull(previewUrl("https://127.0.0.1/"))
        assertNull(previewUrl("https://router.local/"))
        assertNull(previewUrl("https://[::1]/"))
    }

    @Test fun `private and special addresses are never fetched`() {
        for (ip in listOf("127.0.0.1", "10.1.2.3", "192.168.1.1", "169.254.169.254", "100.64.0.1", "::1", "fc00::1", "2002::1")) {
            assertFalse(ip, publicPreviewAddress(InetAddress.getByName(ip)))
        }
        assertTrue(publicPreviewAddress(InetAddress.getByName("8.8.8.8")))
    }
}
