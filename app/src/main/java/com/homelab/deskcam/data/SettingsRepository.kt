package com.homelab.deskcam.data

import android.content.Context
import android.content.SharedPreferences
import com.homelab.deskcam.pomodoro.PomodoroConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Clock faces, styled after the iOS StandBy / Lock Screen look. */
enum class ClockStyle(val label: String) {
    DIGITAL("Lock Screen"),
    ANALOG("Analog"),
    FLIP("Flip"),
    MINIMAL("Thin"),
    ROUNDED("Rounded"),
    SUNLIGHT("Sunlight"),
    RINGS("Rings"),
    WORDS("Words"),
    WORLD("World"),
    WIDGETS("Widgets"),
    MUSIC("Music");

    companion object {
        /** Styles that were renamed; old saved names map to their replacements. */
        val legacy = mapOf("NEON" to ROUNDED, "SEGMENT" to SUNLIGHT, "BINARY" to WORLD, "DASHBOARD" to WIDGETS)
    }
}

enum class OrientationMode(val label: String) {
    LANDSCAPE("Landscape"),
    AUTO("Auto-rotate"),
}

/** Where the Music face gets "now playing" from. */
enum class MusicSource(val label: String) {
    PC("Windows PC"),
    SPOTIFY("Spotify account"),
}

enum class StreamResolution(val label: String, val width: Int, val height: Int) {
    P480("480p", 640, 480),
    P720("720p", 1280, 720),
    P1080("1080p", 1920, 1080),
}

data class AppSettings(
    // Display
    val aodEnabled: Boolean = true,
    val dimAtNight: Boolean = false,
    val noDimWhenPcConnected: Boolean = false, // skip night dimming while a PC is linked
    val burnInShift: Boolean = true,
    val orientation: OrientationMode = OrientationMode.LANDSCAPE,
    // Clock
    val clockStyle: ClockStyle = ClockStyle.DIGITAL,
    val use24h: Boolean = false,
    val showSeconds: Boolean = true,
    val showDate: Boolean = true,
    val accentIndex: Int = 0,
    // Camera stream
    val cameraId: String? = null, // null = default (front / selfie camera)
    val resolution: StreamResolution = StreamResolution.P720,
    val jpegQuality: Int = 70,
    val mirror: Boolean = false,
    val extraRotation: Int = 0, // 0, 90, 180, 270 – manual fix for docks / locked rotation
    val port: Int = 8080,
    // Pomodoro
    val workMin: Int = 25,
    val shortBreakMin: Int = 5,
    val longBreakMin: Int = 15,
    val sessionsBeforeLong: Int = 4,
    val autoStartNext: Boolean = false,
    val pomodoroSound: Boolean = true,
    // Music
    val musicSource: MusicSource = MusicSource.PC,
    val pcKey: String = "", // pairing key the PC script must send; generated on first start
    val spotifyClientId: String = "",
    val showNowPlayingChip: Boolean = true,
    val musicBackground: Boolean = true, // moving album-art background on the Music face
    val wordLyrics: Boolean = true, // highlight lyrics word by word
    val motionArtwork: Boolean = true, // Apple Music animated album covers, when the album has one
) {
    fun pomodoroConfig() = PomodoroConfig(
        workMin = workMin,
        shortBreakMin = shortBreakMin,
        longBreakMin = longBreakMin,
        sessionsBeforeLong = sessionsBeforeLong,
        autoStartNext = autoStartNext,
    )
}

