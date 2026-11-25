package dev.jey.studydroid

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val OkColor = Color(0xFF3FA34D)
val BadColor = Color(0xFFD9534F)

/** Overlay colors: soft in light mode, deep in dark mode, so the flash never blinds. */
@Composable
private fun resultColor(ok: Boolean): Color {
    val dark = isSystemInDarkTheme()
    return when {
        ok && dark -> Color(0xFF1D4A2A)
        ok -> Color(0xFFCDEFD0)
        dark -> Color(0xFF4A2323)
        else -> Color(0xFFF8D7D5)
    }
}

private enum class Phase { QUESTION, EXERCISE, RESULT }

private data class Outcome(val quality: Int, val xp: Int, val combo: Int, val detail: String?)

@Composable
fun Session(store: Store, cards: List<Card>, pool: List<Card>, onDone: (results: List<Pair<String, Int>>, bestCombo: Int) -> Unit, onLeave: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHaptics.current
    val canSpeak = remember { SpeechRecognizer.isRecognitionAvailable(ctx) }
    var index by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var xp by remember { mutableIntStateOf(store.xp) }
    val results = remember { mutableStateListOf<Pair<String, Int>>() }
    var bestCombo by remember { mutableIntStateOf(0) }
    var pendingXp by remember { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler { haptics.miss(); confirmLeave = true }
    if (confirmLeave) LeaveDialog(combo, onStay = { haptics.tap(); confirmLeave = false }, onLeave = onLeave)
    var phase by remember { mutableStateOf(Phase.QUESTION) }
    var outcome by remember { mutableStateOf(Outcome(0, 0, 0, null)) }
    val progress by animateFloatAsState(index.toFloat() / cards.size, label = "progress")
    val card = cards[index]
    val lastType = remember { arrayOfNulls<Class<out Exercise>>(1) } // not state: only read when the next card is built
    val ex = remember(index) { Exercises.make(card, pool, store.state(card.id).box, canSpeak, lastType[0]).also { lastType[0] = it.javaClass } }
    // OLED mode on an idle question: black screen, only the question left.
    var dim by remember { mutableStateOf(false) }
    val chrome by animateFloatAsState(if (dim) 0f else 1f, tween(600), label = "chrome")
    val backdrop by animateColorAsState(if (dim) Color.Black else Color.Transparent, tween(600), label = "backdrop")
    SystemBarsHidden(dim)

    val next = {
        haptics.press()
        if (index + 1 >= cards.size) onDone(results.toList(), bestCombo)
        else { index++; phase = Phase.QUESTION }
    }

    MaterialTheme(typography = MaterialTheme.typography.hyphenated(card.lang)) {
    Box(Modifier.fillMaxSize().background(backdrop)) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).widthIn(max = 560.dp).align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.graphicsLayer { alpha = chrome }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("✕", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(enabled = !dim) { haptics.miss(); confirmLeave = true }.padding(4.dp))
                LinearProgressIndicator(progress = { progress }, Modifier.weight(1f))
                Flame(combo)
                XpCounter(xp)
            }
            AnimatedContent(
                targetState = index to (phase == Phase.QUESTION),
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(120)) },
                label = "phase",
                modifier = Modifier.weight(1f),
            ) { (_, asking) ->
                // A match exercise is about four cards, so don't show one of their questions.
                if (asking) QuestionFocus(if (ex is Exercise.Match) stringResource(R.string.match_title) else card.question, dim, { dim = it }) { haptics.press(); phase = Phase.EXERCISE }
                else ExerciseView(ex, onMiss = { haptics.miss() }) { quality, detail ->
                    if (phase != Phase.EXERCISE) return@ExerciseView
                    val gained = Store.xpFor(quality)
                    results += card.id to quality
                    pendingXp += gained
                    if (quality > 0) { right++; combo++ } else combo = 0
                    if (combo > bestCombo) bestCombo = combo
                    outcome = Outcome(quality, gained, combo, detail)
                    phase = Phase.RESULT
                }
            }
        }
        ResultOverlay(phase == Phase.RESULT, outcome, card.answer, onShown = { xp = store.xp + pendingXp }, onNext = next)
    }
    }
}

@Composable
private fun LeaveDialog(combo: Int, onStay: () -> Unit, onLeave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_text) + if (combo >= 2) "\n\n🔥 " + stringResource(R.string.leave_combo, combo) else "") },
        confirmButton = { Button(onClick = onStay) { Text(stringResource(R.string.leave_stay)) } },
        dismissButton = { TextButton(onClick = onLeave) { Text(stringResource(R.string.leave_go), color = BadColor) } },
    )
}

