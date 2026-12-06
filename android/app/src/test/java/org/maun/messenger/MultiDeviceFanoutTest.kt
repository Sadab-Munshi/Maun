package org.maun.messenger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MultiDeviceFanoutTest {
    private val self = "a".repeat(64)
    private val peer = "b".repeat(64)
    private val sender = "1".repeat(32)
    private val other = "2".repeat(32)
    private val target = "3".repeat(32)
    private val revoked = "4".repeat(32)
    private fun device(id: String, active: Boolean = true) = MultiDeviceFanout.Device(id, active)

    @Test
    fun `selects recipient and other active own devices in deterministic order`() {
        val result = MultiDeviceFanout.targets(
            self, sender, listOf(device(other), device(revoked, false), device(sender)),
            peer, listOf(device(target), device(revoked, false)),
        )
        assertEquals(listOf(MultiDeviceFanout.Target(self, other), MultiDeviceFanout.Target(peer, target)), result)
    }

    @Test
    fun `the same device id in different accounts is not a duplicate`() {
        val result = MultiDeviceFanout.targets(self, sender, listOf(device(sender)), peer, listOf(device(sender)))
        assertEquals(listOf(MultiDeviceFanout.Target(peer, sender)), result)
    }

    @Test
    fun `refuses ambiguous devices even if a duplicate is inactive`() {
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender)), peer, listOf(device(target), device(target, false)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender), device(sender, false)), peer, listOf(device(target)))
        }
    }

    @Test
    fun `refuses absent or revoked sender and empty active recipient`() {
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender, false)), peer, listOf(device(target)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(other)), peer, listOf(device(target)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender)), peer, listOf(device(target, false)))
        }
    }

    @Test
    fun `refuses malformed ids and oversized lists`() {
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self.uppercase(), sender, listOf(device(sender)), peer, listOf(device(target)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender)), self, listOf(device(target)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender)), peer, listOf(device("xyz")))
        }
        val tooMany = (0..MultiDeviceFanout.MAX_DEVICES_PER_ACCOUNT).map { device(it.toString(16).padStart(32, '0')) }
        assertThrows(IllegalArgumentException::class.java) {
            MultiDeviceFanout.targets(self, sender, listOf(device(sender)), peer, tooMany)
        }
    }
}
