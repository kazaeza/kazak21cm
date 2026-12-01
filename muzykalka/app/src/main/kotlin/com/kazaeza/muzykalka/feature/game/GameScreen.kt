package com.kazaeza.muzykalka.feature.game

import com.kazaeza.muzykalka.ui.component.LocalTapSound
import com.kazaeza.muzykalka.ui.component.fitHeight
import com.kazaeza.muzykalka.ui.component.TapOnPress
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import com.kazaeza.muzykalka.ui.theme.Motion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kazaeza.muzykalka.LocalAppGraph
import com.kazaeza.muzykalka.feature.common.KeepScreenOn
import com.kazaeza.muzykalka.feature.common.MicPermissionGate
import com.kazaeza.muzykalka.feature.common.ModeOrb
import com.kazaeza.muzykalka.feature.common.ModeVisuals
import com.kazaeza.muzykalka.feature.common.PauseOverlay
import com.kazaeza.muzykalka.game.HuntTask
import com.kazaeza.muzykalka.game.RoundPhase
import com.kazaeza.muzykalka.game.StepsTask
import com.kazaeza.muzykalka.game.SingTask
import com.kazaeza.muzykalka.game.TirTask
import com.kazaeza.muzykalka.game.SongGuessTask
import com.kazaeza.muzykalka.game.NextChordTask
import com.kazaeza.muzykalka.game.FormulaTask
import com.kazaeza.muzykalka.game.ColorTask
import com.kazaeza.muzykalka.game.BassLineTask
import com.kazaeza.muzykalka.game.LayersTask
import com.kazaeza.muzykalka.game.LoopTask
import com.kazaeza.muzykalka.game.ModeQuizTask
import com.kazaeza.muzykalka.game.EchoTask
import com.kazaeza.muzykalka.game.ScalePreference
import com.kazaeza.muzykalka.game.Variant
import com.kazaeza.muzykalka.ui.component.AppGlyph
import com.kazaeza.muzykalka.ui.component.AppIcon
import com.kazaeza.muzykalka.ui.component.ComboBadge
import com.kazaeza.muzykalka.ui.component.CountUpText
import com.kazaeza.muzykalka.ui.component.GhostButton
import com.kazaeza.muzykalka.ui.component.GlassCard
import com.kazaeza.muzykalka.ui.component.GradientText
import com.kazaeza.muzykalka.ui.component.JuicyButton
import com.kazaeza.muzykalka.ui.component.LivesRow
import com.kazaeza.muzykalka.ui.component.StarRow
import com.kazaeza.muzykalka.ui.component.BigStat
import com.kazaeza.muzykalka.ui.component.TimerRing
import com.kazaeza.muzykalka.ui.component.DegreeChip
import com.kazaeza.muzykalka.ui.component.GameTouchTarget
import com.kazaeza.muzykalka.ui.component.SectionLabel
import com.kazaeza.muzykalka.ui.theme.DegreeColors
import com.kazaeza.muzykalka.music.DegreeAnchor
import com.kazaeza.muzykalka.music.DegreeFormatter
import com.kazaeza.muzykalka.music.DegreeNotation
import com.kazaeza.muzykalka.ui.effect.AuroraBackground
import com.kazaeza.muzykalka.ui.effect.FlashOverlay
import com.kazaeza.muzykalka.ui.effect.ParticleLayer
import com.kazaeza.muzykalka.ui.effect.rememberParticleState
import com.kazaeza.muzykalka.ui.effect.pop
import com.kazaeza.muzykalka.ui.effect.rememberPulses
import com.kazaeza.muzykalka.ui.rememberHaptics
import com.kazaeza.muzykalka.ui.theme.Accents
import com.kazaeza.muzykalka.ui.theme.Juicy
import kotlin.math.ceil

/**
 * Full-screen game. [onFinished] receives the summary when the user leaves the result screen
 * (sets and exams use it to move on); [onExit] is for closing. ⏸ and the back gesture pause the
 * round and ask (ADR-019); [onNext] adds «Следующее упражнение» to that question (sets only) and
 * [onLeave] replaces [onExit] there — both get how many answers this round already has.
 */
