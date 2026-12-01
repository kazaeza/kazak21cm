package com.kazaeza.muzykalka.feature.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kazaeza.muzykalka.LocalAppGraph
import com.kazaeza.muzykalka.feature.common.APP_STAGE
import com.kazaeza.muzykalka.feature.common.IconBubble
import com.kazaeza.muzykalka.feature.common.ScreenFrame
import com.kazaeza.muzykalka.feature.common.plural
import com.kazaeza.muzykalka.feature.common.ruDate
import com.kazaeza.muzykalka.game.DailySet
import com.kazaeza.muzykalka.game.ScalePreference
import com.kazaeza.muzykalka.game.SetBuilder
import com.kazaeza.muzykalka.game.SetSegment
import com.kazaeza.muzykalka.game.TrackProgress
import com.kazaeza.muzykalka.game.Tracks
import com.kazaeza.muzykalka.game.Training
import com.kazaeza.muzykalka.game.Variant
import com.kazaeza.muzykalka.music.DegreeFormatter
import com.kazaeza.muzykalka.music.DegreeNotation
import com.kazaeza.muzykalka.ui.component.AppGlyph
import com.kazaeza.muzykalka.ui.component.AppIcon
import com.kazaeza.muzykalka.ui.component.Badge
import com.kazaeza.muzykalka.ui.component.ChoiceRow
import com.kazaeza.muzykalka.ui.component.CountUpText
import com.kazaeza.muzykalka.ui.component.DegreeChip
import com.kazaeza.muzykalka.ui.component.GhostButton
import com.kazaeza.muzykalka.ui.component.GlassCard
import com.kazaeza.muzykalka.ui.component.IconChip
import com.kazaeza.muzykalka.ui.component.SectionLabel
import com.kazaeza.muzykalka.ui.component.StatPill
import com.kazaeza.muzykalka.ui.component.TrackProgressBar
import com.kazaeza.muzykalka.ui.theme.Accents
import com.kazaeza.muzykalka.ui.theme.DegreeColors
import com.kazaeza.muzykalka.ui.theme.Juicy
import com.kazaeza.muzykalka.ui.theme.Numbers
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * «Сегодня» (O-86) — 3 focused thematic non-guitar sets of the day with duration/quiet/shuffle controls,
 * guided tracks with live mastery, and a clearly separated bottom section for physical-guitar practice.
 */
