package com.homelab.deskcam.music

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** PKCE helpers (RFC 7636) for the Spotify login, so no client secret is needed on the phone. */
object Pkce {
    private const val CHARSET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private val random = SecureRandom()

    /** A random code verifier: 43–128 unreserved characters. */
    fun verifier(length: Int = 64): String {
        require(length in 43..128)
        return buildString(length) { repeat(length) { append(CHARSET[random.nextInt(CHARSET.length)]) } }
    }

    /** S256 challenge: base64url(SHA-256(verifier)) without padding. */
    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    /** Random value checked on the login callback, to reject callbacks we did not start. */
    fun state(): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
