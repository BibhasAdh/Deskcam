package com.homelab.deskcam.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** The one Spotify Web API call DeskCam needs: what is the account playing right now (on any device)? */
object SpotifyApi {
    private const val URL = "https://api.spotify.com/v1/me/player/currently-playing?additional_types=episode"

    sealed interface Result {
        data class Playing(val track: NowPlaying) : Result
        data object Nothing : Result
        data object SignedOut : Result
        data class RateLimited(val retryAfterSec: Long) : Result
    }

    @Throws(IOException::class)
    suspend fun currentlyPlaying(): Result = withContext(Dispatchers.IO) {
        var token = SpotifyAuth.validToken() ?: return@withContext Result.SignedOut
        var res = Http.request(URL, headers = mapOf("Authorization" to "Bearer $token"))
        if (res.code == 401) {
            token = SpotifyAuth.validToken(forceRefresh = true) ?: return@withContext Result.SignedOut
            res = Http.request(URL, headers = mapOf("Authorization" to "Bearer $token"))
        }
        when (res.code) {
            200 -> SpotifyParse.nowPlaying(res.body, System.currentTimeMillis())
                ?.let { Result.Playing(it) } ?: Result.Nothing
            204 -> Result.Nothing
            429 -> Result.RateLimited(res.header("Retry-After")?.toLongOrNull() ?: 30)
            401, 403 -> throw RefusedException(res.code, res.body)
            else -> throw IOException("Spotify HTTP ${res.code}")
        }
    }

    /** Spotify understood the request but won't allow it; retrying won't help until something is changed. */
    class RefusedException(val code: Int, val body: String) :
        IOException("Spotify refused the request (HTTP $code): ${body.take(300)}") {
        /** A user-facing explanation of the most common causes. */
        val friendly: String
            get() {
                val b = body.lowercase()
                return when {
                    "registered" in b || "user management" in b ->
                        "Your Spotify account isn't added to your Spotify app. On developer.spotify.com open the app → " +
                            "User Management and add the name and email of the Spotify account you log in with."
                    "premium" in b ->
                        "Spotify requires the account that owns your developer app to have Premium. " +
                            "If Premium was just added, it can take a few hours to start working."
                    else -> "Spotify refused access (HTTP $code)" +
                        (SpotifyParse.error(body) ?: body.trim().take(160)).let { if (it.isNotBlank()) ": $it" else "" }
                }
            }
    }
}