@Composable
fun TodayScreen(
    @Suppress("UNUSED_PARAMETER") onStartSet: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onShortSet: () -> Unit = {},
    onSettings: () -> Unit,
    onPlay: (Variant) -> Unit,
    onFeel: () -> Unit,
    onLibrary: () -> Unit,
    onOpenSong: (String) -> Unit = {},
    onTraining: (Training) -> Unit = {},
    onTrack: (String) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onStartDaily: ((Int) -> Unit)? = null,
    onTheme: (String, Int) -> Unit = { _, _ -> },
) {
    val graph = LocalAppGraph.current
    val vm: TodayViewModel = viewModel { TodayViewModel(graph) }
    val ui by vm.ui.collectAsStateWithLifecycle()

    ScreenFrame(
        title = "Сегодня",
        subtitle = ruDate(ui.date),
        accent = Accents.Hero,
        actions = { IconBubble(AppIcon.SETTINGS, onSettings, description = "Настройки") },
    ) {
        item(key = "hero") {
            GlassCard(Modifier.fillMaxWidth(), accent = Accents.Hero, contentPadding = 20.dp) {
                SectionLabel("За неделю", color = Juicy.TextDim)
                Row(verticalAlignment = Alignment.Bottom) {
                    CountUpText(ui.weekMinutes, MaterialTheme.typography.displayLarge, colors = Accents.Hero)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${plural(ui.weekMinutes, "минута", "минуты", "минут")} практики",
                        style = MaterialTheme.typography.titleMedium,
                        color = Juicy.TextDim,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    MiniStat(ui.answersToday, plural(ui.answersToday, "ответ", "ответа", "ответов") + " сегодня")
                    MiniStat(ui.streak, plural(ui.streak, "день", "дня", "дней") + " подряд")
                    if (ui.playableNow > 0) MiniStat(ui.playableNow, plural(ui.playableNow, "песня", "песни", "песен") + " с ходу")
                }
            }
        }
        if (ui.libraryCount > 0) {
            item(key = "pills") { StatPill("", "повторить: ${ui.dueCount}", colors = Accents.Taper) }
        }
        item(key = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceRow(
                    options = SetBuilder.BUDGET_OPTIONS,
                    selected = ui.dailyMinutes,
                    label = { "$it мин" },
                    onSelect = vm::setMinutes,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconChip(
                        icon = if (ui.quietMode) AppIcon.VOLUME_OFF else AppIcon.MIC,
                        text = if (ui.quietMode) "Тихо · без голоса" else "С голосом",
                        selected = ui.quietMode,
                        onClick = { vm.setQuietMode(!ui.quietMode) },
                        modifier = Modifier.weight(1f),
                    )
                    IconChip(
                        icon = AppIcon.REPLAY,
                        text = "Другие 3",
                        selected = false,
                        onClick = vm::shuffleThemes,
                        accent = Juicy.Cyan,
                    )
                }
            }
        }
        item(key = "themes-header") { SectionLabel("3 сета на сегодня") }
        ui.themes.forEach { card ->
            item(key = "theme-${card.theme.id}") {
                ThemeCard(card, onClick = { onTheme(card.theme.id, ui.dailyMinutes) })
            }
        }
        item(key = "tracks-header") { SectionLabel("Программы без гитары") }
        ui.nonGuitarTracks.forEach { tp ->
            item(key = "track-${tp.track.id}") {
                TrackCard(tp, active = tp.track.id == ui.activeTrackId, onClick = { onTrack(tp.track.id) })
            }
        }
        item(key = "just-play") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Просто Тир", onClick = { onPlay(Variant.TIR_CLASSIC) }, modifier = Modifier.weight(1f), colors = Accents.Tir)
                GhostButton("Вайб ступеней", onClick = onFeel, modifier = Modifier.weight(1f), colors = Accents.Tir)
            }
        }
        ui.songOfDay?.let { song ->
            item(key = "song-of-day") { SongOfDayCard(song, ui.notation, onClick = { onOpenSong(song.id) }) }
        }
        if (ui.libraryCount == 0) {
            item(key = "empty") {
                GlassCard(Modifier.fillMaxWidth(), accent = Accents.Taper, onClick = onLibrary) {
                    Text("Выбери, что учить", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "В библиотеке уже лежат аккорды известных песен: Stand by Me, блюз, Autumn Leaves и ещё больше сотни. " +
                            "Открой песню и поставь её в повторы.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Juicy.TextDim,
                    )
                }
            }
        }
        item(key = "guitar-header") {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppGlyph(AppIcon.GUITAR, color = Juicy.Gold, size = 16.dp)
                SectionLabel("С физической гитарой", color = Juicy.Gold)
            }
        }
        ui.guitarTracks.forEach { tp ->
            item(key = "track-${tp.track.id}") {
                TrackCard(tp, active = tp.track.id == ui.activeTrackId, onClick = { onTrack(tp.track.id) })
            }
        }
        item(key = "guitar-quick") {
            val guitarMin = DailySet.available(Training.GUITAR.plan, APP_STAGE).sumOf { it.minutes }.roundToInt()
            GhostButton(
                text = "Сет с гитарой · $guitarMin мин",
                onClick = { onTraining(Training.GUITAR) },
                modifier = Modifier.fillMaxWidth(),
                colors = Accents.Taper,
                leadingIcon = AppIcon.GUITAR,
            )
        }
    }
}

private fun themeAccent(id: String): List<Color> = when (id) {
    "PURE_TIR" -> Accents.Hero
    "TIR_SIMON" -> Accents.Tir
    "TIR_MINOR" -> Accents.Kamerton
    "INTERVALS_COLOR" -> Accents.Recorder
    "CHORDS_BASICS" -> Accents.Taper
    "VOICE_EAR" -> Accents.Parrot
    "NECK_HEAD" -> Accents.Hunt
    else -> Accents.Calm
}

private fun formatMinutesCompact(minutes: Double): String {
    val rounded = minutes.roundToInt().toDouble()
    return if (abs(minutes - rounded) < 1e-6) {
        "${rounded.toInt()} мин"
    } else {
        "${((minutes * 10.0).roundToInt() / 10.0).toString().replace('.', ',')} мин"
    }
}