@Composable
fun GameScreen(
    spec: RoundSpec,
    onExit: () -> Unit,
    onFinished: ((RoundSummary) -> Unit)? = null,
    vmKey: String = "game-${spec.variant}-${spec.level}-${spec.sessionId}",
    onNext: ((answered: Int) -> Unit)? = null,
    onLeave: ((answered: Int) -> Unit)? = null,
    exitLabel: String = "Закончить раунд",
    onScalePreferenceChanged: ((ScalePreference) -> Unit)? = null,
) {
    val leave = onLeave ?: { _: Int -> onExit() }
    if (spec.variant.needsMic()) {
        MicPermissionGate(onCancel = { onNext?.invoke(0) ?: onExit() }) {
            GameHost(spec, onFinished, vmKey, onNext, leave, exitLabel, onExit, onScalePreferenceChanged)
        }
    } else {
        GameHost(spec, onFinished, vmKey, onNext, leave, exitLabel, onExit, onScalePreferenceChanged)
    }
}

@Composable
private fun GameHost(
    spec: RoundSpec,
    onFinished: ((RoundSummary) -> Unit)?,
    vmKey: String,
    onNext: ((Int) -> Unit)?,
    onLeave: (Int) -> Unit,
    exitLabel: String,
    onExit: () -> Unit,
    onScalePreferenceChanged: ((ScalePreference) -> Unit)?,
) {
    val graph = LocalAppGraph.current
    var round by remember { mutableIntStateOf(0) }
    // O-27: a newly opened level taken on the summary — «Ещё раунд» plays it even when the level came with the spec
    var takenLevel by remember { mutableStateOf<Int?>(null) }
    // O-86: keep mid-round scale switches across «Ещё раунд» and report them back to multi-round sets
    var chosenScale by remember(vmKey) { mutableStateOf(spec.scalePreference) }
    val vm: GameViewModel = viewModel(key = "$vmKey-$round") {
        GameViewModel(graph, spec.copy(level = takenLevel ?: spec.level, scalePreference = chosenScale))
    }

    // O-66: the app leaves the screen (another app, the lock) — the sound stops, it does not hum on in the pocket
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { vm.pause() }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val accent = ModeVisuals.accent(spec.variant)
    val particles = rememberParticleState()
    val haptics = rememberHaptics(ui.settings.haptics)
    val pulses = rememberPulses(vm.pulses)
    // O-36: no tap while the question sounds (it would land on the question), nor while a sung note is awaited
    val appTap = LocalTapSound.current
    val tapAllowed by rememberUpdatedState(ui.phase != RoundPhase.PROMPTING && !(ui.needsMic && ui.phase == RoundPhase.LISTENING))
    val gameTap = remember(appTap) { { low: Boolean -> if (tapAllowed) appTap(low) } }
    var flashTrigger by remember { mutableIntStateOf(0) }
    var flashColor by remember { mutableStateOf(Juicy.Good) }
    var burstAt by remember { mutableStateOf(Offset(540f, 700f)) }

    KeepScreenOn()
    BackHandler {
        val s = ui.summary
        when {
            s != null -> if (onFinished != null) onFinished(s) else onExit()
            else -> vm.pause()
        }
    }

    LaunchedEffect(ui.feedback?.serial) {
        val f = ui.feedback ?: return@LaunchedEffect
        if (f.correct) {
            haptics.success()
            flashColor = Juicy.Good
            particles.burst(burstAt, accent + listOf(Juicy.Gold, Color.White), count = 18 + 6 * ui.multiplier, power = 0.9f + 0.15f * ui.multiplier)
        } else {
            haptics.error()
            flashColor = Juicy.Bad
        }
        flashTrigger++
    }
    // S-03: the question that opens the next duel says the last pair is beaten — that is worth a salute
    LaunchedEffect(ui.taskSerial) {
        if ((ui.task as? TirTask)?.duel?.beaten != null) {
            haptics.celebrate()
            particles.burst(burstAt, Accents.Hero + listOf(Juicy.Gold, Juicy.Good), count = 60, power = 1.2f, confetti = true)
        }
    }
    LaunchedEffect(ui.summary) {
        val s = ui.summary ?: return@LaunchedEffect
        if (s.newRecord || s.unlockedLevel != null || s.stars == 3) {
            haptics.celebrate()
            particles.burst(Offset(burstAt.x, burstAt.y * 0.6f), Accents.Hero + listOf(Juicy.Gold, Juicy.Cyan, Juicy.Lime), count = 90, power = 1.4f, confetti = true)
        }
    }

    CompositionLocalProvider(LocalTapSound provides gameTap) {
        AuroraBackground(accent, Modifier.fillMaxSize(), intensity = 0.7f) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp),
            ) {
                GameTopBar(ui, accent, onPause = vm::pause)
                ui.scalePreference?.let { pref ->
                    Spacer(Modifier.height(4.dp))
                    ScalePreferenceBar(
                        selected = pref,
                        onSelect = { next ->
                            chosenScale = next
                            vm.setScalePreference(next)
                            onScalePreferenceChanged?.invoke(next)
                        },
                        compact = true,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { c ->
                            val b = c.boundsInRoot()
                            burstAt = Offset(b.center.x, b.top + b.height * 0.28f)
                        },
                ) {
                    when (val task = ui.task) {
                        is TirTask -> TirContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay, pulses = pulses, onSongHint = vm::playSongHint, onHintStyle = vm::setHintStyle)
                        is SingTask -> if (ui.variant == Variant.KAMERTON_SEARCH) {
                            SearchContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        } else {
                            SingContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        }
                        is HuntTask -> HuntContent(task, ui, accent, onAnswer = vm::answer)
                        is StepsTask -> StepsContent(task, ui, accent, onAnswer = vm::answer)
                        is SongGuessTask -> SongGuessContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is NextChordTask -> NextChordContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is FormulaTask -> FormulaContent(task, ui, accent, onAnswer = vm::answer)
                        is ColorTask -> ColorContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is BassLineTask -> BassLineContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is LoopTask -> LoopContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is LayersTask -> LayersContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is ModeQuizTask -> ModeQuizContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        is EchoTask -> EchoContent(task, ui, accent, onAnswer = vm::answer, onReplay = vm::replay)
                        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            ModeOrb(spec.variant.mode, size = 96.dp)
                        }
                    }
                }
                // O-67: a teaching answer is read at leisure — «Дальше» in a slot of its own, so nothing jumps when it shows
                if (!ui.exam && spec.variant in Drills.TEACHING) {
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(GameTouchTarget).alpha(if (ui.canProceed) 1f else 0f)) {
                        JuicyButton(
                            if (ui.waitsForNext) "Понял — дальше" else "Дальше",
                            onClick = vm::next,
                            modifier = Modifier.fillMaxSize(),
                            colors = accent,
                            enabled = ui.canProceed,
                            height = GameTouchTarget,
                            leadingIcon = AppIcon.CHEVRON_RIGHT,
                        )
                    }
                }
            }
            FlashOverlay(flashTrigger, flashColor)
            ParticleLayer(particles)
            if (ui.paused && ui.summary == null) {
                PauseOverlay(
                    onResume = vm::resume,
                    onExit = {
                        val answered = ui.answered
                        vm.quit()
                        onLeave(answered)
                    },
                    exitLabel = exitLabel,
                    onNext = onNext?.let { next ->
                        {
                            val answered = ui.answered
                            vm.quit()
                            next(answered)
                        }
                    },
                    hint = if (ui.exam) "Замер стоит — время ответа не идёт." else "Таймер стоит. Вопрос прозвучит ещё раз.",
                )
            }
            ui.summary?.let { s ->
                SummaryOverlay(
                    summary = s,
                    accent = accent,
                    inSequence = onFinished != null,
                    onAgain = {
                        vm.stopAnchor()
                        round++
                    },
                    onClose = {
                        vm.stopAnchor()
                        if (onFinished != null) onFinished(s) else onExit()
                    },
                    anchors = ui.summaryAnchors,
                    playing = ui.playingAnchor,
                    notation = ui.notation,
                    onAnchor = vm::playAnchor,
                    onTakeLevel = { level ->
                        vm.takeLevel(level)
                        takenLevel = level
                    },
                )
            }
        }
    }
}

