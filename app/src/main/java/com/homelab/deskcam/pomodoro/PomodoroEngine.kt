package com.homelab.deskcam.pomodoro

enum class Phase(val label: String) {
    WORK("Focus"),
    SHORT_BREAK("Short break"),
    LONG_BREAK("Long break"),
}

data class PomodoroConfig(
    val workMin: Int = 25,
    val shortBreakMin: Int = 5,
    val longBreakMin: Int = 15,
    val sessionsBeforeLong: Int = 4,
    val autoStartNext: Boolean = false,
) {
    fun durationMs(phase: Phase): Long {
        val minutes = when (phase) {
            Phase.WORK -> workMin
            Phase.SHORT_BREAK -> shortBreakMin
            Phase.LONG_BREAK -> longBreakMin
        }
        return minutes.coerceAtLeast(1) * 60_000L
    }
}

/**
 * Timer state. While running, the time left comes from [endAtMs] (wall clock), so it never drifts
 * and survives the screen turning off. While paused, it is stored in [pausedRemainingMs].
 */
data class PomodoroState(
    val phase: Phase = Phase.WORK,
    val running: Boolean = false,
    val endAtMs: Long = 0L,
    val pausedRemainingMs: Long = 25 * 60_000L,
    val phaseTotalMs: Long = 25 * 60_000L,
    /** Number of finished focus sessions since the last reset. */
    val completedWork: Int = 0,
) {
    fun remainingMs(now: Long): Long =
        if (running) (endAtMs - now).coerceAtLeast(0L) else pausedRemainingMs

    /** 0.0 at the start of a phase, 1.0 at its end. */
    fun progress(now: Long): Float =
        if (phaseTotalMs <= 0) 0f else (1f - remainingMs(now).toFloat() / phaseTotalMs).coerceIn(0f, 1f)

    /** Whether the current phase has not been started yet (full time left, not running). */
    val untouched: Boolean get() = !running && pausedRemainingMs == phaseTotalMs
}

data class TickResult(val state: PomodoroState, val finishedPhase: Phase?)

/** The timer logic as pure functions. It has no Android dependencies, so it can be unit tested. */
object PomodoroEngine {

    fun initial(cfg: PomodoroConfig): PomodoroState {
        val total = cfg.durationMs(Phase.WORK)
        return PomodoroState(Phase.WORK, false, 0L, total, total, 0)
    }

    fun start(s: PomodoroState, now: Long): PomodoroState =
        if (s.running) s else s.copy(running = true, endAtMs = now + s.pausedRemainingMs)

    fun pause(s: PomodoroState, now: Long): PomodoroState =
        if (!s.running) s else s.copy(running = false, pausedRemainingMs = s.remainingMs(now), endAtMs = 0L)

    fun reset(cfg: PomodoroConfig): PomodoroState = initial(cfg)

    /** Moves to the next phase immediately. The timer keeps running if it was running. */
    fun skip(s: PomodoroState, cfg: PomodoroConfig, now: Long): PomodoroState =
        advance(s, cfg, now, run = s.running)

    /** Advances to the next phase when the current one has ended. */
    fun tick(s: PomodoroState, cfg: PomodoroConfig, now: Long): TickResult {
        if (!s.running || now < s.endAtMs) return TickResult(s, null)
        val next = advance(s, cfg, now, run = cfg.autoStartNext)
        return TickResult(next, s.phase)
    }

    /** Applies new durations to a phase that has not been started yet. */
    fun applyConfig(s: PomodoroState, cfg: PomodoroConfig): PomodoroState {
        if (!s.untouched) return s
        val total = cfg.durationMs(s.phase)
        return s.copy(pausedRemainingMs = total, phaseTotalMs = total)
    }

    fun nextPhase(current: Phase, completedWork: Int, cfg: PomodoroConfig): Phase = when (current) {
        Phase.WORK ->
            if (completedWork > 0 && completedWork % cfg.sessionsBeforeLong.coerceAtLeast(1) == 0) Phase.LONG_BREAK
            else Phase.SHORT_BREAK
        Phase.SHORT_BREAK, Phase.LONG_BREAK -> Phase.WORK
    }

    private fun advance(s: PomodoroState, cfg: PomodoroConfig, now: Long, run: Boolean): PomodoroState {
        // A skipped focus session still counts toward the long break, so the cycle stays predictable.
        val completed = if (s.phase == Phase.WORK) s.completedWork + 1 else s.completedWork
        val phase = nextPhase(s.phase, completed, cfg)
        val total = cfg.durationMs(phase)
        return PomodoroState(
            phase = phase,
            running = run,
            endAtMs = if (run) now + total else 0L,
            pausedRemainingMs = total,
            phaseTotalMs = total,
            completedWork = completed,
        )
    }
}
