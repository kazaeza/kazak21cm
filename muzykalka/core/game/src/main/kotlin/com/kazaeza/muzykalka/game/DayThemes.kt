package com.kazaeza.muzykalka.game

/** Whether a [DayTheme] trains core Tir / degree recognition or offers a contrasting musical focus. */
enum class ThemeCategory { CORE_TIR, CONTRAST }

/** A focused thematic daily session (1–3 cohesive blocks, zero medley clutter). */
data class DayTheme(
    val id: String,
    val ru: String,
    val subtitle: String,
    val category: ThemeCategory,
    val requiresVoice: Boolean = false,
    val scalePreference: ScalePreference? = null,
    val minLevelByVariant: Map<Variant, Int> = emptyMap(),
    val maxLevelByVariant: Map<Variant, Int> = emptyMap(),
    val drills: List<SetSegment>,
)

/**
 * O-86: 7 focused thematic sets replacing the old 7-mode daily medley.
 * Each day offers 3 themes: 1 [ThemeCategory.CORE_TIR] + 2 [ThemeCategory.CONTRAST].
 */
object DayThemes {
    val PURE_TIR = DayTheme(
        id = "PURE_TIR",
        ru = "Чистый Тир",
        subtitle = "Ступени лада без переключений — мажор и минор 50/50",
        category = ThemeCategory.CORE_TIR,
        drills = listOf(SetSegment(Variant.TIR_CLASSIC, 20.0)),
    )

    val TIR_SIMON = DayTheme(
        id = "TIR_SIMON",
        ru = "Тир и Саймон",
        subtitle = "Разогрев в Тире и глубокая прокачка мелодических цепочек",
        category = ThemeCategory.CORE_TIR,
        drills = listOf(
            SetSegment(Variant.TIR_CLASSIC, 10.0),
            SetSegment(Variant.TIR_SIMON, 10.0),
        ),
    )

    val TIR_MINOR = DayTheme(
        id = "TIR_MINOR",
        ru = "Тир: Минор",
        subtitle = "Прицельно 7 ступеней натурального минора, без хроматики",
        category = ThemeCategory.CORE_TIR,
        scalePreference = ScalePreference.MINOR,
        maxLevelByVariant = mapOf(Variant.TIR_CLASSIC to 2),
        drills = listOf(SetSegment(Variant.TIR_CLASSIC, 20.0)),
    )

    val INTERVALS_COLOR = DayTheme(
        id = "INTERVALS_COLOR",
        ru = "Созвучия и краски",
        subtitle = "Интервалы разом, окраска трезвучий и характер лада",
        category = ThemeCategory.CONTRAST,
        drills = listOf(
            SetSegment(Variant.TIR_DYAD, 8.0),
            SetSegment(Variant.TIR_COLOR, 7.0),
            SetSegment(Variant.TIR_MODE, 5.0),
        ),
    )

    val CHORDS_BASICS = DayTheme(
        id = "CHORDS_BASICS",
        ru = "Аккорды с нуля",
        subtitle = "Дом · Уход · Напряжение, аккорд над тоникой и бас",
        category = ThemeCategory.CONTRAST,
        drills = listOf(
            SetSegment(Variant.TIR_LAYERS, 7.0),
            SetSegment(Variant.TIR_ON_TONIC, 7.0),
            SetSegment(Variant.TIR_BASS, 6.0),
        ),
    )

    val VOICE_EAR = DayTheme(
        id = "VOICE_EAR",
        ru = "Голос и слух",
        subtitle = "Настройка уха в Тире и пропевка ступеней голосом",
        category = ThemeCategory.CONTRAST,
        requiresVoice = true,
        drills = listOf(
            SetSegment(Variant.TIR_CLASSIC, 5.0),
            SetSegment(Variant.KAMERTON_SEARCH, 8.0),
            SetSegment(Variant.KAMERTON_SING, 7.0),
        ),
    )

    val NECK_HEAD = DayTheme(
        id = "NECK_HEAD",
        ru = "Гриф в голове",
        subtitle = "Связка «звук → место на грифе» без гитары в руках",
        category = ThemeCategory.CONTRAST,
        drills = listOf(
            SetSegment(Variant.TIR_CLASSIC, 6.0),
            SetSegment(Variant.HUNT_REVERSE, 14.0),
        ),
    )

    val ALL: List<DayTheme> = listOf(
        PURE_TIR,
        TIR_SIMON,
        TIR_MINOR,
        INTERVALS_COLOR,
        CHORDS_BASICS,
        VOICE_EAR,
        NECK_HEAD,
    )

    fun byId(id: String): DayTheme? = ALL.firstOrNull { it.id == id }

    /**
     * Deterministically pick 3 distinct themes for ([daySeed], [shuffleOffset]):
     * Slot 1 = 1 [ThemeCategory.CORE_TIR] (softly prioritizes [TIR_MINOR]/[PURE_TIR] while L2 minor isn't steady yet,
     * still rotating through all 3 core themes); Slots 2–3 = 2 distinct [ThemeCategory.CONTRAST] themes
     * (excluding [DayTheme.requiresVoice] when [quiet] is true).
     */
    fun pickForDay(
        daySeed: Long,
        quiet: Boolean,
        history: List<AttemptRecord> = emptyList(),
        shuffleOffset: Int = 0,
    ): List<DayTheme> {
        val minorNeedsWork = !TirDriver.halves(history).minor
        val coreOrdered = (if (minorNeedsWork) listOf(TIR_MINOR, PURE_TIR, TIR_SIMON) else listOf(PURE_TIR, TIR_SIMON, TIR_MINOR))
            .filter { !quiet || !it.requiresVoice }
        val coreIdx = Math.floorMod(daySeed + shuffleOffset.toLong(), coreOrdered.size.toLong()).toInt()
        val slot1 = coreOrdered[coreIdx]

        val contrastPool = ALL.filter { it.category == ThemeCategory.CONTRAST && (!quiet || !it.requiresVoice) }
        val pairs = buildList {
            for (i in contrastPool.indices) {
                for (j in i + 1 until contrastPool.size) {
                    add(contrastPool[i] to contrastPool[j])
                }
            }
        }
        val pairIdx = Math.floorMod(daySeed + shuffleOffset.toLong(), pairs.size.toLong()).toInt()
        val (slot2, slot3) = pairs[pairIdx]
        return listOf(slot1, slot2, slot3)
    }

    /**
     * Build the duration-scaled segment plan for [theme]: applies version filter, [SingUnlock],
     * duplicate-minute merging, [SetBuilder.applyQuiet], and [SetBuilder.scale] (no fillers).
     */
    fun buildPlan(
        theme: DayTheme,
        targetMinutes: Int,
        quiet: Boolean,
        singing: SingUnlock.Status,
        appVersion: String = "0.1",
    ): List<SetSegment> {
        val available = DailySet.available(theme.drills, appVersion)
        val afterSing = mergeDuplicates(SingUnlock.plan(available, singing))
        val afterQuiet = mergeDuplicates(SetBuilder.applyQuiet(afterSing, quiet))
        return SetBuilder.scale(afterQuiet, targetMinutes)
    }

    private fun mergeDuplicates(plan: List<SetSegment>): List<SetSegment> {
        val merged = LinkedHashMap<Variant, Double>()
        for (segment in plan) {
            if (segment.minutes <= 0.0) continue
            merged[segment.variant] = (merged[segment.variant] ?: 0.0) + segment.minutes
        }
        return merged.map { (variant, minutes) -> SetSegment(variant, minutes) }
    }
}