/** Rolls up to the new value, ticking the motor along the way. */
@Composable
private fun XpCounter(xp: Int) {
    val haptics = LocalHaptics.current
    val shown by animateIntAsState(xp, tween(700, easing = FastOutSlowInEasing), label = "xp")
    val pop = remember { Animatable(1f) }
    var last by remember { mutableIntStateOf(xp) }
    LaunchedEffect(xp) {
        if (xp > last) {
            pop.animateTo(1.35f, tween(120))
            repeat(5) { haptics.xpTick(); delay(110) }
            pop.animateTo(1f, spring(dampingRatio = 0.4f))
        }
        last = xp
    }
    Text(
        "✦ $shown", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
    )
}

/** Flickers three times, then stays still. Restarts when [key] changes. */
@Composable
private fun threeFlickers(key: Any): Float {
    val f = remember { Animatable(1f) }
    LaunchedEffect(key) {
        repeat(3) {
            f.animateTo(1.12f, tween(200))
            f.animateTo(0.94f, tween(200))
        }
        f.animateTo(1f, tween(150))
    }
    return f.value
}

/** Combo flame in the top bar: bursts in big when it appears or grows, flickers three times, then rests. */
@Composable
private fun Flame(combo: Int) {
    val burst = remember { Animatable(0f) }
    LaunchedEffect(combo) {
        if (combo >= 2) {
            burst.snapTo(2.2f)
            burst.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 220f))
        } else burst.animateTo(0f, tween(200))
    }
    val flicker = threeFlickers(combo)
    if (burst.value > 0.01f) {
        Text(
            "🔥$combo", fontSize = (18 + minOf(combo, 10)).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.graphicsLayer {
                val s = burst.value * flicker
                scaleX = s; scaleY = s; rotationZ = (flicker - 1f) * 40f
            },
        )
    }
}

private const val NUDGE_AFTER = 25_000L
private const val DIM_AFTER = 30_000L
private const val OFF_AFTER = 10 * 60_000L

/** Hides status and navigation bars while [hidden], so OLED mode is all black. */
@Composable
private fun SystemBarsHidden(hidden: Boolean) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    DisposableEffect(hidden) {
        val bars = WindowCompat.getInsetsController(window, view)
        if (hidden) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        } else bars.show(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/**
 * The question alone, big and centered. Tap anywhere. Keeps the screen on while it waits:
 * after 25 s it starts pulsing and nudging, after 30 s it goes into OLED mode ([dim]),
 * after 10 min it stops and lets the screen turn off. A tap in OLED mode only wakes it.
 */
@Composable
private fun QuestionFocus(question: String, dim: Boolean, onDim: (Boolean) -> Unit, onContinue: () -> Unit) {
    val haptics = LocalHaptics.current
    val view = LocalView.current
    var idle by remember { mutableStateOf(false) }
    var wakes by remember { mutableIntStateOf(0) }
    // Paused while the app is in the background or the screen is off; starts fresh on return.
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(wakes, resumed) {
        idle = false
        onDim(false)
        if (!resumed) return@LaunchedEffect
        view.keepScreenOn = true
        delay(NUDGE_AFTER)
        idle = true
        val nudges = launch { while (true) { haptics.nudge(); delay(haptics.nudgeEveryMs) } }
        delay(DIM_AFTER - NUDGE_AFTER)
        onDim(true)
        delay(OFF_AFTER - DIM_AFTER)
        nudges.cancel()
        view.keepScreenOn = false
    }
    DisposableEffect(Unit) { onDispose { view.keepScreenOn = false; onDim(false) } }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p",
    )
    val halo = MaterialTheme.colorScheme.primaryContainer
    val hint by animateFloatAsState(if (dim) 0f else 1f, tween(600), label = "hint")
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) {
            if (dim) wakes++ else onContinue()
        },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            question, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = if (dim) Color.White.copy(alpha = 0.45f + pulse * 0.3f) else Color.Unspecified,
            modifier = Modifier
                .graphicsLayer { if (idle) { val s = 1f + pulse * 0.04f; scaleX = s; scaleY = s } }
                .background(if (idle && !dim) halo.copy(alpha = 0.25f + pulse * 0.5f) else Color.Transparent, RoundedCornerShape(28.dp))
                .padding(20.dp),
        )
        Text(
            stringResource(R.string.tap_answer), style = MaterialTheme.typography.labelLarge,
            color = if (idle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f + pulse * 0.55f),
            fontWeight = if (idle) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).graphicsLayer { alpha = hint },
        )
    }
}

