package com.example.webrtc

import org.webrtc.PeerConnection

/**
 * Centralized WebRTC ICE server and capture configuration.
 *
 * Public STUN servers are configured here. To enable TURN relaying for strict
 * mobile networks, edit [TurnConfig] in TurnConfig.kt.
 */
object WebRtcConfig {

    // Public Google STUN servers (free, no password needed)
    private val STUN_URLS: List<String> = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302",
        "stun:stun2.l.google.com:19302",
    )

    // Capture & reconnection tuning for reliable long-distance cellular mirroring
    const val MAX_CAPTURE_DIMENSION_PX = 1280
    const val CAPTURE_FPS = 24
    const val MAX_RECONNECT_ATTEMPTS = 5
    const val DISCONNECTED_GRACE_MS = 4000L
    const val RECONNECT_BACKOFF_MS = 2500L

    val hasTurnConfigured: Boolean
        get() = TurnConfig.isConfigured

    fun buildIceServers(): List<PeerConnection.IceServer> {
        val servers = mutableListOf<PeerConnection.IceServer>()

        (STUN_URLS + TurnConfig.EXTRA_STUN_URLS).distinct().forEach { url ->
            servers.add(PeerConnection.IceServer.builder(url).createIceServer())
        }

        // Only attach TURN ICE servers when real credentials are configured in TurnConfig.kt
        if (TurnConfig.isConfigured) {
            TurnConfig.configuredUrls().forEach { url ->
                servers.add(
                    PeerConnection.IceServer.builder(url)
                        .setUsername(TurnConfig.TURN_USERNAME.trim())
                        .setPassword(TurnConfig.TURN_CREDENTIAL.trim())
                        .createIceServer()
                )
            }
        }

        return servers
    }
}
