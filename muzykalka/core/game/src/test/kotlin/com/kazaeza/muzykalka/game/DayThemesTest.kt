package com.kazaeza.muzykalka.game

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DayThemesTest {
    private val singClosed = SingUnlock.Status(open = false, tries = 0, correct = 0)
    private val singOpen = SingUnlock.Status(open = true, tries = 20, correct = 16)
    private val forbidden = setOf(
        Variant.TIR_DUEL,
        Variant.TIR_OVER_CHORDS,
        Variant.TIR_LOOP3,
        Variant.FORMULA_ALOUD,
        Variant.TIR_NEXT,
        Variant.TIR_SONG,
    )

    @Test
    fun `catalog defines 7 focused non-guitar themes with clean metadata`() {
        assertEquals(7, DayThemes.ALL.size)
        assertEquals(7, DayThemes.ALL.map { it.id }.toSet().size)
        assertEquals(3, DayThemes.ALL.count { it.category == ThemeCategory.CORE_TIR })
        assertEquals(4, DayThemes.ALL.count { it.category == ThemeCategory.CONTRAST })
        assertNull(DayThemes.byId("NO_SUCH_THEME"))
        for (theme in DayThemes.ALL) {
            assertEquals(theme, DayThemes.byId(theme.id))
            assertTrue(theme.drills.size in 1..3, theme.id)
            assertEquals(theme.drills.size, theme.drills.map { it.variant }.toSet().size, theme.id)
            assertTrue(theme.drills.all { it.minutes >= 1.0 }, theme.id)
            assertTrue(theme.drills.none { it.variant in forbidden }, "${theme.id}: forbidden drill")
            assertTrue(theme.drills.none { it.variant.guitar == GuitarNeed.REQUIRED }, "${theme.id}: non-guitar")
            assertEquals(theme.drills, DailySet.available(theme.drills, "0.1"), theme.id)
        }
        assertEquals(ScalePreference.MINOR, DayThemes.TIR_MINOR.scalePreference)
        assertEquals(mapOf(Variant.TIR_CLASSIC to 2), DayThemes.TIR_MINOR.maxLevelByVariant)
        assertTrue(DayThemes.VOICE_EAR.requiresVoice)
        assertTrue(DayThemes.ALL.filter { it != DayThemes.VOICE_EAR }.none { it.requiresVoice })
    }

    @Test
    fun `pickForDay returns 3 distinct themes, honors quiet mode, and rotates cleanly on shuffle`() {
        for (quiet in listOf(false, true)) {
            val day10 = DayThemes.pickForDay(10L, quiet = quiet)
            assertEquals(day10, DayThemes.pickForDay(10L, quiet = quiet), "deterministic")
            assertEquals(3, day10.size)
            assertEquals(3, day10.map { it.id }.toSet().size)
            assertEquals(ThemeCategory.CORE_TIR, day10[0].category)
            assertEquals(ThemeCategory.CONTRAST, day10[1].category)
            assertEquals(ThemeCategory.CONTRAST, day10[2].category)
            if (quiet) assertTrue(day10.none { it.requiresVoice })

            val shifted1 = DayThemes.pickForDay(10L, quiet = quiet, shuffleOffset = 1)
            val shifted2 = DayThemes.pickForDay(10L, quiet = quiet, shuffleOffset = 2)
            assertNotEquals(day10.map { it.id }, shifted1.map { it.id })
            assertNotEquals(shifted1.map { it.id }, shifted2.map { it.id })
            assertNotEquals(day10.map { it.id }, shifted2.map { it.id })
        }

        val coreRotation = (0L..2L).map { DayThemes.pickForDay(it, quiet = false).first().id }.toSet()
        assertEquals(setOf("PURE_TIR", "TIR_SIMON", "TIR_MINOR"), coreRotation)
    }

    @Test
    fun `buildPlan scales every theme to every budget without fillers and merges SingUnlock duplicates`() {
        for (theme in DayThemes.ALL) {
            for (budget in SetBuilder.BUDGET_OPTIONS) {
                for (quiet in listOf(false, true)) {
                    for (singing in listOf(singClosed, singOpen)) {
                        val plan = DayThemes.buildPlan(theme, budget, quiet, singing)
                        assertEquals(budget.toDouble(), plan.sumOf { it.minutes }, 1e-9, "${theme.id} b=$budget q=$quiet")
                        assertTrue(plan.all { it.minutes >= 1.0 }, "${theme.id} Rule 6")
                        assertEquals(plan.size, plan.map { it.variant }.toSet().size, "${theme.id} unique")
                        if (quiet) assertTrue(plan.none { it.variant in Training.VOICE }, "${theme.id} quiet")
                        if (!quiet) {
                            val expectedVariants = theme.drills.map {
                                if (!singing.open && it.variant == Variant.KAMERTON_SING) Variant.KAMERTON_SEARCH else it.variant
                            }.toSet()
                            assertTrue(plan.all { it.variant in expectedVariants }, "${theme.id} no fillers")
                        }
                    }
                }
            }
        }

        val voiceClosed = DayThemes.buildPlan(DayThemes.VOICE_EAR, 20, quiet = false, singing = singClosed)
        assertEquals(listOf(SetSegment(Variant.TIR_CLASSIC, 5.0), SetSegment(Variant.KAMERTON_SEARCH, 15.0)), voiceClosed)
    }
}
