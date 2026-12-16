package com.homelab.deskcam.pomodoro

import android.content.Context
import android.content.SharedPreferences
import com.homelab.deskcam.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The single Pomodoro state for the whole app, saved so it survives the process being killed. */
object PomodoroController {
    private lateinit var prefs: SharedPreferences
    private lateinit var appContext: Context
    private val _state = MutableStateFlow(PomodoroState())
    val state: StateFlow<PomodoroState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        appContext = context.applicationContext
        prefs = context.getSharedPreferences("pomodoro", Context.MODE_PRIVATE)
        _state.value = load() ?: PomodoroEngine.initial(config())

        // When durations change in Settings, apply them to a phase that has not started yet.
        scope.launch {
            SettingsRepository.settings
                .map { it.pomodoroConfig() }
                .distinctUntilChanged()
                .collect { cfg -> set(PomodoroEngine.applyConfig(_state.value, cfg)) }
        }
        // If the app was killed while the timer was running, bring the service back.
        if (_state.value.running) PomodoroService.ensureRunning(appContext)
    }

    fun config(): PomodoroConfig = SettingsRepository.settings.value.pomodoroConfig()

    fun start() {
        set(PomodoroEngine.start(_state.value, now()))
        PomodoroService.ensureRunning(appContext)
    }

    fun pause() = set(PomodoroEngine.pause(_state.value, now()))

    fun toggle() = if (_state.value.running) pause() else start()

    fun reset() = set(PomodoroEngine.reset(config()))

    fun skip() {
        set(PomodoroEngine.skip(_state.value, config(), now()))
        if (_state.value.running) PomodoroService.ensureRunning(appContext)
    }

    /** Called by the service about once a second. Returns the phase that just finished, if any. */
    fun tick(): Phase? {
        val result = PomodoroEngine.tick(_state.value, config(), now())
        if (result.finishedPhase != null) set(result.state)
        return result.finishedPhase
    }

    private fun now() = System.currentTimeMillis()

    @Synchronized
    private fun set(s: PomodoroState) {
        if (s == _state.value) return
        _state.value = s
        prefs.edit()
            .putString("phase", s.phase.name)
            .putBoolean("running", s.running)
            .putLong("endAt", s.endAtMs)
            .putLong("pausedRemaining", s.pausedRemainingMs)
            .putLong("total", s.phaseTotalMs)
            .putInt("completed", s.completedWork)
            .apply()
    }

    private fun load(): PomodoroState? {
        val phase = prefs.getString("phase", null)?.let { n -> Phase.entries.firstOrNull { it.name == n } } ?: return null
        return PomodoroState(
            phase = phase,
            running = prefs.getBoolean("running", false),
            endAtMs = prefs.getLong("endAt", 0L),
            pausedRemainingMs = prefs.getLong("pausedRemaining", 0L),
            phaseTotalMs = prefs.getLong("total", 0L),
            completedWork = prefs.getInt("completed", 0),
        )
    }
}
