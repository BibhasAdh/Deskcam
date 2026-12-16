package com.homelab.deskcam.music

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.homelab.deskcam.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Spotify login with Authorization Code + PKCE. Tokens are kept in app-private SharedPreferences.
 * The user registers their own Spotify app and enters its Client ID; there is no client secret.
 */
object SpotifyAuth {
    const val REDIRECT_URI = "deskcam://spotify-callback"
    private const val SCOPES = "user-read-currently-playing user-read-playback-state"
    private const val TOKEN_URL = "https://accounts.spotify.com/api/token"

    private lateinit var prefs: SharedPreferences
    private val refreshLock = Mutex()
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("spotify_auth", Context.MODE_PRIVATE)
        _connected.value = prefs.getString("refresh", null) != null
    }

    private val clientId: String get() = SettingsRepository.settings.value.spotifyClientId.trim()

    /** Starts a login: stores the PKCE verifier and state, and returns the URL to open in a browser. */
    fun beginLogin(): String? {
        val id = clientId.ifEmpty { return null }
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        prefs.edit().putString("pending_verifier", verifier).putString("pending_state", state).apply()
        return "https://accounts.spotify.com/authorize?" + Http.form(
            "client_id" to id,
            "response_type" to "code",
            "redirect_uri" to REDIRECT_URI,
            "code_challenge_method" to "S256",
            "code_challenge" to Pkce.challenge(verifier),
            "scope" to SCOPES,
            "state" to state,
        )
    }

    /** Handles `deskcam://spotify-callback?code=…&state=…`. Returns an error message, or null on success. */
    suspend fun handleCallback(uri: Uri): String? = withContext(Dispatchers.IO) {
        uri.getQueryParameter("error")?.let { return@withContext "Spotify login failed: $it" }
        val code = uri.getQueryParameter("code") ?: return@withContext "Spotify login failed: no code"
        val expected = prefs.getString("pending_state", null)
        val verifier = prefs.getString("pending_verifier", null)
        if (expected == null || verifier == null || uri.getQueryParameter("state") != expected) {
            return@withContext "Spotify login failed: unexpected callback, please try again"
        }
        prefs.edit().remove("pending_state").remove("pending_verifier").apply()
        val res = runCatching {
            Http.request(
                TOKEN_URL, "POST",
                formBody = Http.form(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to REDIRECT_URI,
                    "client_id" to clientId,
                    "code_verifier" to verifier,
                ),
            )
        }.getOrElse { return@withContext "Spotify login failed: ${it.message}" }
        val token = SpotifyParse.token(res.body)
        if (res.code != 200 || token == null) {
            return@withContext "Spotify login failed: ${SpotifyParse.error(res.body) ?: "HTTP ${res.code}"}"
        }
        store(token)
        null
    }

    fun signOut() {
        prefs.edit().clear().apply()
        _connected.value = false
    }

    /** A usable access token, refreshing it if it expires within a minute. Null if signed out. */
    suspend fun validToken(forceRefresh: Boolean = false): String? = refreshLock.withLock {
        val refresh = prefs.getString("refresh", null) ?: return null
        val access = prefs.getString("access", null)
        val expiresAt = prefs.getLong("expires_at", 0)
        if (!forceRefresh && access != null && System.currentTimeMillis() < expiresAt - 60_000) return access
        withContext(Dispatchers.IO) {
            val res = Http.request(
                TOKEN_URL, "POST",
                formBody = Http.form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId),
            )
            val token = SpotifyParse.token(res.body)
            when {
                res.code == 200 && token != null -> {
                    store(token, keepRefresh = refresh)
                    token.accessToken
                }
                // The refresh token was revoked or belongs to another Client ID: the user must log in again.
                res.code == 400 && SpotifyParse.error(res.body) in setOf("invalid_grant", "invalid_client") -> {
                    signOut()
                    null
                }
                else -> throw java.io.IOException("Token refresh failed: HTTP ${res.code}")
            }
        }
    }

    private fun store(t: SpotifyParse.Token, keepRefresh: String? = null) {
        prefs.edit()
            .putString("access", t.accessToken)
            .putLong("expires_at", System.currentTimeMillis() + t.expiresInSec * 1000)
            .putString("refresh", t.refreshToken ?: keepRefresh) // Spotify may rotate refresh tokens
            .apply()
        _connected.value = true
    }
}
