package com.kazaeza.muzykalka.game

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Drives one drill round. Pure state machine: time comes in as `nowMs` arguments, side effects
 * (playing audio, gating the mic, saving records) are performed by the caller in reaction to
 * state changes. This is where the plan's rules are enforced for EVERY mode:
 *
 *  - Rule 4 (first note counts): only the first accepted answer in [RoundPhase.LISTENING] is
 *    judged; everything during PROMPTING/FEEDBACK and after the first answer is dropped.
 *  - Rule 5 (wrong → hear the right answer): [Evaluation] cannot be built without a correction;
 *    the caller plays `lastEvaluation.correction` on entering FEEDBACK.
 *  - Rule 6 (60–90 s rounds): [RoundConfig] refuses other durations.
 *  - Rule 8 (every result is a number): each judged answer appends one [AttemptRecord].
 *  - Search mode ([ModeDriver.searches], ADR-028): a wrong answer keeps the task in LISTENING and
 *    only counts [RoundState.tries]; the record is written for the FIRST answer only, so the
 *    statistics stay first-try. The search ends in FEEDBACK when the right answer comes; its sound
 *    is the confirmation. A [Answer.Pass] here is «подскажи»: the caller plays the correction and
 *    the search goes on.
 *
 * Caller protocol (ViewModel):
 *  1. `start(now)`; if phase == PROMPTING play `task.prompt.audio`, then `promptFinished(now)`.
 *  2. Forward answers with `answer(a, now)`; call `tick(now)` every ~50 ms.
 *  3. On entering FEEDBACK play `lastEvaluation.correction` (wrong) or the driver's confirmation.
 *     In search mode, when `tries` grows after a [Answer.Pass], play `lastEvaluation.correction`.
 *  4. On FINISHED persist `attempts` (if not streamed already) and show the summary.
 */
