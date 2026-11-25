package dev.jey.studydroid

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringArrayResource
import kotlinx.coroutines.delay
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        setContent { StudyTheme { App(store) } }
    }
}

// ---------- Theme and haptics ----------

@Composable
fun StudyTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF8BD68A))
        else -> lightColorScheme(primary = Color(0xFF2E6B30))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

private val OkColor = Color(0xFF3FA34D)
private val BadColor = Color(0xFFD9534F)

private enum class Buzz { TAP, RIGHT, WRONG }

private fun View.buzz(kind: Buzz) {
    val c = when (kind) {
        Buzz.TAP -> HapticFeedbackConstants.KEYBOARD_TAP
        Buzz.RIGHT -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        Buzz.WRONG -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
    }
    performHapticFeedback(c)
}

// ---------- Navigation ----------

private sealed interface Screen {
    data object Home : Screen
    data object Decks : Screen
    data class Session(val cards: List<Card>, val pool: List<Card>) : Screen
    data class Done(val right: Int, val total: Int) : Screen
}

@Composable
private fun App(store: Store) {
    var decks by remember { mutableStateOf(store.loadDecks()) }
    var disabled by remember { mutableStateOf(store.disabled) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val active = decks.filter { it.file !in disabled }.flatMap { it.cards }

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        val s0 = screen
        if (s0 is Screen.Session) {
            Session(store, s0, onDone = { r -> store.touchStreak(); screen = Screen.Done(r, s0.cards.size) })
            return@Surface
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                when (val s = screen) {
                    Screen.Home -> Home(store, active, onStart = { screen = Screen.Session(store.pickSession(active), active) }, onDecks = { screen = Screen.Decks })
                    Screen.Decks -> Decks(store, decks, disabled,
                        onToggle = { file, on -> disabled = if (on) disabled - file else disabled + file; store.disabled = disabled },
                        onChanged = { decks = store.loadDecks() },
                        onBack = { screen = Screen.Home })
                    is Screen.Session -> {}
                    is Screen.Done -> Done(store, s, onAgain = { screen = Screen.Session(store.pickSession(active), active) }, onHome = { screen = Screen.Home })
                }
            }
        }
    }
}

// ---------- Home ----------

@Composable
private fun Stat(value: Int, label: String, modifier: Modifier) {
    ElevatedCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$value", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Home(store: Store, cards: List<Card>, onStart: () -> Unit, onDecks: () -> Unit) {
    val view = LocalView.current
    val ctx = LocalContext.current
    val noCards = stringResource(R.string.no_cards)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("StudyDroid", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(store.streak, stringResource(R.string.streak), Modifier.weight(1f))
            Stat(store.dueCount(cards), stringResource(R.string.due), Modifier.weight(1f))
            Stat(store.xp, stringResource(R.string.xp), Modifier.weight(1f))
        }
        Button(
            onClick = {
                view.buzz(Buzz.TAP)
                if (cards.isEmpty()) Toast.makeText(ctx, noCards, Toast.LENGTH_SHORT).show() else onStart()
            },
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) { Text(stringResource(R.string.start), style = MaterialTheme.typography.titleLarge) }
        TextButton(onClick = onDecks) { Text(stringResource(R.string.decks)) }
    }
}

// ---------- Decks ----------

@Composable
private fun Decks(store: Store, decks: List<Deck>, disabled: Set<String>, onToggle: (String, Boolean) -> Unit, onChanged: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val importedMsg = stringResource(R.string.imported, "%s")
    val failedMsg = stringResource(R.string.import_failed, "%s")
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val names = mutableListOf<String>()
        for (uri in uris) {
            runCatching {
                val name = displayName(ctx, uri).let { if (it.endsWith(".md")) it else "$it.md" }
                val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                File(store.deckDir, name).writeText(text)
                names += name
            }.onFailure { Toast.makeText(ctx, failedMsg.format(it.message), Toast.LENGTH_LONG).show() }
        }
        if (names.isNotEmpty()) {
            Toast.makeText(ctx, importedMsg.format(names.joinToString()), Toast.LENGTH_SHORT).show()
            onChanged()
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.decks), style = MaterialTheme.typography.headlineMedium)
        for (deck in decks) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = deck.file !in disabled, onCheckedChange = { onToggle(deck.file, it) })
                    Column(Modifier.weight(1f)) {
                        Text(deck.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.cards, deck.cards.size) +
                                if (deck.problems.isNotEmpty()) " · " + stringResource(R.string.problems, deck.problems.size) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (deck.problems.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (store.isImported(deck)) TextButton(onClick = { File(store.deckDir, deck.file).delete(); onChanged() }) {
                        Text(stringResource(R.string.remove))
                    }
                }
            }
        }
        FilledTonalButton(onClick = { picker.launch(arrayOf("text/*", "application/octet-stream")) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.import_deck))
        }
        TextButton(onClick = onBack, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.back)) }
    }
}

private fun displayName(ctx: android.content.Context, uri: Uri): String =
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "deck-${System.currentTimeMillis()}.md"

// ---------- Session ----------

