package org.maun.messenger

/**
 * Experimental target selection for a future client-side fan-out. Not wired
 * to messaging. The caller MUST first authenticate each device and verify
 * registry freshness; this class cannot detect a forged, incomplete or stale
 * registry. It does not encrypt or send anything.
 */
object MultiDeviceFanout {
    const val MAX_DEVICES_PER_ACCOUNT = 64

    data class Device(val id: String, val active: Boolean)
    data class Target(val accountId: String, val deviceId: String)

    /**
     * Selects active recipient devices and this account's other active devices.
     * Refuses malformed, ambiguous, empty-recipient or missing-sender inputs;
     * never silently makes a partial list from one of these inputs.
     * IDs use lower-case hexadecimal, as in the candidate authorization format.
     */
    fun targets(
        selfAccount: String,
        senderDevice: String,
        ownDevices: List<Device>,
        recipientAccount: String,
        recipientDevices: List<Device>,
    ): List<Target> {
        require(accountId(selfAccount) && accountId(recipientAccount) && selfAccount != recipientAccount)
        require(deviceId(senderDevice))
        validate(ownDevices)
        validate(recipientDevices)
        require(ownDevices.any { it.id == senderDevice && it.active }) { "sender device is not active" }
        require(recipientDevices.any { it.active }) { "recipient has no active devices" }

        return recipientDevices.asSequence().filter { it.active }.map { Target(recipientAccount, it.id) }
            .plus(ownDevices.asSequence().filter { it.active && it.id != senderDevice }.map { Target(selfAccount, it.id) })
            .sortedWith(compareBy(Target::accountId, Target::deviceId))
            .toList()
    }

    private fun validate(devices: List<Device>) {
        require(devices.size <= MAX_DEVICES_PER_ACCOUNT) { "too many devices" }
        val seen = HashSet<String>()
        for (device in devices) {
            require(deviceId(device.id) && seen.add(device.id)) { "invalid or duplicate device" }
        }
    }

    private fun accountId(id: String) = id.length == 64 && id.all(::lowerHex)
    private fun deviceId(id: String) = id.length == 32 && id.all(::lowerHex)
    private fun lowerHex(c: Char) = c in '0'..'9' || c in 'a'..'f'
}
