package com.homelab.deskcam.music

import android.util.Log
import com.homelab.deskcam.data.MusicSource
import com.homelab.deskcam.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tracks what's playing, from the selected [MusicSource], while the app is visible, and loads
 * lyrics and album art when the track changes. Nothing runs while DeskCam is in the background.
 *
 * - [MusicSource.PC]: listens on port [PcLinkServer.DEFAULT_PORT] for the PC script's updates.
 * - [MusicSource.SPOTIFY]: polls the Spotify Web API.
 */
object NowPlayingController {
    private const val TAG = "NowPlaying"

    /** With no update from the PC for this long, the PC is treated as gone (script stopped, PC asleep). */
    private const val PC_STALE_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<MusicState>(MusicState.Idle)
    val state: StateFlow<MusicState> = _state.asStateFlow()

    private val _pcLastSeen = MutableStateFlow(0L)

    /** When the PC script last sent an update (epoch ms), or 0 if not since the app started. */
    val pcLastSeen: StateFlow<Long> = _pcLastSeen.asStateFlow()

    private var runJob: Job? = null
    private var extrasJob: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val source: MusicSource get() = SettingsRepository.settings.value.musicSource

    /** Set by the Music face while it is on screen, to poll Spotify more often. */
    @Volatile
    var fastPolling = false
        set(value) {
            val changed = field != value
            field = value
            if (changed && value) poke()
        }

    private var appContext: android.content.Context? = null

    fun init(context: android.content.Context) {
        appContext = context.applicationContext
    }

    init {
        // React to Spotify logins and logouts right away.
        scope.launch {
            SpotifyAuth.connected.drop(1).collect { connected ->
                if (source != MusicSource.SPOTIFY) return@collect
                if (!connected) clear(MusicState.Disconnected)
                poke()
            }
        }
    }

    /** Called when the app becomes visible. */
    @Synchronized
    fun start() {
        if (runJob?.isActive == true) return
        runJob = scope.launch {
            SettingsRepository.settings.map { it.musicSource }.distinctUntilChanged().collectLatest { src ->
                clear(MusicState.Idle)
                when (src) {
                    MusicSource.PC -> pcLoop()
                    MusicSource.SPOTIFY -> spotifyLoop()
                }
            }
        }
    }

    /** Called when the app goes to the background. */
    @Synchronized
    fun stop() {
        runJob?.cancel()
        runJob = null
    }

    /** Poll now instead of waiting for the next interval. */
    fun poke() {
        wake.trySend(Unit)
    }

    private fun clear(to: MusicState) {
        extrasJob?.cancel()
        _state.value = to
    }

    // ---------------- Windows PC ----------------

    private suspend fun pcLoop() {
        val server = PcLinkServer(
            PcLinkServer.DEFAULT_PORT,
            key = { SettingsRepository.settings.value.pcKey },
            onUpdate = ::onPcUpdate,
            context = appContext,
        )
        try {
            try {
                server.start()
            } catch (e: Exception) {
                Log.w(TAG, "PC link failed to start: ${e.message}")
                clear(MusicState.Problem("Can't listen for the PC on port ${PcLinkServer.DEFAULT_PORT}: ${e.message}"))
                awaitCancellation()
            }
            Log.i(TAG, "Listening for the PC script on port ${server.boundPort}")
            while (true) {
                delay(2_000)
                val last = _pcLastSeen.value
                if (_state.value is MusicState.Playing && System.currentTimeMillis() - last > PC_STALE_MS) {
                    clear(MusicState.Idle)
                }
            }
        } finally {
            server.stop()
        }
    }

    /** Handles one update from the PC script; returns true if the phone still needs the album art. */
    @Synchronized
    private fun onPcUpdate(u: PcUpdate): Boolean {
        if (source != MusicSource.PC) return false
        _pcLastSeen.value = System.currentTimeMillis()
        val track = u.track
        if (track == null) {
            if (_state.value !is MusicState.Idle) clear(MusicState.Idle)
            return false
        }
        onTrack(track)
        u.art?.let { bytes ->
            val img = runCatching { ArtCache.decode(bytes) }.onFailure { Log.w(TAG, "PC art decode failed", it) }.getOrNull()
            Log.i(TAG, "PC art: ${bytes.size} bytes, decoded=${img != null}")
            if (img != null) update(track.id) { it.copy(art = img) }
        }
        val cur = _state.value as? MusicState.Playing
        return cur != null && cur.track.id == track.id && cur.art == null
    }