class RoundEngine<T : Task>(
    private val driver: ModeDriver<T>,
    private val config: RoundConfig,
    private val random: Random,
    private val level: Int,
    history: List<AttemptRecord> = emptyList(),
    /** Added to `nowMs` to get wall-clock epoch ms for [AttemptRecord.atEpochMs]. */
    private val epochOffsetMs: Long = 0,
) {
    private var wallPauseMs = 0L

    /** The game clock excludes pauses. Recorded wall timestamps must include them. */
    fun addWallPause(durationMs: Long) { wallPauseMs += durationMs.coerceAtLeast(0) }

    private val history = history.toMutableList()
    private var startedAt = 0L
    private var listeningSince = 0L
    private var feedbackUntil = 0L

    /** O-67: when the feedback that waits for «Дальше» began, and how long the reading has taken in all. */
    private var heldSince: Long? = null
    private var heldMs = 0L

    var state: RoundState<T> = RoundState(
        phase = RoundPhase.FINISHED, task = null, level = level, score = 0, streak = 0, multiplier = 1,
        livesLeft = config.lives, remainingMs = config.durationMs, lastEvaluation = null, attempts = emptyList(),
    )
        private set

    private fun context() = DriverContext(random, level, history.takeLast(200))

    /** Active driver behind this round (e.g. for mid-round [ScalePreference] updates). */
    val activeDriver: ModeDriver<T> get() = driver

    fun start(nowMs: Long): RoundState<T> {
        startedAt = nowMs
        return nextTask(nowMs)
    }

    /**
     * Ask a fresh task from [driver] without touching score, streak, lives, or round clock
     * (used when switching [ScalePreference] mid-round). Ignored once [RoundPhase.FINISHED].
     */
    fun restartTask(nowMs: Long): RoundState<T> {
        if (state.phase == RoundPhase.FINISHED) return state
        heldSince?.let { heldMs += max(0L, nowMs - it) }
        heldSince = null
        feedbackUntil = 0L
        return nextTask(nowMs)
    }

    /** Ends the round now (user quit). Attempts so far are kept. */
    fun abort(nowMs: Long): RoundState<T> = finish(nowMs)

    /** Monotonic time the current task started listening (for UI timers). */
    val listeningSinceMs: Long get() = listeningSince

    /** Current task's deadline, if the driver sets one. */
    fun currentTimeLimitMs(): Long? = state.task?.let { driver.timeLimitMs(it, context()) }

    private fun nextTask(nowMs: Long): RoundState<T> {
        val task = driver.nextTask(context())
        val phase = if (task.prompt.audio != null) RoundPhase.PROMPTING else RoundPhase.LISTENING
        if (phase == RoundPhase.LISTENING) listeningSince = nowMs
        state = state.copy(
            phase = phase, task = task, lastEvaluation = null, remainingMs = remaining(nowMs),
            taskSerial = state.taskSerial + 1, lastPoints = 0, tries = 0,
        )
        return state
    }

    fun promptFinished(nowMs: Long): RoundState<T> {
        if (state.phase != RoundPhase.PROMPTING) return state
        listeningSince = nowMs
        state = state.copy(phase = RoundPhase.LISTENING, remainingMs = remaining(nowMs))
        return state
    }

    fun answer(answer: Answer, nowMs: Long): RoundState<T> {
        val task = state.task
        if (state.phase != RoundPhase.LISTENING || task == null) return state // rule 4
        if (nowMs < listeningSince) return state // a note that began before listening started is not an answer
        if (answer !is Answer.TimedOut && driver.accepts.none { it.isInstance(answer) }) return state
        val evaluation = driver.evaluate(task, answer)
        val latency = max(0L, nowMs - listeningSince)
        val record = AttemptRecord(
            variant = driver.variant, level = level, itemKey = task.itemKey,
            expected = evaluation.expectedCode, given = evaluation.givenCode, correct = evaluation.correct,
            latencyMs = latency, centsError = evaluation.centsError, hintLevel = 0,
            keyLabel = task.prompt.key?.toString(), atEpochMs = nowMs + epochOffsetMs + wallPauseMs,
        )
        if (driver.searches) return search(evaluation, record, latency, nowMs)
        history += record
        val streak = if (evaluation.correct) state.streak + 1 else 0
        val multiplier = min(4, 1 + streak / config.comboStep)
        val points = if (evaluation.correct) Scoring.points(latency, multiplier) else 0
        val lives = state.livesLeft?.let { if (evaluation.correct) it else it - 1 }
        val read = config.readMs
        feedbackUntil = when {
            read == null -> nowMs + config.feedbackMs
            evaluation.correct -> nowMs + read
            else -> Long.MAX_VALUE.also { heldSince = nowMs }
        }
        state = state.copy(
            phase = RoundPhase.FEEDBACK, score = state.score + points, streak = streak, multiplier = multiplier,
            livesLeft = lives, lastEvaluation = evaluation, attempts = state.attempts + record, remainingMs = remaining(nowMs),
            lastPoints = points, bestStreak = max(state.bestStreak, streak),
        )
        return state
    }

    /** ADR-028: one try of a search. Wrong → keep listening; right → feedback with the confirmation. */
    private fun search(evaluation: Evaluation, record: AttemptRecord, latency: Long, nowMs: Long): RoundState<T> {
        val first = state.tries == 0
        if (first) history += record
        val attempts = if (first) state.attempts + record else state.attempts
        if (!evaluation.correct) {
            state = state.copy(
                tries = state.tries + 1, lastEvaluation = evaluation, attempts = attempts, streak = 0, multiplier = 1,
                lastPoints = 0, remainingMs = remaining(nowMs),
            )
            return state
        }
        val streak = if (first) state.streak + 1 else 0
        val multiplier = min(4, 1 + streak / config.comboStep)
        val points = if (first) Scoring.points(latency, multiplier) else Scoring.found(state.tries + 1)
        feedbackUntil = nowMs + config.feedbackMs
        state = state.copy(
            phase = RoundPhase.FEEDBACK, score = state.score + points, streak = streak, multiplier = multiplier,
            lastEvaluation = evaluation, attempts = attempts, remainingMs = remaining(nowMs), lastPoints = points,
            bestStreak = max(state.bestStreak, streak), foundOn = state.foundOn + (state.tries + 1),
        )
        return state
    }

    /**
     * O-67: «Дальше» — the feedback is over, the next question comes (or the round ends). The time a held miss was
     * read is given back to the round clock. Ignored outside FEEDBACK.
     */
    fun proceed(nowMs: Long): RoundState<T> {
        if (state.phase != RoundPhase.FEEDBACK) return state
        heldSince?.let { heldMs += max(0L, nowMs - it) }
        heldSince = null
        feedbackUntil = nowMs
        return tick(nowMs)
    }

    /** O-67: true while the feedback waits for [proceed] instead of running out by itself. */
    val waitsForNext: Boolean get() = state.phase == RoundPhase.FEEDBACK && feedbackUntil == Long.MAX_VALUE

    fun tick(nowMs: Long): RoundState<T> {
        if (state.phase == RoundPhase.FINISHED) return state
        val remaining = remaining(nowMs)
        val outOfLives = state.livesLeft == 0 || config.taskLimit?.let { state.attempts.size >= it } == true
        when {
            state.phase == RoundPhase.FEEDBACK && nowMs >= feedbackUntil ->
                return if (remaining <= 0 || outOfLives) finish(nowMs) else nextTask(nowMs)
            state.phase != RoundPhase.FEEDBACK && remaining <= 0 -> return finish(nowMs)
            state.phase == RoundPhase.LISTENING -> {
                val task = state.task
                val limit = task?.let { driver.timeLimitMs(it, context()) }
                if (limit != null && nowMs - listeningSince >= limit) return answer(Answer.TimedOut, nowMs)
            }
            else -> Unit
        }
        state = state.copy(remainingMs = remaining)
        return state
    }

    private fun finish(nowMs: Long): RoundState<T> {
        state = state.copy(phase = RoundPhase.FINISHED, remainingMs = remaining(nowMs))
        return state
    }

    private fun remaining(nowMs: Long): Long {
        val reading = heldMs + (heldSince?.let { max(0L, nowMs - it) } ?: 0L)
        return max(0L, config.durationMs - (nowMs - startedAt - reading))
    }
}

/** Points: 100 base + up to 50 for speed (full bonus under 0.5 s, none after 2.5 s), × combo. */
object Scoring {
    fun points(latencyMs: Long, multiplier: Int): Int {
        val speed = ((2_500 - latencyMs).coerceIn(0, 2_000) / 2_000.0 * 50).toInt()
        return (100 + speed) * multiplier
    }

    /** Search mode: found on try [n] ≥ 2 — fewer points, never nothing (ADR-028). */
    fun found(n: Int): Int = maxOf(20, 100 - 20 * (n - 1))
}