private enum class Phase { QUESTION, EXERCISE, RESULT }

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

@Composable
private fun Session(store: Store, s: Screen.Session, onDone: (Int) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val canSpeak = remember { SpeechRecognizer.isRecognitionAvailable(ctx) }
    var index by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(Phase.QUESTION) }
    var lastOk by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    val progress by animateFloatAsState(index.toFloat() / s.cards.size, label = "progress")
    val card = s.cards[index]
    val ex = remember(index) { Exercises.make(card, s.pool, store.state(card.id).box, canSpeak) }

    val next = {
        view.buzz(Buzz.TAP)
        if (index + 1 >= s.cards.size) onDone(right)
        else { index++; detail = null; phase = Phase.QUESTION }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).widthIn(max = 560.dp).align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(progress = { progress }, Modifier.weight(1f))
                AnimatedVisibility(combo >= 2) {
                    Text("🔥 $combo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
            AnimatedContent(
                targetState = index to (phase == Phase.QUESTION),
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(120)) },
                label = "phase",
                modifier = Modifier.weight(1f),
            ) { (_, asking) ->
                if (asking) QuestionFocus(card.question) { view.buzz(Buzz.TAP); phase = Phase.EXERCISE }
                else ExerciseView(ex) { ok, d ->
                    if (phase != Phase.EXERCISE) return@ExerciseView
                    store.record(card.id, ok)
                    lastOk = ok
                    detail = d
                    if (ok) { right++; combo++ } else combo = 0
                    view.buzz(if (ok) Buzz.RIGHT else Buzz.WRONG)
                    if (ok && combo >= 3) view.postDelayed({ view.buzz(Buzz.RIGHT) }, 120)
                    phase = Phase.RESULT
                }
            }
        }
        ResultOverlay(phase == Phase.RESULT, lastOk, combo, card.answer, detail, onNext = next)
    }
}

/** The question alone, big and centered. Tap anywhere to get the answer options. */
@Composable
private fun QuestionFocus(question: String, onContinue: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.35f, 0.9f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "alpha",
    )
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onContinue),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            question, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp),
        )
        Text(
            stringResource(R.string.tap_answer), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = pulse),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
        )
    }
}

