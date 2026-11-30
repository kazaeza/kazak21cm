package com.kazaeza.muzykalka.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kazaeza.muzykalka.game.ScalePreference
import com.kazaeza.muzykalka.music.ChordInstrument
import com.kazaeza.muzykalka.music.DEFAULT_A4_HZ
import com.kazaeza.muzykalka.music.DegreeNotation
import com.kazaeza.muzykalka.music.HintStyle
import com.kazaeza.muzykalka.music.NoteNaming
import com.kazaeza.muzykalka.music.OrbBody
import com.kazaeza.muzykalka.music.TapSound
import com.kazaeza.muzykalka.music.ToneTimbre
import com.kazaeza.muzykalka.music.Tuning
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/** Everything on the «Настройки» screen. Defaults answer the plan's open questions; all changeable. */
@Serializable
data class Settings(
    val tuningId: String = Tuning.STANDARD.id,
    val fretCount: Int = 22,
    /** AudioDeviceInfo.id of the preferred input (USB interface); null = built-in mic. */
    val inputDeviceId: Int? = null,
    val degreeNotation: DegreeNotation = DegreeNotation.ARABIC,
    val noteNaming: NoteNaming = NoteNaming.LATIN,
    /** Spoken orders/keys use Russian syllables regardless of [noteNaming]. */
    val speakKeys: Boolean = true,
    val headphones: Boolean = false,
    val a4Hz: Double = DEFAULT_A4_HZ,
    val dailyMinutes: Int = 20,
    /** Study day starts at this local hour (see core:srs StudyDay). */
    val dayStartHour: Int = 4,
    val leftHanded: Boolean = false,
    /** Haptic feedback in games. */
    val haptics: Boolean = true,
    /**
     * O-36/O-39: how the drone and the note over it sound. The glass was the user's pick on the second lab page
     * (before it: the hum, and the others stay as choices).
     */
    val toneTimbre: ToneTimbre = ToneTimbre.GLASS,
    /** O-36: the wooden tap on buttons; null = no taps. */
    val tapSound: TapSound? = TapSound.TICK,
    /** O-36: volume of the taps, 0…2 (the lab page's slider; the user asked for the quietest, so it starts low). */
    val tapVolume: Float = 0.35f,
    /** O-36: a small room around notes and taps. */
    val room: Boolean = true,
    /** O-38: what the sphere of the Tir is made of. The thread was the user's pick on the second lab page. */
    val orbBody: OrbBody = OrbBody.THREAD,
    /** O-57: what a hint after a miss is made of — the feel of the sound in words, or a song everyone knows. */
    val hintStyle: HintStyle = HintStyle.FEEL,
    /** O-82: what strikes a chord the app plays by itself (a tap on a chord, the band of the loops) — the piano was the user's pick. */
    val chordInstrument: ChordInstrument = ChordInstrument.PIANO,
    /** Quiet mode: skips voice/singing/mic-requiring tasks (e.g. on transit or at night). */
    val quietMode: Boolean = false,
    /** Software microphone pre-gain in dB (0..24) applied before pitch detection and RMS. */
    val micBoostDb: Int = 12,
    /** Currently selected guided learning track ID (e.g. STEPS_BASE). */
    val activeTrackId: String = "STEPS_BASE",
    /** Preferred scale mode for Tir and Kamerton drills (Major, Minor, or 50/50 Mix). */
    val scalePreference: ScalePreference = ScalePreference.MIX,
) {
    val tuning: Tuning get() = Tuning.byId(tuningId) ?: Tuning.STANDARD
}

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    private object K {
        val TUNING = stringPreferencesKey("tuning")
        val FRETS = intPreferencesKey("frets")
        val INPUT = intPreferencesKey("input_device")
        val NOTATION = stringPreferencesKey("degree_notation")
        val NAMING = stringPreferencesKey("note_naming")
        val SPEAK = booleanPreferencesKey("speak_keys")
        val PHONES = booleanPreferencesKey("headphones")
        val A4 = doublePreferencesKey("a4")
        val MINUTES = intPreferencesKey("daily_minutes")
        val DAY_START = intPreferencesKey("day_start_hour")
        val LEFTY = booleanPreferencesKey("left_handed")
        val HAPTICS = booleanPreferencesKey("haptics")
        /**
         * O-39: a new key on purpose. [SettingsRepository.update] writes every key, so a phone that ever saved a
         * setting holds «tone_timbre = HUM» — the old default, not a choice — and reading it would hide the new default.
         */
        val SOUND = stringPreferencesKey("sound_kit")
        val TAP_SOUND = stringPreferencesKey("tap_sound")
        val TAP_VOLUME = floatPreferencesKey("tap_volume")
        val ROOM = booleanPreferencesKey("room")
        val ORB = stringPreferencesKey("orb_body")
        val HINTS = stringPreferencesKey("hint_style")
        val CHORDS = stringPreferencesKey("chord_instrument")
        val QUIET_MODE = booleanPreferencesKey("quiet_mode")
        val MIC_BOOST_DB = intPreferencesKey("mic_boost_db")
        val ACTIVE_TRACK_ID = stringPreferencesKey("active_track_id")
        val SCALE_PREFERENCE = stringPreferencesKey("scale_preference")
    }

    private companion object {
        /** DataStore has no null: «no taps» is stored as this word. */
        const val TAPS_OFF = "OFF"
    }

    val settings: Flow<Settings> = store.data.map(::read)

    /** Read-modify-write of the whole object keeps call sites simple: `update { it.copy(a4Hz = 442.0) }`. */
    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { p ->
            val next = transform(read(p))
            p[K.TUNING] = next.tuningId
            p[K.FRETS] = next.fretCount
            if (next.inputDeviceId == null) p.remove(K.INPUT) else p[K.INPUT] = next.inputDeviceId
            p[K.NOTATION] = next.degreeNotation.name
            p[K.NAMING] = next.noteNaming.name
            p[K.SPEAK] = next.speakKeys
            p[K.PHONES] = next.headphones
            p[K.A4] = next.a4Hz
            p[K.MINUTES] = next.dailyMinutes
            p[K.DAY_START] = next.dayStartHour
            p[K.LEFTY] = next.leftHanded
            p[K.HAPTICS] = next.haptics
            p[K.SOUND] = next.toneTimbre.name
            p[K.TAP_SOUND] = next.tapSound?.name ?: TAPS_OFF
            p[K.TAP_VOLUME] = next.tapVolume
            p[K.ROOM] = next.room
            p[K.ORB] = next.orbBody.name
            p[K.HINTS] = next.hintStyle.name
            p[K.CHORDS] = next.chordInstrument.name
            p[K.QUIET_MODE] = next.quietMode
            p[K.MIC_BOOST_DB] = next.micBoostDb.coerceIn(0, 24)
            p[K.ACTIVE_TRACK_ID] = next.activeTrackId
            p[K.SCALE_PREFERENCE] = next.scalePreference.name
        }
    }

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            tuningId = p[K.TUNING] ?: d.tuningId,
            fretCount = p[K.FRETS] ?: d.fretCount,
            inputDeviceId = p[K.INPUT],
            degreeNotation = p[K.NOTATION]?.let { runCatching { DegreeNotation.valueOf(it) }.getOrNull() } ?: d.degreeNotation,
            noteNaming = p[K.NAMING]?.let { runCatching { NoteNaming.valueOf(it) }.getOrNull() } ?: d.noteNaming,
            speakKeys = p[K.SPEAK] ?: d.speakKeys,
            headphones = p[K.PHONES] ?: d.headphones,
            a4Hz = p[K.A4] ?: d.a4Hz,
            dailyMinutes = p[K.MINUTES] ?: d.dailyMinutes,
            dayStartHour = p[K.DAY_START] ?: d.dayStartHour,
            leftHanded = p[K.LEFTY] ?: d.leftHanded,
            haptics = p[K.HAPTICS] ?: d.haptics,
            toneTimbre = p[K.SOUND]?.let { runCatching { ToneTimbre.valueOf(it) }.getOrNull() } ?: d.toneTimbre,
            tapSound = when (val t = p[K.TAP_SOUND]) {
                null -> d.tapSound
                TAPS_OFF -> null
                else -> runCatching { TapSound.valueOf(t) }.getOrNull() ?: d.tapSound
            },
            tapVolume = (p[K.TAP_VOLUME] ?: d.tapVolume).coerceIn(0f, 2f),
            room = p[K.ROOM] ?: d.room,
            orbBody = p[K.ORB]?.let { runCatching { OrbBody.valueOf(it) }.getOrNull() } ?: d.orbBody,
            hintStyle = p[K.HINTS]?.let { runCatching { HintStyle.valueOf(it) }.getOrNull() } ?: d.hintStyle,
            chordInstrument = p[K.CHORDS]?.let { runCatching { ChordInstrument.valueOf(it) }.getOrNull() } ?: d.chordInstrument,
            quietMode = p[K.QUIET_MODE] ?: d.quietMode,
            micBoostDb = (p[K.MIC_BOOST_DB] ?: d.micBoostDb).coerceIn(0, 24),
            activeTrackId = p[K.ACTIVE_TRACK_ID] ?: d.activeTrackId,
            scalePreference = p[K.SCALE_PREFERENCE]?.let { runCatching { ScalePreference.valueOf(it) }.getOrNull() } ?: d.scalePreference,
        )
    }

    suspend fun setScalePreference(pref: ScalePreference) = update { it.copy(scalePreference = pref) }

    /** Replaces everything (backup import). */
    suspend fun replace(settings: Settings) = update { settings }
}
