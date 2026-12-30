package com.example.webrtc

/**
 * ============================================================================
 *  TURN SERVER CONFIGURATION
 * ============================================================================
 *
 *  Active Metered.ca Global Relay STUN & TURN ICE servers used by WebRTC so
 *  two Android phones can connect reliably even across strict 4G/5G networks.
 */
object TurnConfig {

    // Additional STUN server provided by your TURN relay provider
    val EXTRA_STUN_URLS: List<String> = listOf(
        "stun:stun.relay.metered.ca:80",
    )

    // Primary TURN server URL
    const val TURN_URL: String = "turn:global.relay.metered.ca:80"

    // Additional TURN fallback URLs (TCP and TLS/443 for restrictive mobile networks)
    val TURN_URLS: List<String> = listOf(
        TURN_URL,
        "turn:global.relay.metered.ca:80?transport=tcp",
        "turn:global.relay.metered.ca:443",
        "turns:global.relay.metered.ca:443?transport=tcp",
    )

    // Your TURN username
    const val TURN_USERNAME: String = "a289e9189d297129804a1ecf"

    // Your TURN credential / password
    const val TURN_CREDENTIAL: String = "Mv3eTuGjcO+8Cf0U"

    /**
     * Returns true only when real, non-blank TURN url(s), username, and credential
     * have been filled in.
     */
    val isConfigured: Boolean
        get() = configuredUrls().isNotEmpty() &&
            isRealValue(TURN_USERNAME) &&
            isRealValue(TURN_CREDENTIAL)

    /**
     * Returns the list of configured TURN URLs when real credentials are present.
     */
    fun configuredUrls(): List<String> {
        if (!isRealValue(TURN_USERNAME) || !isRealValue(TURN_CREDENTIAL)) return emptyList()
        return TURN_URLS
            .map { it.trim() }
            .filter { isRealValue(it) }
            .distinct()
    }

    private fun isRealValue(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        val upper = trimmed.uppercase()
        return !upper.startsWith("YOUR_") &&
            !upper.contains("REPLACE_ME") &&
            !upper.contains("PLACEHOLDER")
    }
}
