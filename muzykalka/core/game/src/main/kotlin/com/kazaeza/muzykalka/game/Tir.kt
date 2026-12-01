package com.kazaeza.muzykalka.game

import com.kazaeza.muzykalka.music.Arranger
import com.kazaeza.muzykalka.music.ChordDegree
import com.kazaeza.muzykalka.music.ChordParser
import com.kazaeza.muzykalka.music.Contrasts
import com.kazaeza.muzykalka.music.Degree
import com.kazaeza.muzykalka.music.DegreeFormatter
import com.kazaeza.muzykalka.music.DegreeNotation
import com.kazaeza.muzykalka.music.DegreeNote
import com.kazaeza.muzykalka.music.Harmony
import com.kazaeza.muzykalka.music.Key
import com.kazaeza.muzykalka.music.KeyPicker
import com.kazaeza.muzykalka.music.MidiNote
import com.kazaeza.muzykalka.music.Mode
import com.kazaeza.muzykalka.music.Score
import com.kazaeza.muzykalka.music.ScoreNote
import com.kazaeza.muzykalka.music.Voice
import kotlin.random.Random

/** What a Tir question asks for. */
enum class TirKind { NOTE, MELODY, CHORD, PROGRESSION }

/**
 * One Tir question. With a [drone] (single notes and melodies, ADR-017) the tonic sounds all
 * the time and the prompt audio is just the [question] (after a quick scale when the key has
 * just changed). Without one (chords) the prompt is the cadence followed by [question].
 * For PROGRESSION the first chord (always the tonic) is given; the user names chords 2..4.
 */
data class TirTask(
    override val itemKey: String,
    override val prompt: Prompt,
    val kind: TirKind,
    val level: Int,
    val key: Key,
    val tonic: MidiNote,
    val notes: List<DegreeNote>,
    val chords: List<ChordDegree>,
    val noteChoices: List<Degree>,
    val chordChoices: List<ChordDegree>,
    val question: Score,
    /** Notes to hold under this question; null = no drone, the cadence sets the key. */
    override val drone: List<MidiNote>? = null,
    /** O-06: brought back from an earlier day's miss. Shown only AFTER the answer — it would be a hint. */
    val review: TirReview? = null,
    /** O-08: the chord held under the note instead of the tonic; the answer is still the degree in the key. */
    val over: ChordDegree? = null,
    /**
     * O-15 «Под нотой» (ADR-029, turned round in O-40): the reverse — [notes] holds the note, which is SHOWN and
     * hums as the [drone]; [chords] the chord that is played over it, which is asked ([kind] = CHORD).
     */
    val underNote: Boolean = false,
    override val intro: Score? = null,
    override val introDrone: List<MidiNote>? = null,
    /** S-03 «Дуэль»: the pair this question belongs to and how the duel stands. */
    val duel: TirDuel? = null,
    /** O-46 «Саймон»: how the chain stands. */
    val simon: TirSimon? = null,
    /** O-62 «Два аккорда»: the chord that is given (shown and played first); [chords] holds the one that is asked. */
    val from: ChordDegree? = null,
    /** O-62 «Бас»: only the bass of the asked chord is heard — the chord itself is the reward. */
    val bassOnly: Boolean = false,
    /**
     * O-65 «Созвучие»: the two sounds are struck together; [tonic] is the lower one and [notes] the upper, as a degree of a
     * key on the lower one (the answer); no drone and no scale — the pair is the whole question.
     */
    val dyad: Boolean = false,
) : DroneTask {
    override val replay: Score get() = question

    /** Taps the answer pad collects before the answer is submitted. */
    val answerLength: Int
        get() = when (kind) {
            TirKind.NOTE, TirKind.CHORD -> 1
            TirKind.MELODY -> notes.size
            TirKind.PROGRESSION -> chords.size - 1
        }
}

/**
 * S-03 «Дуэль» (ADR-043): [pair] — the two degrees of the duel, low to high; [streak] — right answers in a row on this
 * pair BEFORE this question; [goal] — how many in a row beat the pair; [beaten] — the pair that was beaten by the
 * previous answer (this question opens the next duel); [wins] — pairs beaten this round.
 */
data class TirDuel(val pair: List<Degree>, val streak: Int, val goal: Int, val beaten: List<Degree>? = null, val wins: Int = 0)

/**
 * O-46 «Саймон» (ADR-045): [length] — notes in the chain of this question; [best] — the longest chain answered right
 * this round; [grew] — the last answer was right and this chain is the last one plus a note; [broke] — the last answer
 * was wrong and this is a new chain; [wins] — chains played through to the end ([TirDriver.SIMON_MAX] notes).
 */
data class TirSimon(val length: Int, val best: Int, val grew: Boolean = false, val broke: Boolean = false, val wins: Int = 0)

/** Why a question came back (O-06): missed [daysAgo] days ago, answered then as [confusedWith]. */
data class TirReview(val daysAgo: Int, val confusedWith: List<String>)

/**
 * Tir — sound → name (ticket G-02). Single notes and melodies are heard over a tonic drone in one
 * soft timbre (ADR-017): the key (random, rule 2) holds for [KEY_BLOCK] questions so the ear can
 * settle into «home», and every new key opens with a quick scale that sets major or minor.
 * Chords keep the old context: a fresh key and the cadence of its mode before every question.
 * A right answer is rewarded with the resolution to the tonic; a wrong one replays the question
 * and resolves it (rule 5).
 *
 * Anti-guessing (ADR-015): questions are independent — the same degree may come twice in a row, so
 * «не похоже на прошлый — значит iii» stops working; level 1 shows all seven keys and slips in
 * «guests» from the rest of the scale, so «не тоника — значит 3 или 5» stops working too; the
 * register jumps by octaves from level 1; «Не знаю» ([Answer.Pass]) is an honest way out.
 */