@Composable
private fun GameTopBar(ui: GameUi, accent: List<Color>, onPause: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val pauseSource = remember { MutableInteractionSource() }
        TapOnPress(pauseSource, low = true)
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Juicy.Ink3.copy(alpha = 0.75f))
                .border(BorderStroke(1.dp, Juicy.Line), CircleShape)
                .semantics { contentDescription = "Пауза" }
                .clickable(interactionSource = pauseSource, indication = LocalIndication.current, onClickLabel = "Пауза", onClick = onPause),
            contentAlignment = Alignment.Center,
        ) { AppGlyph(AppIcon.PAUSE, Juicy.Text, size = 18.dp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                ui.variant.ru,
                style = MaterialTheme.typography.titleMedium,
                color = Juicy.Text,
            )
            Text(
                if (ui.exam) "экзамен · ${ui.answered}/${ui.taskLimit}" else "ур. ${ui.level} · ${Drills.levelName(ui.variant, ui.level)}",
                style = MaterialTheme.typography.bodySmall,
                color = Juicy.TextDim,
                maxLines = 1,
            )
        }
        ComboBadge(ui.streak, ui.multiplier)
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            CountUpText(ui.score, MaterialTheme.typography.titleLarge, colors = accent)
            LivesRow(ui.lives, ui.maxLives)
        }
        Spacer(Modifier.width(10.dp))
        if (!ui.exam) {
            val secs = ceil(ui.remainingMs / 1000.0).toInt()
            TimerRing(
                fraction = if (ui.totalMs > 0) ui.remainingMs.toFloat() / ui.totalMs else 1f,
                label = "$secs",
                colors = accent,
                diameter = 56.dp,
            )
        }
    }
}