    // ---------------- Spotify ----------------

    private suspend fun spotifyLoop() = coroutineScope {
        var failures = 0
        while (isActive) {
            val waitMs: Long = if (!SpotifyAuth.connected.value) {
                clear(MusicState.Disconnected)
                Long.MAX_VALUE
            } else {
                try {
                    val next = when (val r = SpotifyApi.currentlyPlaying()) {
                        is SpotifyApi.Result.Playing -> {
                            onTrack(r.track)
                            nextInterval(r.track)
                        }
                        SpotifyApi.Result.Nothing -> {
                            clear(MusicState.Idle)
                            20_000L
                        }
                        SpotifyApi.Result.SignedOut -> Long.MAX_VALUE
                        is SpotifyApi.Result.RateLimited -> r.retryAfterSec.coerceIn(1, 600) * 1000
                    }
                    failures = 0
                    next
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w(TAG, "Polling Spotify failed: ${e.message}")
                    failures++
                    if (e is SpotifyApi.RefusedException) {
                        // A setup problem: say so instead of looking disconnected or stale.
                        clear(MusicState.Problem(e.friendly))
                    } else if (_state.value !is MusicState.Playing && _state.value !is MusicState.Idle) {
                        clear(MusicState.Problem("Can't reach Spotify: ${e.message ?: "network error"}"))
                    }
                    // Keep showing the last known state; back off on repeated failures.
                    (5_000L shl failures.coerceAtMost(4)).coerceAtMost(60_000)
                }
            }
            withTimeoutOrNull(waitMs) { wake.receive() }
        }
    }

    private fun nextInterval(t: NowPlaying): Long {
        val base = if (fastPolling) 3_000L else 8_000L
        if (!t.isPlaying || t.durationMs <= 0) return base
        // Poll again just after the track should end, so the next song shows up quickly.
        val toEnd = t.durationMs - t.progressMs + 500
        return minOf(base, toEnd.coerceAtLeast(1_000))
    }

    // ---------------- Shared ----------------

    /** Shows [t] as if a source reported it. Used only by the debug-build preview receiver. */
    internal fun preview(t: NowPlaying) = onTrack(t)

    private fun onTrack(t: NowPlaying) {
        val prev = _state.value as? MusicState.Playing
        if (prev != null && prev.track.id == t.id) {
            _state.value = prev.copy(track = t)
            return
        }
        _state.value = MusicState.Playing(t, lyrics = null, art = null)
        extrasJob?.cancel()
        extrasJob = scope.launch {
            launch {
                val lyrics = runCatching { LyricsRepository.lyricsFor(t) }
                    .onFailure { Log.w(TAG, "Lyrics failed: ${it.message}") }
                    .getOrDefault(Lyrics.None)
                update(t.id) { it.copy(lyrics = lyrics) }
            }
            launch {
                val art = t.artUrl?.let { url ->
                    runCatching { ArtCache.load(url) }.onFailure { Log.w(TAG, "Art failed: ${it.message}") }.getOrNull()
                }
                if (art != null) update(t.id) { it.copy(art = art) }
            }
            if (SettingsRepository.settings.value.motionArtwork) {
                launch {
                    val video = runCatching { MotionArtwork.videoFor(t) }
                        .onFailure { Log.w(TAG, "Motion artwork failed: ${it.message}") }
                        .getOrNull()
                    if (video != null) update(t.id) { it.copy(motion = video) }
                }
            }
        }
    }

    /** Applies [f] only if the same track is still showing. */
    private fun update(id: String, f: (MusicState.Playing) -> MusicState.Playing) {
        while (true) {
            val cur = _state.value as? MusicState.Playing ?: return
            if (cur.track.id != id) return
            if (_state.compareAndSet(cur, f(cur))) return
        }
    }
}