/** Circle grows from the center over the whole screen, then the praise pops in. */
@Composable
private fun ResultOverlay(visible: Boolean, ok: Boolean, combo: Int, answer: String, detail: String?, onNext: () -> Unit) {
    val radius = remember { Animatable(0f) }
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            delay(350) // let the tapped option light up first
            show = true
            radius.snapTo(0f)
            radius.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        } else if (show) {
            radius.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
            show = false
        }
    }
    if (!show) return

    val color = resultColor(ok)
    val praise = stringArrayResource(if (ok) R.array.praise else R.array.comfort)
    val word = remember(visible, ok) { praise.random() }
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(visible) {
        if (visible) {
            pop.snapTo(0.4f)
            delay(180)
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f))
        }
    }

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
                Text(stringResource(R.string.xp_gain, 10), style = MaterialTheme.typography.titleLarge, color = OkColor, fontWeight = FontWeight.Bold)
                if (combo >= 2) Text("🔥 " + stringResource(R.string.combo, combo), style = MaterialTheme.typography.titleMedium)
            } else {
                detail?.let { Text(it, textAlign = TextAlign.Center) }
                Text(answer, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.tap_continue), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ExerciseView(ex: Exercise, onAnswer: (Boolean, String?) -> Unit) {
    var result by remember { mutableStateOf<Boolean?>(null) }
    val answer: (Boolean, String?) -> Unit = { ok, d -> if (result == null) { result = ok; onAnswer(ok, d) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(ex.card.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        when (ex) {
            is Exercise.Gap -> GapView(ex, result != null, answer)
            is Exercise.Choose -> ChooseView(ex, result != null, answer)
            is Exercise.Terms -> TermsView(ex, result != null, answer)
            is Exercise.Order -> OrderView(ex, result != null, answer)
            is Exercise.Speak -> SpeakView(ex, result != null, answer)
        }
    }
}

@Composable
private fun Hint(id: Int) =
    Text(stringResource(id), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Colors for an option after the answer is shown. */
@Composable
private fun optionColors(state: Boolean?) = when (state) {
    true -> ButtonDefaults.outlinedButtonColors(containerColor = OkColor.copy(alpha = 0.22f))
    false -> ButtonDefaults.outlinedButtonColors(containerColor = BadColor.copy(alpha = 0.22f))
    null -> ButtonDefaults.outlinedButtonColors()
}

@Composable
private fun OptionButton(text: String, state: Boolean?, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, colors = optionColors(state),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) { Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun GapView(ex: Exercise.Gap, locked: Boolean, answer: (Boolean, String?) -> Unit) {
    var picked by remember { mutableStateOf<String?>(null) }
    Hint(R.string.gap_hint)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Text(
            ex.before + (if (locked) "[${ex.word}]" else "_____") + ex.after,
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge,
        )
    }
    for (o in ex.options) {
        val state = if (!locked) null else if (o == ex.word) true else if (o == picked) false else null
        OptionButton(o, state, !locked) { picked = o; answer(o == ex.word, null) }
    }
}

@Composable
private fun ChooseView(ex: Exercise.Choose, locked: Boolean, answer: (Boolean, String?) -> Unit) {
    var picked by remember { mutableStateOf<String?>(null) }
    Hint(R.string.choose_hint)
    for (o in ex.options) {
        val state = if (!locked) null else if (o == ex.correct) true else if (o == picked) false else null
        OptionButton(o, state, !locked) { picked = o; answer(o == ex.correct, null) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TermsView(ex: Exercise.Terms, locked: Boolean, answer: (Boolean, String?) -> Unit) {
    val view = LocalView.current
    var picked by remember { mutableStateOf(setOf<String>()) }
    Hint(R.string.terms_hint)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in ex.options) {
            val isRight = o in ex.right
            val sel = o in picked
            FilterChip(
                selected = sel,
                onClick = { if (!locked) { view.buzz(Buzz.TAP); picked = if (sel) picked - o else picked + o } },
                label = { Text(o) },
                colors = when {
                    !locked -> FilterChipDefaults.filterChipColors()
                    isRight && sel -> FilterChipDefaults.filterChipColors(selectedContainerColor = OkColor.copy(alpha = 0.35f))
                    isRight -> FilterChipDefaults.filterChipColors(containerColor = OkColor.copy(alpha = 0.15f))
                    sel -> FilterChipDefaults.filterChipColors(selectedContainerColor = BadColor.copy(alpha = 0.35f))
                    else -> FilterChipDefaults.filterChipColors()
                },
            )
        }
    }
    if (!locked) Button(onClick = { answer(picked == ex.right, null) }, Modifier.fillMaxWidth().height(52.dp), enabled = picked.isNotEmpty()) {
        Text(stringResource(R.string.check))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderView(ex: Exercise.Order, locked: Boolean, answer: (Boolean, String?) -> Unit) {
    val view = LocalView.current
    // Indexes into ex.tiles, so duplicate words stay separate tiles.
    var built by remember { mutableStateOf(listOf<Int>()) }
    Hint(R.string.order_hint)
    OutlinedCard(Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        FlowRow(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            built.forEachIndexed { pos, t ->
                val ok = ex.tiles[t] == ex.words.getOrNull(pos)
                InputChip(
                    selected = locked,
                    onClick = { if (!locked) { view.buzz(Buzz.TAP); built = built - t } },
                    label = { Text(ex.tiles[t]) },
                    colors = if (locked) InputChipDefaults.inputChipColors(selectedContainerColor = (if (ok) OkColor else BadColor).copy(alpha = 0.3f))
                    else InputChipDefaults.inputChipColors(),
                )
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ex.tiles.forEachIndexed { t, w ->
            AssistChip(
                enabled = !locked && t !in built,
                onClick = {
                    view.buzz(Buzz.TAP)
                    val next = built + t
                    built = next
                    if (next.size == ex.tiles.size) answer(next.map { ex.tiles[it] } == ex.words, null)
                },
                label = { Text(w) },
            )
        }
    }
}

@Composable
private fun SpeakView(ex: Exercise.Speak, locked: Boolean, answer: (Boolean, String?) -> Unit) {
    var text by remember { mutableStateOf("") }
    val missingFmt = stringResource(R.string.missing, "%s")
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            text = listOf(text, said).filter { it.isNotBlank() }.joinToString(" ")
        }
    }
    val locale = when (ex.card.lang) { "en" -> "en-US"; "pl" -> "pl-PL"; "sh" -> "hr-HR"; else -> "de-DE" }
    Hint(R.string.speak_hint)
    FilledTonalButton(
        onClick = {
            speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, ex.card.question))
        },
        enabled = !locked, modifier = Modifier.fillMaxWidth().height(64.dp),
    ) { Text("🎤  " + stringResource(R.string.speak), style = MaterialTheme.typography.titleMedium) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), enabled = !locked, minLines = 3,
        placeholder = { Text(stringResource(R.string.type_here)) })
    if (!locked) Button(
        onClick = {
            val hits = Exercises.checkKeys(ex.card, text)
            val missing = ex.card.keys.filterIndexed { i, _ -> !hits[i] }.map { it[0] }
            answer(missing.isEmpty(), if (missing.isEmpty()) null else missingFmt.format(missing.joinToString()))
        },
        enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text(stringResource(R.string.check)) }
}

// ---------- Done ----------

@Composable
private fun Done(store: Store, s: Screen.Done, onAgain: () -> Unit, onHome: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.done), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.result, s.right, s.total), style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(store.streak, stringResource(R.string.streak), Modifier.weight(1f))
            Stat(store.xp, stringResource(R.string.xp), Modifier.weight(1f))
        }
        Button(onClick = onAgain, Modifier.fillMaxWidth().height(64.dp)) { Text(stringResource(R.string.again), style = MaterialTheme.typography.titleLarge) }
        TextButton(onClick = onHome) { Text(stringResource(R.string.home)) }
    }
}