/** Big prompt/result card shared by the modes. */
@Composable
internal fun PromptCard(
    ui: GameUi,
    accent: List<Color>,
    modifier: Modifier = Modifier,
    /** O-25: fill the height it is given and centre the content in it, so nothing below moves. */
    fill: Boolean = false,
    content: @Composable () -> Unit,
) {
    // O-25: a new question or the answer fades in; nothing pops or jumps
    val shown = remember { Animatable(1f) }
    LaunchedEffect(ui.taskSerial, ui.phase) {
        shown.snapTo(0f)
        shown.animateTo(1f, tween(Motion.MEDIUM))
    }
    GlassCard(modifier.fillMaxWidth(), accent = accent, contentPadding = 20.dp) {
        if (fill) {
            // O-79: an answer longer than the card is drawn smaller to stand in it (down to 0.6), and only then scrolls
            BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }, contentAlignment = Alignment.Center) {
                val room = if (constraints.hasBoundedHeight) constraints.maxHeight else Int.MAX_VALUE
                Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().fitHeight(room), contentAlignment = Alignment.Center) { content() }
                }
            }
        } else {
            Box(Modifier.fillMaxWidth().graphicsLayer { alpha = shown.value }, contentAlignment = Alignment.Center) { content() }
        }
    }
}

@Composable
private fun SummaryOverlay(
    summary: RoundSummary,
    accent: List<Color>,
    inSequence: Boolean,
    onAgain: () -> Unit,
    onTakeLevel: (Int) -> Unit = {},
    onClose: () -> Unit,
    anchors: List<DegreeAnchor> = emptyList(),
    playing: DegreeAnchor? = null,
    notation: DegreeNotation = DegreeNotation.ARABIC,
    onAnchor: (DegreeAnchor) -> Unit = {},
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Juicy.Ink.copy(alpha = 0.82f))
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                when {
                    summary.answered == 0 -> "Раунд прерван"
                    summary.stars == 3 -> "Огонь!"
                    summary.stars == 2 -> "Отлично!"
                    summary.stars == 1 -> "Неплохо"
                    else -> "Разминка засчитана"
                },
                style = MaterialTheme.typography.headlineLarge,
                color = Juicy.Text,
            )
            StarRow(summary.stars)
            CountUpText(summary.score, MaterialTheme.typography.displayMedium, colors = accent)
            if (summary.newRecord) {
                GradientText("Новый рекорд!", MaterialTheme.typography.titleLarge, listOf(Juicy.Gold, Juicy.Orange))
            }
            summary.unlockedLevel?.let {
                GlassCard(Modifier.fillMaxWidth(), accent = Accents.Good) {
                    Text("Открыт уровень $it", style = MaterialTheme.typography.titleLarge, color = Juicy.Good)
                    Text(Drills.levelName(summary.variant, it), style = MaterialTheme.typography.bodyMedium, color = Juicy.TextDim)
                    Spacer(Modifier.height(10.dp))
                    // O-27: an offer, not a switch — the level changes only when asked to
                    if (summary.levelTaken) {
                        Text("Дальше играем на уровне $it.", style = MaterialTheme.typography.bodyMedium, color = Juicy.Text)
                    } else {
                        GhostButton("Перейти на уровень $it", onClick = { onTakeLevel(it) }, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Пока остаёшься на уровне ${summary.level}. Перейти можно и потом — в «Режимах».",
                            style = MaterialTheme.typography.bodySmall, color = Juicy.TextFaint,
                        )
                    }
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (summary.variant == Variant.KAMERTON_SEARCH) {
                        // ADR-028: a search is told by how soon the note was found, not by misses.
                        BigStat("${summary.foundOn.size}", "нашёл", colors = accent)
                        BigStat("${summary.foundOn.count { it == 1 }}", "с первой", colors = accent)
                        BigStat(summary.averageTry?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—", "попыток в ср.", colors = accent)
                    } else {
                        BigStat("${(summary.accuracy * 100).toInt()}%", "точность", colors = accent)
                        BigStat(summary.medianMs?.let { String.format(java.util.Locale.US, "%.1f с", it / 1000.0) } ?: "—", "медиана", colors = accent)
                        BigStat("${summary.bestStreak}", "серия", colors = accent)
                        BigStat("${summary.answered}", "ответов", colors = accent)
                    }
                }
            }
            if (anchors.isNotEmpty()) AnchorsCard(anchors.take(MAX_SUMMARY_ANCHORS), playing, notation, onAnchor)
            JuicyButton(
                if (inSequence) "Дальше" else "Ещё раунд",
                onClick = if (inSequence) onClose else onAgain,
                Modifier.fillMaxWidth(),
                colors = accent,
                leadingIcon = if (inSequence) AppIcon.CHEVRON_RIGHT else AppIcon.REPLAY,
            )
            if (!inSequence) GhostButton("Готово", onClick = onClose, Modifier.fillMaxWidth())
            Text(
                "Каждый ответ сохранён в статистику",
                style = MaterialTheme.typography.bodySmall,
                color = Juicy.TextFaint,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private const val MAX_SUMMARY_ANCHORS = 3

/** O-09: the degrees this round missed, each with the user's own song that leans on it. */
@Composable
private fun AnchorsCard(anchors: List<DegreeAnchor>, playing: DegreeAnchor?, notation: DegreeNotation, onAnchor: (DegreeAnchor) -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) {
        SectionLabel("якоря к ошибкам")
        anchors.forEach { anchor ->
            val color = DegreeColors.of(anchor.degree)
            val isPlaying = anchor == playing
            val actionLabel = if (isPlaying) "Стоп" else "Послушать"
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(GameTouchTarget)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClickLabel = actionLabel) { onAnchor(anchor) }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DegreeChip(DegreeFormatter.degree(anchor.degree, notation), color)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(anchor.title, style = MaterialTheme.typography.titleMedium, color = Juicy.Text, maxLines = 1)
                    Text(anchor.melodyText, style = MaterialTheme.typography.bodySmall, color = Juicy.TextDim, maxLines = 1)
                }
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.14f))
                        .semantics { contentDescription = actionLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    AppGlyph(if (isPlaying) AppIcon.STOP else AppIcon.PLAY, color = color, size = 18.dp)
                }
            }
        }
    }
}