/** Circle grows from the center over the whole screen, then the praise pops in. Haptics fire with each step. */
@Composable
private fun ResultOverlay(visible: Boolean, o: Outcome, answer: String, onShown: () -> Unit, onNext: () -> Unit) {
    val haptics = LocalHaptics.current
    val ok = o.quality > 0
    val radius = remember { Animatable(0f) }
    val pop = remember { Animatable(0.4f) }
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            delay(380) // let the tapped option light up first
            show = true
            radius.snapTo(0f)
            pop.snapTo(0.4f)
            if (ok) haptics.right() else haptics.wrong()
            radius.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
            onShown()
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f))
            if (ok && o.combo >= 2) { delay(150); haptics.crackle(o.combo) }
        } else if (show) {
            radius.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
            show = false
        }
    }
    if (!show) return

    val color = resultColor(ok)
    val praise = stringArrayResource(
        when (o.quality) { 2 -> R.array.praise; 1 -> R.array.praise_second; else -> R.array.comfort },
    )
    val word = remember(visible, o) { praise.random() }
    val flicker = threeFlickers(visible to o)

    Box(
        Modifier.fillMaxSize()
            .drawBehind {
                val max = kotlin.math.hypot(size.width, size.height) / 2
                drawCircle(color, radius = max * radius.value, center = center)
            }
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (visible) onNext() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp).widthIn(max = 520.dp).graphicsLayer {
                scaleX = pop.value; scaleY = pop.value; alpha = radius.value
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (ok) "✓" else "✗", style = MaterialTheme.typography.displayLarge, color = if (ok) OkColor else BadColor, fontWeight = FontWeight.Black)
            Text(word, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (ok) {
                Text(stringResource(R.string.xp_gain, o.xp), style = MaterialTheme.typography.headlineSmall, color = OkColor, fontWeight = FontWeight.Bold)
                if (o.combo >= 2) Text(
                    "🔥 " + stringResource(R.string.combo, o.combo),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black,
                    modifier = Modifier.graphicsLayer { scaleX = flicker; scaleY = flicker },
                )
            } else {
                o.detail?.let { Text(it, textAlign = TextAlign.Center) }
            }
            if (o.quality < 2) Text(answer, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.tap_continue), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------- Exercises ----------
// Every view gets two tries: the first miss calls onMiss and marks the wrong choice,
// the second ends it. onResult quality: 2 = first try, 1 = second try, 0 = wrong.

private typealias Result = (quality: Int, detail: String?) -> Unit

@Composable
private fun ExerciseView(ex: Exercise, onMiss: () -> Unit, onResult: Result) {
    var done by remember { mutableStateOf(false) }
    val finish: Result = { q, d -> if (!done) { done = true; onResult(q, d) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ex !is Exercise.Match) Text(ex.card.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        when (ex) {
            is Exercise.Gap -> GapView(ex, done, onMiss, finish)
            is Exercise.Choose -> SingleChoice(ex.options, ex.correct, done, R.string.choose_hint, onMiss, finish)
            is Exercise.Terms -> TermsView(ex, done, onMiss, finish)
            is Exercise.Order -> OrderView(ex, done, onMiss, finish)
            is Exercise.Speak -> SpeakView(ex, done, onMiss, finish)
            is Exercise.Match -> MatchView(ex, done, onMiss, finish)
        }
    }
}

@Composable
private fun Hint(id: Int, strong: Boolean = false) = Text(
    stringResource(id), style = MaterialTheme.typography.bodyMedium,
    color = if (strong) BadColor else MaterialTheme.colorScheme.onSurfaceVariant,
    fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
)

/** true = correct (green ✓), false = wrong (red ✗), null = neutral. */
@Composable
private fun OptionButton(text: String, mark: Boolean?, enabled: Boolean, onClick: () -> Unit) {
    val colors = when (mark) {
        true -> ButtonDefaults.outlinedButtonColors(containerColor = OkColor.copy(alpha = 0.25f), disabledContainerColor = OkColor.copy(alpha = 0.25f))
        false -> ButtonDefaults.outlinedButtonColors(containerColor = BadColor.copy(alpha = 0.25f), disabledContainerColor = BadColor.copy(alpha = 0.25f))
        null -> ButtonDefaults.outlinedButtonColors()
    }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(mark) {
        if (mark == false) for (x in listOf(14f, -12f, 8f, -5f, 0f)) shake.animateTo(x, tween(45))
    }
    var lines by remember(text) { mutableIntStateOf(1) }
    OutlinedButton(
        onClick = onClick, enabled = enabled && mark == null, colors = colors,
        shape = if (lines <= 1) ButtonDefaults.outlinedShape else RoundedCornerShape(if (lines == 2) 20.dp else 14.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).graphicsLayer { translationX = shake.value },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), textAlign = TextAlign.Start, color = MaterialTheme.colorScheme.onSurface,
                onTextLayout = { lines = it.lineCount })
            when (mark) {
                true -> Text("✓", color = OkColor, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                false -> Text("✗", color = BadColor, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                null -> {}
            }
        }
    }
}

@Composable
private fun SingleChoice(options: List<String>, correct: String, done: Boolean, hint: Int, onMiss: () -> Unit, onResult: Result) {
    val haptics = LocalHaptics.current
    var wrong by remember { mutableStateOf(listOf<String>()) }
    var picked by remember { mutableStateOf<String?>(null) }
    Hint(if (wrong.size == 1 && !done) R.string.try_again else hint, strong = wrong.size == 1 && !done)
    for (o in options) {
        val mark = when {
            o in wrong -> false
            o == correct && (done || picked == correct) -> true
            else -> null
        }
        OptionButton(o, mark, !done) {
            haptics.tap()
            if (o == correct) { picked = o; onResult(if (wrong.isEmpty()) 2 else 1, null) }
            else {
                wrong = wrong + o
                if (wrong.size == 1) onMiss() else onResult(0, null)
            }
        }
    }
}

@Composable
private fun GapView(ex: Exercise.Gap, done: Boolean, onMiss: () -> Unit, onResult: Result) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Text(ex.before + (if (done) "[${ex.word}]" else "_____") + ex.after, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
    }
    SingleChoice(ex.options, ex.word, done, R.string.gap_hint, onMiss, onResult)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TermsView(ex: Exercise.Terms, done: Boolean, onMiss: () -> Unit, onResult: Result) {
    val haptics = LocalHaptics.current
    var picked by remember { mutableStateOf(setOf<String>()) }
    var bad by remember { mutableStateOf(setOf<String>()) }
    var missed by remember { mutableStateOf(false) }
    Hint(if (missed && !done) R.string.try_again else R.string.terms_hint, strong = missed && !done)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in ex.options) {
            val isRight = o in ex.right
            val sel = o in picked
            val mark: Boolean? = when {
                o in bad -> false
                done && isRight -> true
                else -> null
            }
            FilterChip(
                selected = sel || mark != null,
                enabled = !done && o !in bad,
                onClick = { haptics.tap(); picked = if (sel) picked - o else picked + o },
                label = { Text(o + when (mark) { true -> "  ✓"; false -> "  ✗"; null -> "" }) },
                colors = when (mark) {
                    true -> FilterChipDefaults.filterChipColors(selectedContainerColor = OkColor.copy(alpha = 0.35f), disabledSelectedContainerColor = OkColor.copy(alpha = 0.35f))
                    false -> FilterChipDefaults.filterChipColors(selectedContainerColor = BadColor.copy(alpha = 0.35f), disabledSelectedContainerColor = BadColor.copy(alpha = 0.35f))
                    null -> FilterChipDefaults.filterChipColors()
                },
            )
        }
    }
    if (!done) Button(
        onClick = {
            if (picked == ex.right) onResult(if (missed) 1 else 2, null)
            else if (!missed) {
                // Mark wrong picks red; keep the right ones selected for the second try.
                missed = true
                bad = picked - ex.right
                picked = picked intersect ex.right
                onMiss()
            } else {
                bad = bad + (picked - ex.right)
                onResult(0, null)
            }
        },
        enabled = picked.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text(stringResource(R.string.check)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderView(ex: Exercise.Order, done: Boolean, onMiss: () -> Unit, onResult: Result) {
    val haptics = LocalHaptics.current
    // Indexes into ex.tiles, so duplicate words stay separate tiles.
    var built by remember { mutableStateOf(listOf<Int>()) }
    var missed by remember { mutableStateOf(false) }
    Hint(if (missed && !done) R.string.try_again else R.string.order_hint, strong = missed && !done)
    OutlinedCard(Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        FlowRow(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            built.forEachIndexed { pos, t ->
                val ok = ex.tiles[t] == ex.words.getOrNull(pos)
                InputChip(
                    selected = done,
                    onClick = { if (!done) { haptics.tap(); built = built - t } },
                    label = { Text(ex.tiles[t]) },
                    colors = if (done) InputChipDefaults.inputChipColors(selectedContainerColor = (if (ok) OkColor else BadColor).copy(alpha = 0.3f))
                    else InputChipDefaults.inputChipColors(),
                )
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ex.tiles.forEachIndexed { t, w ->
            AssistChip(
                enabled = !done && t !in built,
                onClick = {
                    haptics.tap()
                    val next = built + t
                    built = next
                    if (next.size < ex.tiles.size) return@AssistChip
                    val words = next.map { ex.tiles[it] }
                    when {
                        words == ex.words -> onResult(if (missed) 1 else 2, null)
                        !missed -> {
                            // Keep the correct start, put the rest back.
                            missed = true
                            val keep = words.zip(ex.words).takeWhile { (a, b) -> a == b }.size
                            built = next.take(keep)
                            onMiss()
                        }
                        else -> onResult(0, null)
                    }
                },
                label = { Text(w) },
            )
        }
    }
}

@Composable
private fun SpeakView(ex: Exercise.Speak, done: Boolean, onMiss: () -> Unit, onResult: Result) {
    var text by remember { mutableStateOf("") }
    var missing by remember { mutableStateOf<List<String>?>(null) }
    val missingFmt = stringResource(R.string.missing, "%s")
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            text = listOf(text, said).filter { it.isNotBlank() }.joinToString(" ")
        }
    }
    val locale = when (ex.card.lang) { "en" -> "en-US"; "pl" -> "pl-PL"; "sh" -> "hr-HR"; else -> "de-DE" }
    Hint(if (missing != null && !done) R.string.try_again else R.string.speak_hint, strong = missing != null && !done)
    missing?.let { if (!done) Text(missingFmt.format(it.joinToString()), color = BadColor) }
    FilledTonalButton(
        onClick = {
            speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, ex.card.question))
        },
        enabled = !done, modifier = Modifier.fillMaxWidth().height(64.dp),
    ) { Text("🎤  " + stringResource(R.string.speak), style = MaterialTheme.typography.titleMedium) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), enabled = !done, minLines = 3,
        placeholder = { Text(stringResource(R.string.type_here)) })
    if (!done) Button(
        onClick = {
            val hits = Exercises.checkKeys(ex.card, text)
            val miss = ex.card.keys.filterIndexed { i, _ -> !hits[i] }.map { it[0] }
            when {
                miss.isEmpty() -> onResult(if (missing == null) 2 else 1, null)
                missing == null -> { missing = miss; onMiss() }
                else -> onResult(0, missingFmt.format(miss.joinToString()))
            }
        },
        enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text(stringResource(R.string.check)) }
}