/** Settings stored in SharedPreferences and exposed as a [StateFlow]. */
object SettingsRepository {
    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _settings.value = load(prefs)
        if (_settings.value.pcKey.isEmpty()) update { it.copy(pcKey = newPairingKey()) }
    }

    /** A short random key (no look-alike characters) that the PC script sends with each update. */
    fun newPairingKey(): String {
        val chars = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        val r = java.security.SecureRandom()
        return buildString { repeat(6) { append(chars[r.nextInt(chars.length)]) } }
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
        if (::prefs.isInitialized) save(prefs, next)
    }

    private fun load(p: SharedPreferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            aodEnabled = p.getBoolean("aod", d.aodEnabled),
            dimAtNight = p.getBoolean("dimAtNight", d.dimAtNight),
            noDimWhenPcConnected = p.getBoolean("noDimWhenPcConnected", d.noDimWhenPcConnected),
            burnInShift = p.getBoolean("burnInShift", d.burnInShift),
            orientation = enumOr(p.getString("orientation", null), d.orientation),
            clockStyle = p.getString("clockStyle", null)
                ?.let { ClockStyle.legacy[it] ?: enumOr(it, d.clockStyle) } ?: d.clockStyle,
            use24h = p.getBoolean("use24h", d.use24h),
            showSeconds = p.getBoolean("showSeconds", d.showSeconds),
            showDate = p.getBoolean("showDate", d.showDate),
            accentIndex = p.getInt("accent", d.accentIndex),
            cameraId = p.getString("cameraId", null),
            resolution = enumOr(p.getString("resolution", null), d.resolution),
            jpegQuality = p.getInt("jpegQuality", d.jpegQuality),
            mirror = p.getBoolean("mirror", d.mirror),
            extraRotation = p.getInt("extraRotation", d.extraRotation),
            port = p.getInt("port", d.port),
            workMin = p.getInt("workMin", d.workMin),
            shortBreakMin = p.getInt("shortBreakMin", d.shortBreakMin),
            longBreakMin = p.getInt("longBreakMin", d.longBreakMin),
            sessionsBeforeLong = p.getInt("sessionsBeforeLong", d.sessionsBeforeLong),
            autoStartNext = p.getBoolean("autoStartNext", d.autoStartNext),
            pomodoroSound = p.getBoolean("pomodoroSound", d.pomodoroSound),
            musicSource = enumOr(p.getString("musicSource", null), d.musicSource),
            pcKey = p.getString("pcKey", null) ?: d.pcKey,
            spotifyClientId = p.getString("spotifyClientId", null) ?: d.spotifyClientId,
            showNowPlayingChip = p.getBoolean("showNowPlayingChip", d.showNowPlayingChip),
            musicBackground = p.getBoolean("musicBackground", d.musicBackground),
            wordLyrics = p.getBoolean("wordLyrics", d.wordLyrics),
            motionArtwork = p.getBoolean("motionArtwork", d.motionArtwork),
        )
    }

    private fun save(p: SharedPreferences, s: AppSettings) {
        p.edit()
            .putBoolean("aod", s.aodEnabled)
            .putBoolean("dimAtNight", s.dimAtNight)
            .putBoolean("noDimWhenPcConnected", s.noDimWhenPcConnected)
            .putBoolean("burnInShift", s.burnInShift)
            .putString("orientation", s.orientation.name)
            .putString("clockStyle", s.clockStyle.name)
            .putBoolean("use24h", s.use24h)
            .putBoolean("showSeconds", s.showSeconds)
            .putBoolean("showDate", s.showDate)
            .putInt("accent", s.accentIndex)
            .putString("cameraId", s.cameraId)
            .putString("resolution", s.resolution.name)
            .putInt("jpegQuality", s.jpegQuality)
            .putBoolean("mirror", s.mirror)
            .putInt("extraRotation", s.extraRotation)
            .putInt("port", s.port)
            .putInt("workMin", s.workMin)
            .putInt("shortBreakMin", s.shortBreakMin)
            .putInt("longBreakMin", s.longBreakMin)
            .putInt("sessionsBeforeLong", s.sessionsBeforeLong)
            .putBoolean("autoStartNext", s.autoStartNext)
            .putBoolean("pomodoroSound", s.pomodoroSound)
            .putString("musicSource", s.musicSource.name)
            .putString("pcKey", s.pcKey)
            .putString("spotifyClientId", s.spotifyClientId)
            .putBoolean("showNowPlayingChip", s.showNowPlayingChip)
            .putBoolean("musicBackground", s.musicBackground)
            .putBoolean("wordLyrics", s.wordLyrics)
            .putBoolean("motionArtwork", s.motionArtwork)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
}
