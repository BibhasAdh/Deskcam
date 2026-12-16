package com.homelab.deskcam.pomodoro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PomodoroEngineTest {
    private val cfg = PomodoroConfig(workMin = 25, shortBreakMin = 5, longBreakMin = 15, sessionsBeforeLong = 4)
    private val min = 60_000L

    @Test
    fun startAndPauseKeepsRemainingTime() {
        var s = PomodoroEngine.initial(cfg)
        assertEquals(25 * min, s.remainingMs(0))
        s = PomodoroEngine.start(s, now = 1_000)
        assertEquals(25 * min - 10 * min, s.remainingMs(1_000 + 10 * min))
        s = PomodoroEngine.pause(s, now = 1_000 + 10 * min)
        assertFalse(s.running)
        // Time passing while paused does not change the remaining time.
        assertEquals(15 * min, s.remainingMs(999 * min))
        s = PomodoroEngine.start(s, now = 100 * min)
        assertEquals(100 * min + 15 * min, s.endAtMs)
    }

    @Test
    fun tickBeforeEndDoesNothing() {
        val s = PomodoroEngine.start(PomodoroEngine.initial(cfg), 0)
        val r = PomodoroEngine.tick(s, cfg, 25 * min - 1)
        assertNull(r.finishedPhase)
        assertEquals(s, r.state)
    }

    @Test
    fun workEndsIntoShortBreakAndLongBreakAfterFour() {
        var s = PomodoroEngine.start(PomodoroEngine.initial(cfg), 0)
        val phases = mutableListOf<Phase>()
        var now = 0L
        repeat(8) {
            now = s.endAtMs
            val r = PomodoroEngine.tick(s, cfg, now)
            phases += r.state.phase
            s = PomodoroEngine.start(r.state, now)
        }
        assertEquals(
            listOf(
                Phase.SHORT_BREAK, Phase.WORK, Phase.SHORT_BREAK, Phase.WORK,
                Phase.SHORT_BREAK, Phase.WORK, Phase.LONG_BREAK, Phase.WORK,
            ),
            phases,
        )
        assertEquals(4, s.completedWork)
    }

    @Test
    fun autoStartControlsWhetherNextPhaseRuns() {
        val s = PomodoroEngine.start(PomodoroEngine.initial(cfg), 0)
        val manual = PomodoroEngine.tick(s, cfg, 25 * min)
        assertEquals(Phase.WORK, manual.finishedPhase)
        assertFalse(manual.state.running)
        assertEquals(5 * min, manual.state.remainingMs(26 * min))

        val auto = PomodoroEngine.tick(s, cfg.copy(autoStartNext = true), 25 * min)
        assertTrue(auto.state.running)
        assertEquals(25 * min + 5 * min, auto.state.endAtMs)
    }

    @Test
    fun skipMovesOnAndKeepsRunningState() {
        val idle = PomodoroEngine.initial(cfg)
        val skipped = PomodoroEngine.skip(idle, cfg, 0)
        assertEquals(Phase.SHORT_BREAK, skipped.phase)
        assertFalse(skipped.running)

        val running = PomodoroEngine.start(idle, 0)
        val skippedRunning = PomodoroEngine.skip(running, cfg, 3 * min)
        assertTrue(skippedRunning.running)
        assertEquals(3 * min + 5 * min, skippedRunning.endAtMs)
    }

    @Test
    fun applyConfigOnlyTouchesUnstartedPhase() {
        val idle = PomodoroEngine.initial(cfg)
        val changed = PomodoroEngine.applyConfig(idle, cfg.copy(workMin = 50))
        assertEquals(50 * min, changed.remainingMs(0))

        val started = PomodoroEngine.start(idle, 0)
        assertEquals(started, PomodoroEngine.applyConfig(started, cfg.copy(workMin = 50)))
    }

    @Test
    fun progressGoesFromZeroToOne() {
        val s = PomodoroEngine.start(PomodoroEngine.initial(cfg), 0)
        assertEquals(0f, s.progress(0), 0.0001f)
        assertEquals(0.5f, s.progress(12 * min + 30_000), 0.0001f)
        assertEquals(1f, s.progress(30 * min), 0.0001f)
    }
}