class TirDriver(
    private val keyPicker: KeyPicker,
    private val notation: DegreeNotation = DegreeNotation.ARABIC,
    override val variant: Variant = Variant.TIR_CLASSIC,
    private val arranger: Arranger = Arranger(),
    review: List<SpacedReview.Item> = emptyList(),
    /** S-03: the user's own confusions, the worst first; the usual suspects ([DUEL_DEFAULTS]) follow them. */
    duelPairs: List<Pair<Degree, Degree>> = emptyList(),
    /**
     * O-63 (ADR-062): the tune that hangs a degree on a song — the notes of the song in the key, or null where the user
     * keeps the feel. Asked at the answer, so a switch of the hints counts at once. With a tune, a single note is answered
     * by the song (right: it is the reward; wrong: the note again, then the song) instead of a walk home along the scale.
     */
    private val tune: (Degree, Key) -> Score? = { _, _ -> null },
    focusDuel: Boolean = false,
    private val focusDegrees: List<String> = emptyList(),
    private val focusChord: String? = null,
    scalePreference: ScalePreference = ScalePreference.MIX,
) : ModeDriver<TirTask> {

    private var currentScalePreference: ScalePreference = scalePreference
    val scalePreference: ScalePreference get() = currentScalePreference

    /** Switch major/minor/mix preference mid-round; takes effect on the very next task with a fresh key/orientation. */
    fun setScalePreference(pref: ScalePreference) {
        if (currentScalePreference == pref) return
        val wasMinor = currentScalePreference == ScalePreference.MINOR
        val nowMinor = pref == ScalePreference.MINOR
        currentScalePreference = pref
        blockKey = null
        blockLeft = 0
        simonKey = null
        simonChain = emptyList()
        if (!customDuelPairs && wasMinor != nowMinor) {
            duelIndex = 0
            duelStreak = 0
            duelLastKey = null
        }
    }

    private val customDuelPairs: Boolean = duelPairs.isNotEmpty()

    /** S-03: the duels of this round in order — every pair once, whichever way round it was given. */
    private val duelQueue: List<List<Degree>> = normalizePairs(if (focusDuel && duelPairs.isNotEmpty()) duelPairs else duelPairs + DUEL_DEFAULTS)
    private val minorDuelQueue: List<List<Degree>> = normalizePairs(DUEL_DEFAULTS_MINOR)

    private fun activeDuelQueue(): List<List<Degree>> =
        if (!customDuelPairs && currentScalePreference == ScalePreference.MINOR) minorDuelQueue else duelQueue
    private val focusAsked = mutableMapOf<String, Int>()

    /** Mix the least sampled available target with ordinary questions on the same full keypad. */
    private fun focusedDegree(pad: List<Degree>, random: Random): Degree? {
        if (focusDegrees.isEmpty() || random.nextDouble() >= 0.6) return null
        val targets = pad.filter { it.toString() in focusDegrees }
        val least = targets.minOfOrNull { focusAsked[it.toString()] ?: 0 } ?: return null
        val pick = targets.filter { (focusAsked[it.toString()] ?: 0) == least }.random(random)
        focusAsked[pick.toString()] = least + 1
        return pick
    }

    private var duelIndex = 0
    private var duelStreak = 0
    private var duelWins = 0
    private var duelLastKey: String? = null

    /** O-46: the chain as places on the pad (a place past the pad's end is the next octave), its key, and the score. */
    private var simonChain: List<Int> = emptyList()
    private var simonKey: Key? = null
    private var simonLastKey: String? = null
    private var simonBest = 0
    private var simonWins = 0

    /** O-06: earlier days' misses (keys from [reviewKey]) still waiting for a right answer today. */
    private val pendingReview = review.filter { it.key.startsWith(NOTE_GROUP) || it.key.startsWith(CHORD_GROUP) }.toMutableList()
    private val reviewAsks = HashMap<String, Int>()
    private var lastReview: Pair<String, String>? = null // review key → item key of the task that asked it

    override val accepts: Set<Class<out Answer>> = setOf(
        Answer.DegreeChoice::class.java,
        Answer.Formula::class.java,
        Answer.ChordChoice::class.java,
        Answer.ChordFormula::class.java,
        Answer.Pass::class.java,
    )

    /** The drone's key and how many questions it still has (state of the current round). */
    private var blockKey: Key? = null
    private var blockLevel = 0
    private var blockLeft = 0

    private fun pickMode(level: Int, r: Random): Mode = when (level) {
        7 -> MODAL_LEVEL_MODES[r.nextInt(MODAL_LEVEL_MODES.size)]
        else -> reviewModeFor(level) ?: currentScalePreference.pickMode(r)
    }

    /**
     * In [ScalePreference.MIX], if a pending spaced-review item only exists in major (e.g. 3/6/7) or minor
     * (e.g. ♭3/♭6/♭7), open the key block in that mode so yesterday's miss actually returns.
     */
    private fun reviewModeFor(level: Int): Mode? {
        if (currentScalePreference != ScalePreference.MIX || pendingReview.isEmpty()) return null
        if (level == 1 || level == 2) {
            val item = pendingReview.firstOrNull {
                it.key.startsWith(NOTE_GROUP) && (reviewAsks[it.key] ?: 0) < MAX_REVIEW_ASKS
            } ?: return null
            val code = item.key.removePrefix(NOTE_GROUP)
            val inMajor = Mode.MAJOR.degrees.any { it.toString() == code }
            val inMinor = Mode.MINOR.degrees.any { it.toString() == code }
            return when {
                inMajor && !inMinor -> Mode.MAJOR
                inMinor && !inMajor -> Mode.MINOR
                else -> null
            }
        }
        if (level == 5) {
            val item = pendingReview.firstOrNull {
                it.key.startsWith(CHORD_GROUP) && (reviewAsks[it.key] ?: 0) < MAX_REVIEW_ASKS
            } ?: return null
            val code = item.key.removePrefix(CHORD_GROUP)
            val inMajor = (0..6).any { ChordParser.formatRoman(Harmony.diatonicChord(Mode.MAJOR, it)) == code }
            val inMinor = (0..6).any { ChordParser.formatRoman(Harmony.diatonicChord(Mode.MINOR, it)) == code }
            return when {
                inMajor && !inMinor -> Mode.MAJOR
                inMinor && !inMajor -> Mode.MINOR
                else -> null
            }
        }
        return null
    }

    override fun nextTask(context: DriverContext): TirTask {
        settleReview(context.history)
        if (variant == Variant.TIR_OVER_CHORDS) return overChordTask(context)
        if (variant == Variant.TIR_UNDER_NOTE) return underNoteTask(context)
        if (variant == Variant.TIR_ON_TONIC) return onTonicTask(context)
        if (variant == Variant.TIR_BASS) return bassTask(context)
        if (variant == Variant.TIR_TWO_CHORDS) return twoChordsTask(context)
        if (variant == Variant.TIR_DYAD) return dyadTask(context)
        if (variant == Variant.TIR_DUEL) return duelTask(context)
        if (variant == Variant.TIR_SIMON) return simonTask(context)
        val level = context.level.coerceIn(1, Levels.TIR.size)
        val r = context.random
        if (!usesDrone(level)) {
            val key = keyPicker.next(pickMode(level, r))
            val cadence = arranger.chords(Harmony.cadence(key.mode), key, beatsEach = 1.0, tempoBpm = TEMPO)
            return if (level == 5) chordTask(key, cadence, context) else progressionTask(key, cadence, r)
        }
        val kept = blockKey?.takeIf { blockLeft > 0 && blockLevel == level }
        val key = kept ?: keyPicker.next(pickMode(level, r))
        val newKey = kept == null
        if (newKey) {
            blockKey = key
            blockLevel = level
            blockLeft = KEY_BLOCK
        }
        blockLeft--
        val ctx = Context(key, key.tonicAtOrAbove(MidiNote(55)), arranger.drone(key), if (newKey) orientation(key) else null)
        return when (level) {
            1 -> noteTask(level, ctx, coreOf(key.mode), key.mode.degrees, context)
            2 -> noteTask(level, ctx, key.mode.degrees, key.mode.degrees, context)
            3 -> noteTask(level, ctx, Degree.CHROMATIC, Degree.CHROMATIC, context)
            4 -> melodyTask(ctx, r)
            else -> noteTask(level, ctx, key.mode.degrees, key.mode.degrees, context)
        }
    }

    /** The review task just answered: a right answer takes it off today's list. */
    private fun settleReview(history: List<AttemptRecord>) {
        val (key, itemKey) = lastReview ?: return
        lastReview = null
        val answer = history.lastOrNull() ?: return
        if (answer.itemKey == itemKey && answer.correct) pendingReview.removeAll { it.key == key }
    }

    /**
     * With [REVIEW_SHARE] chance, a pending review item of [group] that this question can ask
     * ([resolve] maps its code to a choice, null = not on this pad). Each item at most
     * [MAX_REVIEW_ASKS] times a round, so a stubborn one does not take the round over.
     */
    private fun <T> reviewPick(group: String, r: Random, resolve: (String) -> T?): Pair<T, SpacedReview.Item>? {
        if (pendingReview.isEmpty() || r.nextDouble() >= REVIEW_SHARE) return null
        val candidates = pendingReview.mapNotNull { item ->
            if (!item.key.startsWith(group) || (reviewAsks[item.key] ?: 0) >= MAX_REVIEW_ASKS) return@mapNotNull null
            resolve(item.key.removePrefix(group))?.let { it to item }
        }
        if (candidates.isEmpty()) return null
        // The front of the list (the freshest misses) first, but not always the very first one.
        val pick = candidates[r.nextInt(minOf(3, candidates.size))]
        reviewAsks[pick.second.key] = (reviewAsks[pick.second.key] ?: 0) + 1
        return pick
    }

    private fun reviewOf(item: SpacedReview.Item?, itemKey: String, show: (String) -> String?): TirReview? {
        item ?: return null
        lastReview = item.key to itemKey
        return TirReview(item.daysAgo, item.confusedWith.mapNotNull(show))
    }

    /** Where a drone question lives: its key, the tonic of its register, the drone, the intro. */
    private class Context(val key: Key, val tonic: MidiNote, val drone: List<MidiNote>, val intro: Score?)

    /** New key over the drone: the scale up to the octave and back to 1 — major or minor is set. */
    private fun orientation(key: Key): Score {
        val up = key.mode.degrees.map { DegreeNote(it) } + DegreeNote(Degree.ONE, 1)
        return arranger.line(up + DegreeNote(Degree.ONE), key, Voice.TONE, beatsEach = 0.4, tempoBpm = TEMPO, tonicFloor = key.tonicAtOrAbove(MidiNote(55)))
    }

    /**
     * [pool] is what is mostly asked, [pad] what can be answered. When the pad is wider than the
     * pool, [GUEST_SHARE] of the questions come from the rest of the pad.
     */
    private fun noteTask(level: Int, c: Context, pool: List<Degree>, pad: List<Degree>, ctx: DriverContext, ownPrefix: String? = null): TirTask {
        val key = c.key
        val tonic = c.tonic
        val prefix = ownPrefix ?: if (level == 7) "tir:L7:${key.mode.name}:" else "tir:L$level:"
        val guests = pad.filter { d -> pool.none { it sameSoundAs d } }
        val from = if (guests.isNotEmpty() && ctx.random.nextDouble() < GUEST_SHARE) guests else pool
        val review = reviewPick(NOTE_GROUP, ctx.random) { code -> pad.firstOrNull { it.toString() == code } }
        val degree = review?.first ?: focusedDegree(pad, ctx.random) ?: ItemWeights.pick(ctx.random, from) { ItemWeights.weight(prefix + it, ctx.history) }
        val octaves = listOf(-1, 0, 1).filter { (tonic.value + degree.semitones + 12 * it) in 50..79 }
        val note = DegreeNote(degree, octaves[ctx.random.nextInt(octaves.size)])
        val question = arranger.line(listOf(note), key, Voice.TONE, beatsEach = 2.0, tempoBpm = TEMPO, tonicFloor = tonic)
        return TirTask(
            itemKey = prefix + degree, prompt = prompt(key, c.intro, question), kind = TirKind.NOTE, level = level,
            key = key, tonic = tonic, notes = listOf(note), chords = emptyList(), noteChoices = pad,
            chordChoices = emptyList(), question = question, drone = c.drone,
            review = reviewOf(review?.second, prefix + degree) { code -> pad.firstOrNull { it.toString() == code }?.let { DegreeFormatter.degree(it, notation) } },
        )
    }

    /**
     * S-03 «Дуэль» (ADR-043): only the two degrees of the current pair are asked and can be answered, over the drone,
     * until [DUEL_GOAL] answers in a row are right — then the pair is beaten and the next one comes. A miss (or «не
     * знаю») starts the count again. The round itself stays a round of rule 6: beating a pair does not end it.
     * The driver learns the outcome of its last question from the history, as the review does.
     */
    private fun duelTask(context: DriverContext): TirTask {
        val queue = activeDuelQueue()
        var beaten: List<Degree>? = null
        val last = context.history.lastOrNull()
        if (last != null && last.itemKey == duelLastKey) {
            duelStreak = if (last.correct) duelStreak + 1 else 0
            if (duelStreak >= DUEL_GOAL) {
                beaten = queue[duelIndex % queue.size]
                duelIndex = (duelIndex + 1) % queue.size
                duelStreak = 0
                duelWins++
                blockLeft = 0 // the next pair may live in the other mode: a new key and its scale
            }
        }
        val pad = queue[duelIndex % queue.size]
        val r = context.random
        val blockId = DUEL_BLOCK + (duelIndex % queue.size)
        val kept = blockKey?.takeIf { blockLeft > 0 && blockLevel == blockId }
        val key = kept ?: keyPicker.next(duelMode(pad, r))
        val newKey = kept == null
        if (newKey) {
            blockKey = key
            blockLevel = blockId
            blockLeft = KEY_BLOCK
        }
        blockLeft--
        val ctx = Context(key, key.tonicAtOrAbove(MidiNote(55)), arranger.drone(key), if (newKey) orientation(key) else null)
        val task = noteTask(1, ctx, pad, pad, context, ownPrefix = duelPrefix(pad))
        duelLastKey = task.itemKey
        return task.copy(duel = TirDuel(pad, duelStreak, DUEL_GOAL, beaten, duelWins))
    }

    /**
     * O-46 «Саймон» (ADR-045): melodic memory over the drone. The question is a chain of notes; a right answer makes the
     * next question the same chain plus one note, a wrong one breaks it and a new chain of [SIMON_START] notes begins.
     * A chain played through to [SIMON_MAX] notes is won and a new one begins. One key for the whole round, so the
     * chain stays the same tune. The notes move by steps and small leaps, as a tune does.
     */
    private fun simonTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_SIMON.size)
        val r = context.random
        var grew = false
        var broke = false
        val last = context.history.lastOrNull()
        if (last != null && last.itemKey == simonLastKey && simonChain.isNotEmpty()) {
            if (last.correct) {
                simonBest = maxOf(simonBest, simonChain.size)
                if (simonChain.size >= SIMON_MAX) {
                    simonWins++
                    simonChain = emptyList()
                } else {
                    grew = true
                }
            } else {
                broke = true
                simonChain = emptyList()
            }
        }
        val newKey = simonKey == null
        val simonMode = when (currentScalePreference) {
            ScalePreference.MAJOR -> Mode.MAJOR
            ScalePreference.MINOR -> Mode.MINOR
            ScalePreference.MIX -> if (simonMinorUnlocked(context.history)) currentScalePreference.pickMode(r) else Mode.MAJOR
        }
        val key = simonKey ?: keyPicker.next(simonMode).also { simonKey = it }
        val pad = simonPad(key.mode, level)
        fun longer(chain: List<Int>): List<Int> {
            val from = chain.lastOrNull() ?: return listOf(r.nextInt(pad.size))
            var next: Int
            val moves = simonMoves(level)
            do {
                next = (from + moves[r.nextInt(moves.size)]).coerceIn(-2, pad.size + 1)
            } while (next == from)
            return chain + next
        }
        if (simonChain.isEmpty()) repeat(SIMON_START) { simonChain = longer(simonChain) } else if (grew) simonChain = longer(simonChain)
        val notes = simonChain.map { place -> DegreeNote(pad[Math.floorMod(place, pad.size)], Math.floorDiv(place, pad.size)) }
        val tonic = key.tonicAtOrAbove(MidiNote(55))
        val chain = arranger.line(notes, key, Voice.TONE, beatsEach = simonBeats(level), tempoBpm = TEMPO, tonicFloor = tonic)
        // O-71 (ADR-069): the chain is the whole question — the tonic hums under it all the time, and a tonic played
        // before it (O-59) read as one more note of the chain: two were drawn, three sounded
        val question = chain
        val itemKey = "tir:simon:L$level:len${notes.size}"
        simonLastKey = itemKey
        return TirTask(
            itemKey = itemKey, prompt = prompt(key, if (newKey) orientation(key) else null, question), kind = TirKind.MELODY, level = level,
            key = key, tonic = tonic, notes = notes, chords = emptyList(), noteChoices = pad, chordChoices = emptyList(),
            question = question, drone = arranger.drone(key),
            simon = TirSimon(notes.size, simonBest, grew, broke, simonWins),
        )
    }

    /** The mode a pair is heard in: the one that has both degrees (minor for ♭3, ♭6, ♭7); major when neither has. */
    private fun duelMode(pad: List<Degree>, r: Random): Mode {
        fun has(mode: Mode) = pad.all { d -> mode.degrees.any { it sameSoundAs d } }
        return when {
            has(Mode.MAJOR) && has(Mode.MINOR) -> currentScalePreference.pickMode(r)
            has(Mode.MINOR) -> Mode.MINOR
            else -> Mode.MAJOR
        }
    }

    /**
     * O-08 (RESEARCH §4 D): a degree's feeling depends on the chord under it (Arthur 2018), so a
     * «vibe» learnt over the drone alone may not carry into songs. The key is set as in Tir — a
     * block of [KEY_BLOCK] questions opening with the scale over I — then every question holds
     * another chord of the key under the note. Level 1: I, IV, V, vi (i, iv, v, ♭VI in minor);
     * level 2: every chord of the scale but vii°.
     */
    private fun overChordTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_CHORDS.size)
        val r = context.random
        val blockId = OVER_CHORDS_BLOCK + level
        val kept = blockKey?.takeIf { blockLeft > 0 && blockLevel == blockId }
        val key = kept ?: keyPicker.next(currentScalePreference.pickMode(r))
        val newKey = kept == null
        if (newKey) {
            blockKey = key
            blockLevel = blockId
            blockLeft = KEY_BLOCK
        }
        blockLeft--
        val steps = if (level == 1) CHORD_STEPS_L1 else CHORD_STEPS_L2
        val target = if (focusChord == null) null else steps.map { Harmony.diatonicChord(key.mode, it) }
            .firstOrNull { ChordParser.formatRoman(it) == focusChord }
        val chord = if (!newKey && target != null && r.nextDouble() < 0.6) target
            else Harmony.diatonicChord(key.mode, if (newKey) 0 else steps[r.nextInt(steps.size)])
        val tonic = key.tonicAtOrAbove(MidiNote(55))
        val pad = key.mode.degrees
        val prefix = "tir:chords:L$level:${ChordParser.formatRoman(chord)}:"
        val degree = focusedDegree(pad, r) ?: ItemWeights.pick(r, pad) { ItemWeights.weight(prefix + it, context.history) }
        // O-68: the note sits above the chord, so the two never blur into one sound
        val octaves = listOf(-1, 0, 1).filter { (tonic.value + degree.semitones + 12 * it) in OVER_NOTE_RANGE }
        val note = DegreeNote(degree, octaves[r.nextInt(octaves.size)])
        val question = overChord(chord, key, arranger.line(listOf(note), key, Voice.TONE, beatsEach = 2.0, tempoBpm = TEMPO, tonicFloor = tonic))
        return TirTask(
            itemKey = prefix + degree, prompt = prompt(key, if (newKey) orientation(key) else null, question), kind = TirKind.NOTE,
            level = level, key = key, tonic = tonic, notes = listOf(note), chords = emptyList(), noteChoices = pad,
            chordChoices = emptyList(), question = question, drone = arranger.drone(key), over = chord,
        )
    }

    /**
     * O-15 (ADR-029), the reverse of [overChordTask]: the same chord drone and note on top, but the
     * note's degree is on the screen and the chord is asked — «мелодия на 1: под ней I, IV или vi?».
     * The note is always a tone of the chord that at least one other chord of the pad shares, so
     * the pad cannot be narrowed to one answer by theory alone — only by ear. A new key is set by
     * its scale over the tonic drone ([TirTask.intro]); then the drone moves to the note, which hums
     * all through the question, and the chord is played over it (O-40; before it was the other way round).
     */
    /**
     * O-68 (ADR-066): a chord of the key played (not held as the drone) over the tonic that keeps humming, and [over]
     * entering on top of it a beat later. A chord held alone becomes home to the ear within a breath — then every note
     * over it is heard from the wrong tonic; against the humming tonic the chord stays a step away from home.
     */
    private fun overChord(chord: ChordDegree, key: Key, over: Score): Score {
        val played = arranger.chordsOverTonic(listOf(chord), key, beatsEach = OVER_CHORD_BEATS, tempoBpm = TEMPO)
        return played.copy(notes = played.notes + over.notes.map { it.copy(startBeat = it.startBeat + OVER_NOTE_DELAY_BEATS) })
    }

    private fun underNoteTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_UNDER.size)
        val r = context.random
        val blockId = UNDER_NOTE_BLOCK + level
        val kept = blockKey?.takeIf { blockLeft > 0 && blockLevel == blockId }
        val key = kept ?: keyPicker.next(currentScalePreference.pickMode(r))
        val newKey = kept == null
        if (newKey) {
            blockKey = key
            blockLevel = blockId
            blockLeft = KEY_BLOCK
        }
        blockLeft--
        val pad = underNotePad(key.mode, level)
        val prefix = "tir:under:L$level:"
        val chord = ItemWeights.pick(r, pad) { ItemWeights.weight(prefix + ChordParser.formatRoman(it), context.history) }
        val shared = chordTones(chord, key.mode).filter { d -> pad.count { holds(it, d) } >= 2 }
        val degree = shared[r.nextInt(shared.size)]
        val tonic = key.tonicAtOrAbove(MidiNote(55))
        // O-40: the note hums and the chord is played over it; O-68: the tonic hums under the note all the time, so the
        // note is heard as a step of the key and the chord as a chord of the key, not the note as a new home
        val note = DegreeNote(degree)
        val question = arranger.chordsOverTonic(listOf(chord), key, beatsEach = UNDER_NOTE_CHORD_BEATS, tempoBpm = TEMPO)
        val home = arranger.drone(key)
        val hum = home.first() + 12 + (key.pitchClassOf(degree) - home.first().pitchClass)
        return TirTask(
            itemKey = prefix + ChordParser.formatRoman(chord), prompt = Prompt(title = "?", audio = question, key = key),
            kind = TirKind.CHORD, level = level, key = key, tonic = tonic, notes = listOf(note), chords = listOf(chord),
            noteChoices = emptyList(), chordChoices = pad, question = question,
            drone = if (degree.semitones == 0) home else home + hum,
            underNote = true,
            intro = if (newKey) orientation(key) else null,
            introDrone = if (newKey) arranger.drone(key) else null,
        )
    }

    /**
     * O-58 «Аккорд над тоникой» (ADR-057): the link between a degree over the tonic and the chords of a song. The tonic
     * hums all through the question (a new key is set by its scale first), and a triad of the key is played over it —
     * which step is it? Answered by the step (I, IV, V…), never by a name; after the answer the chord's job is told.
     */
    private fun onTonicTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_ON_TONIC.size)
        val r = context.random
        val (key, newKey) = blockKeyFor(r, ON_TONIC_BLOCK + level)
        val pad = onTonicPad(key.mode, level)
        val prefix = "tir:ontonic:L$level:"
        val chord = ItemWeights.pick(r, pad) { ItemWeights.weight(prefix + ChordParser.formatRoman(it), context.history) }
        val question = arranger.chordsOverTonic(listOf(chord), key, beatsEach = ON_TONIC_CHORD_BEATS, tempoBpm = TEMPO)
        return TirTask(
            itemKey = prefix + ChordParser.formatRoman(chord), prompt = Prompt(title = "?", audio = question, key = key),
            kind = TirKind.CHORD, level = level, key = key, tonic = key.tonicAtOrAbove(MidiNote(55)), notes = emptyList(),
            chords = listOf(chord), noteChoices = emptyList(), chordChoices = pad, question = question, drone = arranger.drone(key),
            intro = if (newKey) orientation(key) else null,
        )
    }

    /** The key of the block this question belongs to: kept for [KEY_BLOCK] questions, then a new one (the flag says so). */
    private fun blockKeyFor(r: Random, blockId: Int): Pair<Key, Boolean> {
        val kept = blockKey?.takeIf { blockLeft > 0 && blockLevel == blockId }
        val key = kept ?: keyPicker.next(currentScalePreference.pickMode(r))
        if (kept == null) {
            blockKey = key
            blockLevel = blockId
            blockLeft = KEY_BLOCK
        }
        blockLeft--
        return key to (kept == null)
    }

    /**
     * O-62 «Бас» (ADR-061): the tonic hums, and of a chord of the key only its bass is heard — low, in two octaves so that
     * a phone speaker has it. Which chord is it? The same pad as over the tonic; the chord itself is the reward after the
     * answer. The bass is what a chord is called by, and what a bassist plays.
     */
    private fun bassTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_BASS.size)
        val r = context.random
        val (key, newKey) = blockKeyFor(r, BASS_BLOCK + level)
        val pad = onTonicPad(key.mode, level)
        val prefix = "tir:bass:L$level:"
        val chord = ItemWeights.pick(r, pad) { ItemWeights.weight(prefix + ChordParser.formatRoman(it), context.history) }
        val low = arranger.bassNote(chord, key) + 12
        val question = Score(
            TEMPO,
            listOf(
                ScoreNote(0.0, BASS_BEATS, Voice.BASS, low, 0.9f),
                ScoreNote(0.0, BASS_BEATS, Voice.BASS, low + 12, 0.55f),
            ),
        )
        return TirTask(
            itemKey = prefix + ChordParser.formatRoman(chord), prompt = Prompt(title = "?", audio = question, key = key),
            kind = TirKind.CHORD, level = level, key = key, tonic = key.tonicAtOrAbove(MidiNote(55)), notes = emptyList(),
            chords = listOf(chord), noteChoices = emptyList(), chordChoices = pad, question = question, drone = arranger.drone(key),
            intro = if (newKey) orientation(key) else null, bassOnly = true,
        )
    }

    /**
     * O-62 «Два аккорда» (ADR-061): a chord is given — named on the screen and played — and the next one follows; which
     * step is it? The smallest piece of «Куда пойдёт?»: one move instead of a song. The tonic hums throughout.
     */
    private fun twoChordsTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_TWO_CHORDS.size)
        val r = context.random
        val (key, newKey) = blockKeyFor(r, TWO_BLOCK + level)
        val steps = TWO_STEPS[level - 1]
        val pad = steps.map { Harmony.diatonicChord(key.mode, it) }
        val starts = TWO_FROM[level - 1].map { Harmony.diatonicChord(key.mode, it) }
        val prefix = "tir:two:L$level:"
        val pairs = starts.flatMap { f -> pad.filter { !sameChord(it, f) }.map { f to it } }
        fun id(p: Pair<ChordDegree, ChordDegree>) = prefix + ChordParser.formatRoman(p.first) + ">" + ChordParser.formatRoman(p.second)
        val pair = ItemWeights.pick(r, pairs) { ItemWeights.weight(id(it), context.history) }
        val question = arranger.chordsOverTonic(listOf(pair.first, pair.second), key, beatsEach = ON_TONIC_CHORD_BEATS, tempoBpm = TEMPO)
        return TirTask(
            itemKey = id(pair), prompt = Prompt(title = "?", audio = question, key = key),
            kind = TirKind.CHORD, level = level, key = key, tonic = key.tonicAtOrAbove(MidiNote(55)), notes = emptyList(),
            chords = listOf(pair.second), noteChoices = emptyList(), chordChoices = pad, question = question, drone = arranger.drone(key),
            intro = if (newKey) orientation(key) else null, from = pair.first,
        )
    }

    /**
     * O-65 «Созвучие» (ADR-064): two sounds struck together, on a lower sound of chance every time (rule 2) — what is the
     * upper one, counted from the lower? Answered as a degree (5 — a fifth up, 1 — the octave), on the same pad as the
     * Tir. Heard together, an interval is one colour, not a step: that is what is trained here.
     */
    private fun dyadTask(context: DriverContext): TirTask {
        val level = context.level.coerceIn(1, Levels.TIR_DYAD.size)
        val r = context.random
        val key = keyPicker.next(Mode.MAJOR)
        val pad = DYAD_STEPS[level - 1].map { if (it == 0) Degree.ONE else Degree.canonical(it) }
        val prefix = "tir:dyad:L$level:"
        val degree = ItemWeights.pick(r, pad) { ItemWeights.weight(prefix + it, context.history) }
        val floor = if (level >= 4) MidiNote(DYAD_WIDE_LOW + r.nextInt(DYAD_WIDE_SPAN)) else MidiNote(DYAD_LOW)
        val low = key.tonicAtOrAbove(floor)
        val note = DegreeNote(degree, if (degree.semitones == 0) 1 else 0)
        val question = dyadTogether(low, key.midiOf(note, low), DYAD_BEATS)
        return TirTask(
            itemKey = prefix + degree, prompt = Prompt(title = "?", audio = question, key = key), kind = TirKind.NOTE, level = level,
            key = key, tonic = low, notes = listOf(note), chords = emptyList(), noteChoices = pad, chordChoices = emptyList(),
            question = question, drone = null, dyad = true,
        )
    }

    private fun dyadTogether(low: MidiNote, high: MidiNote, beats: Double) =
        Score(TEMPO, listOf(ScoreNote(0.0, beats, Voice.PIANO, low, 0.8f), ScoreNote(0.0, beats, Voice.PIANO, high, 0.8f)))

    /** O-65: the pair taken apart — the lower, the upper — and struck together again: one step and one colour. */
    private fun dyadApart(task: TirTask, beatsEach: Double): Score {
        val low = task.tonic
        val high = task.key.midiOf(task.notes.single(), low)
        val apart = Score(TEMPO, listOf(ScoreNote(0.0, beatsEach * 0.95, Voice.PIANO, low, 0.7f), ScoreNote(beatsEach, beatsEach * 0.95, Voice.PIANO, high, 0.7f)))
        return apart.then(dyadTogether(low, high, DYAD_BEATS), gapBeats = 0.4)
    }

    private fun melodyTask(c: Context, r: Random): TirTask {
        val key = c.key
        val tonic = c.tonic
        val length = 2 + r.nextInt(4)
        var idx = r.nextInt(7)
        val indices = mutableListOf(idx)
        while (indices.size < length) {
            val step = when (r.nextInt(10)) {
                in 0..2 -> 1
                in 3..5 -> -1
                6 -> 2
                7 -> -2
                8 -> 3
                else -> -3
            }
            idx = (idx + step).coerceIn(-3, 10)
            if (idx != indices.last()) indices += idx
        }
        val notes = indices.map { i -> DegreeNote(key.mode.degrees[Math.floorMod(i, 7)], Math.floorDiv(i, 7)) }
        val question = arranger.line(notes, key, Voice.TONE, beatsEach = 0.9, tempoBpm = TEMPO, tonicFloor = tonic)
        return TirTask(
            itemKey = "tir:L4:len$length", prompt = prompt(key, c.intro, question), kind = TirKind.MELODY, level = 4,
            key = key, tonic = tonic, notes = notes, chords = emptyList(), noteChoices = key.mode.degrees,
            chordChoices = emptyList(), question = question, drone = c.drone,
        )
    }

    private fun chordTask(key: Key, cadence: Score, ctx: DriverContext): TirTask {
        val choices = (0..6).map { Harmony.diatonicChord(key.mode, it) }
        val prefix = "tir:L5:"
        val byCode = { code: String -> choices.firstOrNull { ChordParser.formatRoman(it) == code } }
        val review = reviewPick(CHORD_GROUP, ctx.random, byCode)
        val chord = review?.first ?: ItemWeights.pick(ctx.random, choices) { ItemWeights.weight(prefix + ChordParser.formatRoman(it), ctx.history) }
        val question = arranger.chords(listOf(chord), key, beatsEach = 2.0, tempoBpm = TEMPO)
        return TirTask(
            itemKey = prefix + ChordParser.formatRoman(chord), prompt = prompt(key, cadence, question), kind = TirKind.CHORD,
            level = 5, key = key, tonic = key.tonicAtOrAbove(MidiNote(55)), notes = emptyList(), chords = listOf(chord),
            noteChoices = emptyList(), chordChoices = choices, question = question,
            review = reviewOf(review?.second, prefix + ChordParser.formatRoman(chord)) { code -> byCode(code)?.let { DegreeFormatter.chord(it, notation) } },
        )
    }

    private fun progressionTask(key: Key, cadence: Score, r: Random): TirTask {
        val moves = if (key.mode.hasMinorThird) MINOR_MOVES else MAJOR_MOVES
        val steps = mutableListOf(0)
        while (steps.size < 4) {
            val options = moves.getValue(steps.last()).filter { it != steps.last() }
            steps += options[r.nextInt(options.size)]
        }
        val chords = steps.map { Harmony.diatonicChord(key.mode, it) }
        val choices = (0..6).map { Harmony.diatonicChord(key.mode, it) }
        val question = arranger.chords(chords, key, beatsEach = 1.5, tempoBpm = TEMPO)
        return TirTask(
            itemKey = "tir:L6:" + chords.joinToString("-") { ChordParser.formatRoman(it) }, prompt = prompt(key, cadence, question),
            kind = TirKind.PROGRESSION, level = 6, key = key, tonic = key.tonicAtOrAbove(MidiNote(55)), notes = emptyList(),
            chords = chords, noteChoices = emptyList(), chordChoices = choices, question = question,
        )
    }

    private fun prompt(key: Key, intro: Score?, question: Score) =
        Prompt(title = "?", subtitle = null, audio = intro?.then(question, gapBeats = 1.0) ?: question, key = key)

    override fun evaluate(task: TirTask, answer: Answer): Evaluation {
        val expectedText: String
        val expectedCode: String
        when (task.kind) {
            TirKind.NOTE, TirKind.MELODY -> {
                expectedText = task.notes.joinToString(" ") { DegreeFormatter.degree(it.degree, notation) }
                expectedCode = task.notes.joinToString(" ") { it.degree.toString() }
            }
            TirKind.CHORD -> {
                expectedText = DegreeFormatter.chord(task.chords[0], notation)
                expectedCode = ChordParser.formatRoman(task.chords[0])
            }
            TirKind.PROGRESSION -> {
                expectedText = task.chords.drop(1).joinToString(" ") { DegreeFormatter.chord(it, notation) }
                expectedCode = task.chords.drop(1).joinToString(" ") { ChordParser.formatRoman(it) }
            }
        }
        val contrast = contrast(task, answer)
        val (correct, givenText, givenCode) = when (answer) {
            is Answer.DegreeChoice -> Triple(
                task.kind == TirKind.NOTE && answer.degree sameSoundAs task.notes[0].degree,
                DegreeFormatter.degree(answer.degree, notation),
                answer.degree.toString(),
            )
            is Answer.Formula -> Triple(
                task.kind == TirKind.MELODY && answer.notes.size == task.notes.size &&
                    answer.notes.zip(task.notes).all { (a, e) -> a.degree sameSoundAs e.degree },
                answer.notes.joinToString(" ") { DegreeFormatter.degree(it.degree, notation) },
                answer.notes.joinToString(" ") { it.degree.toString() },
            )
            is Answer.ChordChoice -> Triple(
                task.kind == TirKind.CHORD && sameChord(answer.chord, task.chords[0]),
                DegreeFormatter.chord(answer.chord, notation),
                ChordParser.formatRoman(answer.chord),
            )
            is Answer.ChordFormula -> Triple(
                task.kind == TirKind.PROGRESSION && answer.chords.size == task.chords.size - 1 &&
                    answer.chords.zip(task.chords.drop(1)).all { (a, e) -> sameChord(a, e) },
                answer.chords.joinToString(" ") { DegreeFormatter.chord(it, notation) },
                answer.chords.joinToString(" ") { ChordParser.formatRoman(it) },
            )
            Answer.Pass -> Triple(false, "не знаю", "?")
            else -> Triple(false, "—", "—")
        }
        return Evaluation(
            correct = correct,
            expectedText = expectedText,
            givenText = givenText,
            correction = if (correct) null else contrast?.score ?: correction(task),
            taskHadSound = true,
            confirmation = if (correct) confirmation(task) else null,
            expectedCode = expectedCode,
            givenCode = givenCode,
            contrast = contrast?.line,
        )
    }

    /** O-74: what a wrong answer sounded like, then the right one — and the words for the first. */
    private class Contrast(val score: Score, val line: String)

    /**
     * O-74 (ADR-071): after a miss the user hears what he CHOSE in the same context, then the right answer, and the
     * contrast ends on the right one (the wrong sound is never the last). Only for a single degree or a single chord that
     * was named (not «не знаю»): a chain, a pair or a bass has no single wrong sound to set against.
     */
    private fun contrast(task: TirTask, answer: Answer): Contrast? {
        if (task.dyad || task.simon != null || task.bassOnly) return null
        val mode = task.key.mode
        return when {
            answer is Answer.DegreeChoice && task.kind == TirKind.NOTE && !task.underNote -> {
                if (answer.degree sameSoundAs task.notes.single().degree) return null
                val given = DegreeNote(answer.degree, task.notes.single().octave)
                val line = if (task.over != null) {
                    Contrasts.degreeOver(answer.degree, task.over, mode, notation)
                } else {
                    Contrasts.degree(answer.degree, mode, notation)
                }
                val first = if (task.over != null) {
                    overChord(task.over, task.key, arranger.line(listOf(given), task.key, Voice.TONE, beatsEach = 2.0, tempoBpm = TEMPO, tonicFloor = task.tonic))
                } else {
                    arranger.line(listOf(given), task.key, task.voice, beatsEach = 2.0, tempoBpm = TEMPO, tonicFloor = task.tonic)
                }
                val walk = arranger.line(listOf(given) + Harmony.resolution(given, mode), task.key, task.voice, beatsEach = 0.5, tempoBpm = TEMPO, tonicFloor = task.tonic)
                val right = songTune(task)?.let { task.question.then(it, gapBeats = 0.6) } ?: plainCorrection(task)
                Contrast(first.then(walk, gapBeats = 0.4).then(right, gapBeats = CONTRAST_GAP_BEATS), line)
            }
            answer is Answer.ChordChoice && task.kind == TirKind.CHORD -> {
                if (sameChord(answer.chord, task.chords[0])) return null
                val first = chordQuestion(task, answer.chord)
                val home = arranger.chords(listOf(Harmony.diatonicChord(mode, 0)), task.key, beatsEach = 1.0, tempoBpm = TEMPO)
                Contrast(first.then(task.question, gapBeats = CONTRAST_GAP_BEATS).then(home, gapBeats = 0.25), Contrasts.chord(answer.chord, mode, notation))
            }
            else -> null
        }
    }

    /** The question of [task] as it would have sounded had [chord] been the asked one. */
    private fun chordQuestion(task: TirTask, chord: ChordDegree): Score = when {
        task.underNote -> arranger.chordsOverTonic(listOf(chord), task.key, beatsEach = UNDER_NOTE_CHORD_BEATS, tempoBpm = TEMPO)
        task.from != null -> arranger.chordsOverTonic(listOf(task.from, chord), task.key, beatsEach = ON_TONIC_CHORD_BEATS, tempoBpm = TEMPO)
        task.drone != null -> arranger.chordsOverTonic(listOf(chord), task.key, beatsEach = ON_TONIC_CHORD_BEATS, tempoBpm = TEMPO)
        else -> arranger.chords(listOf(chord), task.key, beatsEach = 2.0, tempoBpm = TEMPO)
    }

    private fun sameChord(a: ChordDegree, b: ChordDegree) = a.root sameSoundAs b.root && a.quality == b.quality

    /** Correct answer: the musical reward — the last note walks home to the tonic. */
    private fun confirmation(task: TirTask): Score = when {
        task.dyad -> dyadApart(task, 0.6)
        songTune(task) != null -> requireNotNull(songTune(task))
        // «Под нотой»: the chord that was played over the humming note goes home.
        task.underNote -> arranger.chords(listOf(task.chords[0], Harmony.diatonicChord(task.key.mode, 0)), task.key, beatsEach = 1.0, tempoBpm = TEMPO)
        else -> plainConfirmation(task)
    }

    /** O-63: the tune of the asked degree, for a single note answered over the drone (not a chain, not a note over a chord). */
    private fun songTune(task: TirTask): Score? =
        if (task.kind == TirKind.NOTE && !task.underNote && task.simon == null && !task.dyad) tune(task.notes.single().degree, task.key) else null

    private fun plainConfirmation(task: TirTask): Score = when (task.kind) {
        TirKind.NOTE, TirKind.MELODY -> {
            val last = task.notes.last()
            arranger.line(listOf(last) + Harmony.resolution(last, task.key.mode), task.key, task.voice, beatsEach = 0.5, tempoBpm = TEMPO, tonicFloor = task.tonic)
        }
        TirKind.CHORD -> arranger.chords(listOf(task.chords[0], Harmony.diatonicChord(task.key.mode, 0)), task.key, beatsEach = 0.75, tempoBpm = TEMPO)
        TirKind.PROGRESSION -> arranger.chords(listOf(Harmony.diatonicChord(task.key.mode, 0)), task.key, beatsEach = 1.0, tempoBpm = TEMPO)
    }

    /** Wrong answer (rule 5): hear the question again, then where it resolves. */
    private fun correction(task: TirTask): Score = when {
        // O-65: together again, then apart and together — and the tune of the upper sound, where the user chose songs
        task.dyad -> task.question.then(dyadApart(task, 1.0), gapBeats = 0.6).let { s ->
            tune(task.notes.single().degree, task.key)?.let { s.then(it, gapBeats = 0.8) } ?: s
        }
        // O-63 (ADR-062): the note again, then the tune it leans on — the correction is still the driver's (rule 5)
        songTune(task) != null -> task.question.then(requireNotNull(songTune(task)), gapBeats = 0.6)
        // «Под нотой»: the chord again over its note, then it goes home.
        task.underNote -> task.question.then(
            arranger.chords(listOf(Harmony.diatonicChord(task.key.mode, 0)), task.key, beatsEach = 1.5, tempoBpm = TEMPO),
            gapBeats = 0.25,
        )
        // O-62 «Бас»: the bass again, then the whole chord on it, then home
        task.bassOnly -> task.question.then(
            arranger.chords(listOf(task.chords[0], Harmony.diatonicChord(task.key.mode, 0)), task.key, beatsEach = 1.4, tempoBpm = TEMPO),
            gapBeats = 0.5,
        )
        // O-59 «Саймон»: the chain again, slowly — which note it was is what has to be heard
        task.simon != null -> {
            val last = task.notes.last()
            val slow = arranger.line(task.notes, task.key, Voice.TONE, beatsEach = SIMON_SLOW_BEATS, tempoBpm = TEMPO, tonicFloor = task.tonic)
            val resolution = arranger.line(listOf(last) + Harmony.resolution(last, task.key.mode), task.key, Voice.TONE, beatsEach = 0.75, tempoBpm = TEMPO, tonicFloor = task.tonic)
            slow.then(resolution, gapBeats = 0.5)
        }
        else -> plainCorrection(task)
    }

    private fun plainCorrection(task: TirTask): Score = when (task.kind) {
        TirKind.NOTE, TirKind.MELODY -> {
            val last = task.notes.last()
            val resolution = arranger.line(listOf(last) + Harmony.resolution(last, task.key.mode), task.key, task.voice, beatsEach = 0.75, tempoBpm = TEMPO, tonicFloor = task.tonic)
            task.question.then(resolution, gapBeats = 0.5)
        }
        TirKind.CHORD -> task.question.then(
            arranger.chords(listOf(Harmony.diatonicChord(task.key.mode, 0)), task.key, beatsEach = 1.0, tempoBpm = TEMPO),
            gapBeats = 0.25,
        )
        TirKind.PROGRESSION -> task.question
    }

    private val TirTask.voice: Voice get() = if (drone != null) Voice.TONE else Voice.PIANO

    companion object {
        const val TEMPO = 120.0

        /** Questions per drone key: long enough to settle into «home», short enough to stay random. */
        const val KEY_BLOCK = 8

        /** Single notes and melodies are heard over the drone; chords keep the cadence. */
        fun usesDrone(level: Int): Boolean = level != 5 && level != 6

        /** O-08: chords under the note (steps of the scale, 0 = I). */
        val CHORD_STEPS_L1 = listOf(0, 3, 4, 5)
        val CHORD_STEPS_L2 = listOf(0, 1, 2, 3, 4, 5)
        private const val OVER_CHORDS_BLOCK = 100
        private const val UNDER_NOTE_BLOCK = 200
        private const val ON_TONIC_BLOCK = 400
        private const val BASS_BLOCK = 500
        private const val TWO_BLOCK = 600
        private const val DUEL_BLOCK = 300

        /** O-46: a chain begins with this many notes and is won at [SIMON_MAX]. */
        const val SIMON_START = 2
        const val SIMON_MAX = 8

        /** O-46: how a chain goes on — steps mostly, a third now and then (in places of the pad). */
        private val SIMON_MOVES = listOf(-2, -1, -1, 1, 1, 2)

        /** O-59: from level 2 the tune also leaps — a ear that only follows the steps has nothing to hold on to. */
        private val SIMON_MOVES_LEAPS = listOf(-4, -3, -2, -1, 1, 2, 3, 4)

        /** O-59: how long each note of a chain lasts (in beats) — slow at first, as fast as before at the top. */
        fun simonBeats(level: Int): Double = when {
            level <= 1 -> 1.5
            level == 2 -> 1.2
            else -> 0.9
        }

        fun simonMoves(level: Int): List<Int> = if (level <= 1) SIMON_MOVES else SIMON_MOVES_LEAPS

        /** O-59: after a miss the chain is heard again slowly, a note at a time. */
        const val SIMON_SLOW_BEATS = 1.6

        /** O-46: the degrees a chain is made of — the scale without its two half-step degrees on level 1, the whole scale on level 2. */
        fun simonPad(mode: Mode, level: Int): List<Degree> =
            if (level <= 1) listOf(0, 1, 2, 4, if (mode.hasMinorThird) 6 else 5).map { mode.degrees[it] } else mode.degrees

        const val SIMON_MINOR_WINDOW = 30
        const val SIMON_MINOR_MIN_TRIES = 15
        const val SIMON_MINOR_MIN_ACCURACY = 0.75

        /** O-86: under [ScalePreference.MIX], Simon starts in major and unlocks 50/50 minor once major is steady. */
        fun simonMinorUnlocked(history: List<AttemptRecord>): Boolean {
            val major = history
                .filter { it.variant == Variant.TIR_SIMON && Key.modeOfLabel(it.keyLabel) == Mode.MAJOR }
                .takeLast(SIMON_MINOR_WINDOW)
            return major.size >= SIMON_MINOR_MIN_TRIES &&
                major.count { it.correct }.toDouble() / major.size >= SIMON_MINOR_MIN_ACCURACY
        }

        /** S-03: right answers in a row that beat a pair. */
        const val DUEL_GOAL = 10

        /**
         * S-03: the pairs most people confuse, for when the user's own statistics have none yet (or they are all
         * beaten): the stable tones with each other, then the neighbours.
         */
        val DUEL_DEFAULTS: List<Pair<Degree, Degree>> =
            listOf(3 to 5, 1 to 5, 2 to 4, 4 to 5, 6 to 7, 1 to 3, 2 to 3, 5 to 6).map { (a, b) -> Degree(a) to Degree(b) }

        /** Default duel pairs for natural minor when no custom confusion pairs are passed and [ScalePreference.MINOR] is chosen. */
        val DUEL_DEFAULTS_MINOR: List<Pair<Degree, Degree>> =
            listOf("♭3" to "5", "1" to "5", "2" to "4", "4" to "5", "♭6" to "♭7", "1" to "♭3", "2" to "♭3", "5" to "♭6")
                .map { (a, b) -> Degree.parse(a) to Degree.parse(b) }

        private fun normalizePairs(pairs: List<Pair<Degree, Degree>>): List<List<Degree>> = pairs
            .filter { !(it.first sameSoundAs it.second) }
            .map { listOf(it.first, it.second).sortedBy { d -> d.semitones } }
            .distinctBy { pair -> pair.map { it.semitones } }

        /** Item keys of a duel: «tir:duel:3~5:» + the asked degree. Not «tir:L…», so the duel stays out of the confusion matrix it is built from. */
        fun duelPrefix(pair: List<Degree>): String = "tir:duel:" + pair.joinToString("~") + ":"

        /** O-40: how long the asked chord is held (beats at [TEMPO]). */
        const val UNDER_NOTE_CHORD_BEATS = 2.0

        /** O-68: the chord of «Над аккордами» rings this long, the note joins it this much later, above it. */
        const val OVER_CHORD_BEATS = 3.0
        const val OVER_NOTE_DELAY_BEATS = 1.0
        val OVER_NOTE_RANGE = 62..81

        /** «Аккорд над тоникой»: the chord rings this long over the hum. */
        const val ON_TONIC_CHORD_BEATS = 2.0

        /** O-74: the pause between what was chosen and the right answer. */
        const val CONTRAST_GAP_BEATS = 0.8

        /** «Аккорд над тоникой»: the steps (0 = I) asked on [level]: I IV V, then vi, then ii and iii, then all seven. */
        val ON_TONIC_STEPS = listOf(listOf(0, 3, 4), listOf(0, 3, 4, 5), listOf(0, 1, 2, 3, 4, 5), (0..6).toList())

        /** «Созвучие»: the intervals (semitones; 0 — the octave) asked on each level. */
        val DYAD_STEPS = listOf(listOf(0, 3, 4, 7), listOf(0, 3, 4, 5, 7, 8, 9), (0..11).toList(), (0..11).toList())
        private const val DYAD_LOW = 52
        private const val DYAD_WIDE_LOW = 45
        private const val DYAD_WIDE_SPAN = 16
        const val DYAD_BEATS = 2.5
        const val DYAD_TARGET_MS = 3_500L

        /** «Бас»: how long the bass is held (beats at [TEMPO]). */
        const val BASS_BEATS = 2.5

        /** «Два аккорда»: the steps (0 = I) a move may lead to on [level], and those it may start from. */
        val TWO_STEPS = listOf(listOf(3, 4), listOf(3, 4, 5, 1), listOf(0, 3, 4, 5), (0..6).toList())
        val TWO_FROM = listOf(listOf(0), listOf(0), listOf(0, 3, 4, 5), (0..6).toList())

        fun onTonicPad(mode: Mode, level: Int): List<ChordDegree> =
            ON_TONIC_STEPS[level.coerceIn(1, ON_TONIC_STEPS.size) - 1].map { Harmony.diatonicChord(mode, it) }

        /** «Под нотой»: the chords that can be under the note on [level] (vii° never). */
        fun underNotePad(mode: Mode, level: Int): List<ChordDegree> =
            (if (level <= 1) CHORD_STEPS_L1 else CHORD_STEPS_L2).map { Harmony.diatonicChord(mode, it) }

        /** The triad's tones as degrees of [mode] (a tone outside the mode keeps its canonical name). */
        fun chordTones(chord: ChordDegree, mode: Mode): List<Degree> = chord.quality.intervals.take(3).map { i ->
            val semis = Math.floorMod(chord.root.semitones + i, 12)
            mode.degrees.firstOrNull { it.semitones == semis } ?: Degree.canonical(semis)
        }

        /** Whether [degree] is one of the triad tones of [chord]. */
        fun holds(chord: ChordDegree, degree: Degree): Boolean =
            chord.quality.intervals.take(3).any { Math.floorMod(chord.root.semitones + it, 12) == Math.floorMod(degree.semitones, 12) }

        /** O-06: while earlier days' misses wait, this share of questions comes from them. */
        const val REVIEW_SHARE = 0.7
        const val MAX_REVIEW_ASKS = 3
        private const val NOTE_GROUP = "note:"
        private const val CHORD_GROUP = "chord:"

        /**
         * Review key of a Tir attempt: single notes merge across levels 1–3 and 7 («note:♭3»), so a
         * degree missed on one level comes back on another; chords of level 5 are «chord:ii».
         * Melodies and progressions are not reviewed item by item (null).
         */
        fun reviewKey(itemKey: String): String? {
            val code = itemKey.substringAfterLast(':')
            return when {
                itemKey.startsWith("tir:L5:") -> CHORD_GROUP + code
                itemKey.startsWith("tir:L1:") || itemKey.startsWith("tir:L2:") || itemKey.startsWith("tir:L3:") || itemKey.startsWith("tir:L7:") -> NOTE_GROUP + code
                else -> null
            }
        }

        /** Level 1 asks mostly these; the other scale degrees come as guests. */
        val CORE = listOf(Degree.ONE, Degree.THREE, Degree.FIVE)
        val CORE_MINOR = listOf(Degree.ONE, Mode.MINOR.degrees[2], Degree.FIVE)

        /** Level 1 tonic-triad anchors for [mode]: 1·3·5 in major, 1·♭3·5 in minor. */
        fun coreOf(mode: Mode): List<Degree> = if (mode.hasMinorThird) CORE_MINOR else CORE
        const val GUEST_SHARE = 0.25
        val MODAL_LEVEL_MODES = listOf(Mode.DORIAN, Mode.PHRYGIAN, Mode.HARMONIC_MINOR)

        /** Functional moves between diatonic steps (0 = I … 6 = vii°). */
        private val MAJOR_MOVES = mapOf(
            0 to listOf(3, 4, 5, 1, 2), 1 to listOf(4, 6, 3), 2 to listOf(5, 3), 3 to listOf(4, 0, 1, 5),
            4 to listOf(0, 5, 3), 5 to listOf(1, 3, 4), 6 to listOf(0, 2),
        )
        private val MINOR_MOVES = mapOf(
            0 to listOf(3, 5, 6, 2, 4), 1 to listOf(4, 0), 2 to listOf(5, 3, 6), 3 to listOf(0, 6, 4, 5),
            4 to listOf(0, 5), 5 to listOf(6, 2, 3), 6 to listOf(2, 0, 5),
        )

        /** «Над аккордами»: a little slower than over the drone — the ear has to hold the key. */
        const val OVER_CHORDS_TARGET_MS = 3_000L

        /** «Под нотой»: a chord takes a moment longer to place than a single note. */
        const val UNDER_NOTE_TARGET_MS = 3_500L

        /** «Бас» and «Два аккорда»: as long as a chord over the tonic. */
        const val BASS_TARGET_MS = 4_000L
        const val TWO_CHORDS_TARGET_MS = 4_500L

        /** «Аккорд над тоникой»: a step of the key named in four seconds. */
        const val ON_TONIC_TARGET_MS = 4_000L

        /** Median-latency targets for promotion, per level (ROADMAP G-02). */
        const val MINOR_SHARE = 0.3
        const val MINOR_SHARE_LEARNING = 0.7

        /** Answers per mode that make a half of level 2 learnt (two halves — one [LevelRules.SLOW] window). */
        const val HALF_WINDOW = 30

        /**
         * O-27: where level 2 («все 7 ступеней») stands, mode by mode. [minorRight] and [majorRight] count right
         * answers among the last [HALF_WINDOW] of that mode — what the level's caption shows.
         */
        data class Halves(val major: Boolean, val minor: Boolean, val majorRight: Int, val minorRight: Int)

        fun halves(history: List<AttemptRecord>): Halves {
            val level2 = history.filter { it.variant == Variant.TIR_CLASSIC && it.level == 2 }
            fun of(mode: Mode) = level2.filter { Key.modeOfLabel(it.keyLabel) == mode }
            fun right(mode: Mode) = of(mode).takeLast(HALF_WINDOW).count { it.correct }
            val target = promotionTargetMs(2)
            return Halves(
                major = LevelRules.steady(of(Mode.MAJOR), target, HALF_WINDOW),
                minor = LevelRules.steady(of(Mode.MINOR), target, HALF_WINDOW),
                majorRight = right(Mode.MAJOR), minorRight = right(Mode.MINOR),
            )
        }

        /** Level 2 opens level 3 only with both halves learnt; the other levels have no halves. */
        fun halvesAllow(level: Int, history: List<AttemptRecord>): Boolean = level != 2 || halves(history).let { it.major && it.minor }

        fun promotionTargetMs(level: Int): Long = when (level) {
            4 -> 5_000
            6 -> 8_000
            else -> 2_500
        }
    }
}