/** Compact 3-segment «Мажор · Минор · Микс» switcher shared by «Режимы» and game screens (v0.0.123). */
@Composable
internal fun ScalePreferenceBar(
    selected: ScalePreference,
    onSelect: (ScalePreference) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val outer = RoundedCornerShape(50)
    val pad = if (compact) 2.dp else 3.dp
    val itemHeight = if (compact) 28.dp else 34.dp
    Row(
        modifier
            .fillMaxWidth()
            .clip(outer)
            .background(Juicy.Ink2.copy(alpha = 0.90f))
            .border(BorderStroke(1.dp, Juicy.Line), outer)
            .padding(pad),
        horizontalArrangement = Arrangement.spacedBy(pad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScalePreference.entries.forEach { pref ->
            val active = pref == selected
            val source = remember { MutableInteractionSource() }
            TapOnPress(source)
            Box(
                Modifier
                    .weight(1f)
                    .height(itemHeight)
                    .clip(outer)
                    .background(if (active) Juicy.Paper else Color.Transparent)
                    .semantics {
                        this.selected = active
                        contentDescription = "Лад: ${pref.ru}"
                    }
                    .clickable(interactionSource = source, indication = LocalIndication.current) { onSelect(pref) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    pref.ru,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) Juicy.PaperInk else Juicy.TextDim,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Shape used by result tiles. */
internal val Pill = RoundedCornerShape(50)