/** Two columns: tap a question, then its answer (or the other way round). */
@Composable
private fun MatchView(ex: Exercise.Match, done: Boolean, onMiss: () -> Unit, onResult: Result) {
    val haptics = LocalHaptics.current
    var selLeft by remember { mutableStateOf<String?>(null) }
    var selRight by remember { mutableStateOf<String?>(null) }
    var matched by remember { mutableStateOf(setOf<String>()) }
    var flash by remember { mutableStateOf<Pair<String, String>?>(null) }
    var mistakes by remember { mutableIntStateOf(0) }

    fun tryPair() {
        val l = selLeft ?: return
        val r = selRight ?: return
        selLeft = null; selRight = null
        if (ex.pairs[l] == r) {
            haptics.press()
            matched = matched + l
            if (matched.size == ex.pairs.size) onResult(when (mistakes) { 0 -> 2; 1 -> 1; else -> 0 }, null)
        } else {
            mistakes++
            flash = l to r
            onMiss()
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(500); flash = null } }

    Hint(if (mistakes > 0 && !done) R.string.try_again_match else R.string.match_hint, strong = mistakes > 0 && !done)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (q in ex.left) MatchTile(q, selected = selLeft == q, matched = q in matched, wrong = flash?.first == q, enabled = !done) {
                haptics.tap(); selLeft = if (selLeft == q) null else q; tryPair()
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val matchedAnswers = matched.map { ex.pairs[it] }.toSet()
            for (a in ex.right) MatchTile(a, selected = selRight == a, matched = a in matchedAnswers, wrong = flash?.second == a, enabled = !done) {
                haptics.tap(); selRight = if (selRight == a) null else a; tryPair()
            }
        }
    }
}

@Composable
private fun MatchTile(text: String, selected: Boolean, matched: Boolean, wrong: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val container = when {
        matched -> OkColor.copy(alpha = 0.28f)
        wrong -> BadColor.copy(alpha = 0.35f)
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(wrong) { if (wrong) for (x in listOf(10f, -8f, 6f, -3f, 0f)) shake.animateTo(x, tween(45)) }
    Card(
        onClick = onClick, enabled = enabled && !matched,
        colors = CardDefaults.cardColors(containerColor = container, disabledContainerColor = container),
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).graphicsLayer { translationX = shake.value },
    ) {
        Box(Modifier.fillMaxWidth().padding(10.dp)) {
            Text(text + if (matched) "  ✓" else if (wrong) "  ✗" else "", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