private fun formatThemePlan(plan: List<SetSegment>): String = when (plan.size) {
    0 -> ""
    1 -> "${plan[0].variant.ru} · ${formatMinutesCompact(plan[0].minutes)}"
    else -> plan.joinToString(" → ") { "${it.variant.ru} ${formatMinutesCompact(it.minutes)}" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeCard(card: TodayThemeCard, onClick: () -> Unit) {
    val accent = themeAccent(card.theme.id)
    GlassCard(Modifier.fillMaxWidth(), accent = accent, onClick = onClick) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(card.theme.ru, style = MaterialTheme.typography.titleLarge, color = Juicy.Text)
                Spacer(Modifier.height(2.dp))
                Text(card.theme.subtitle, style = MaterialTheme.typography.bodySmall, color = Juicy.TextDim)
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Juicy.Ink3)
                    .border(BorderStroke(1.5.dp, accent.first().copy(alpha = 0.75f)), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AppGlyph(AppIcon.PLAY, color = accent.first(), size = 18.dp)
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                formatThemePlan(card.plan),
                style = MaterialTheme.typography.labelMedium,
                color = accent.first(),
            )
            if (card.theme.scalePreference == ScalePreference.MINOR) {
                Badge("минор", accent)
            } else if (card.theme.requiresVoice) {
                Badge("голос", accent)
            }
        }
    }
}

internal fun trackAccent(id: String): List<Color> = when (id) {
    Tracks.STEPS_BASE.id -> Accents.Tir
    Tracks.CHORDS_FUNC.id -> Accents.Hero
    Tracks.SONGS_HEAD.id -> Accents.Parrot
    Tracks.VOICE_EAR.id -> Accents.Kamerton
    Tracks.NECK_HEAD.id -> Accents.Calm
    else -> Accents.Taper
}

/** O-55: the colours of a set — the mode it leans on. */
internal fun trainingAccent(t: Training): List<Color> = when (t) {
    Training.DAILY -> Accents.Hero
    Training.GUITAR -> Accents.Taper
    Training.EAR -> Accents.Tir
    Training.SONGS -> Accents.Parrot
    Training.ROAD -> Accents.Calm
}

@Composable
private fun TrackCard(tp: TrackProgress, active: Boolean, onClick: () -> Unit) {
    val accent = trackAccent(tp.track.id)
    val stageNum = tp.currentStageIndex + 1
    val totalStages = tp.track.stages.size
    GlassCard(Modifier.fillMaxWidth(), accent = accent, onClick = onClick) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tp.track.ru, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Text(
                    "Этап $stageNum из $totalStages · ${tp.currentStage.title}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Juicy.TextDim,
                )
            }
            if (active) {
                Badge("основной", accent)
                Spacer(Modifier.width(6.dp))
            } else if (tp.track.requiresVoice) {
                Badge("голос", accent)
                Spacer(Modifier.width(6.dp))
            }
            AppGlyph(AppIcon.CHEVRON_RIGHT, color = Juicy.TextFaint, size = 18.dp)
        }
        Spacer(Modifier.height(10.dp))
        TrackProgressBar(tp.overallFraction.toFloat(), accent)
        Spacer(Modifier.height(6.dp))
        Text(
            tp.stages[tp.currentStageIndex].summary,
            style = MaterialTheme.typography.labelMedium,
            color = Juicy.TextFaint,
        )
    }
}

/** A small dot-matrix number with what it counts under it (O-30). */
@Composable
private fun MiniStat(value: Int, label: String) {
    Column {
        Text(value.toString(), style = Numbers.Small, color = Juicy.Text)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Juicy.TextDim)
    }
}

/** O-44 «Песня дня»: the title, how it opens (in degrees), and a way in — the song's own screen plays it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SongOfDayCard(song: SongOfDay, notation: DegreeNotation, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), accent = Accents.Taper, onClick = onClick) {
        SectionLabel("Песня дня", color = Juicy.TextDim)
        Spacer(Modifier.height(4.dp))
        Text(song.title, style = MaterialTheme.typography.titleLarge)
        Text(
            listOfNotNull(song.artist, song.mode.ruName, if (song.learning) "учу" else null).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = Juicy.TextDim,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            song.opening.forEach { c -> DegreeChip(DegreeFormatter.chord(c, notation), DegreeColors.of(c.root)) }
        }
        Spacer(Modifier.height(6.dp))
        Text("Открой — послушаешь, как она идёт, в любой тональности.", style = MaterialTheme.typography.bodySmall, color = Juicy.TextFaint)
    }
}
