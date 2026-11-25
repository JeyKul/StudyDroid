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
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                when (val s = screen) {
                    Screen.Home -> Home(store, active, onStart = { screen = Screen.Session(store.pickSession(active), active) }, onDecks = { screen = Screen.Decks })
                    Screen.Decks -> Decks(store, decks, disabled,
                        onToggle = { file, on -> disabled = if (on) disabled - file else disabled + file; store.disabled = disabled },
                        onChanged = { decks = store.loadDecks() },
                        onBack = { screen = Screen.Home })
                    is Screen.Session -> Session(store, s, onDone = { r -> store.touchStreak(); screen = Screen.Done(r, s.cards.size) })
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

@Composable
private fun Session(store: Store, s: Screen.Session, onDone: (Int) -> Unit) {
    val ctx = LocalContext.current
    val canSpeak = remember { SpeechRecognizer.isRecognitionAvailable(ctx) }
    var index by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    val progress by animateFloatAsState(index.toFloat() / s.cards.size, label = "progress")

    Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
        AnimatedContent(
            targetState = index,
            transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith fadeOut() },
            label = "card",
            modifier = Modifier.weight(1f),
        ) { i ->
            if (i < s.cards.size) {
                val card = s.cards[i]
                val ex = remember(i) { Exercises.make(card, s.pool, store.state(card.id).box, canSpeak) }
                ExerciseView(ex, onAnswered = { ok ->
                    store.record(card.id, ok)
                    if (ok) right++
                }, onNext = {
                    if (i + 1 >= s.cards.size) onDone(right) else index = i + 1
                })
            }
        }
    }
}

@Composable
private fun ExerciseView(ex: Exercise, onAnswered: (Boolean) -> Unit, onNext: () -> Unit) {
    val view = LocalView.current
    var result by remember { mutableStateOf<Boolean?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    val answer: (Boolean, String?) -> Unit = { ok, d ->
        if (result == null) {
            result = ok
            detail = d
            view.buzz(if (ok) Buzz.RIGHT else Buzz.WRONG)
            onAnswered(ok)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(ex.card.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        when (ex) {
            is Exercise.Gap -> GapView(ex, result != null, answer)
            is Exercise.Choose -> ChooseView(ex, result != null, answer)
            is Exercise.Terms -> TermsView(ex, result != null, answer)
            is Exercise.Order -> OrderView(ex, result != null, answer)
            is Exercise.Speak -> SpeakView(ex, result != null, answer)
        }
        AnimatedVisibility(result != null, enter = slideInVertically { it / 2 } + fadeIn()) {
            val ok = result == true
            Card(colors = CardDefaults.cardColors(containerColor = (if (ok) OkColor else BadColor).copy(alpha = 0.18f))) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(if (ok) R.string.right else R.string.wrong), style = MaterialTheme.typography.titleMedium,
                        color = if (ok) OkColor else BadColor, fontWeight = FontWeight.Bold)
                    detail?.let { Text(it) }
                    Text(stringResource(R.string.answer), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(ex.card.answer)
                    Button(onClick = { view.buzz(Buzz.TAP); onNext() }, Modifier.fillMaxWidth().padding(top = 6.dp).height(52.dp)) {
                        Text(stringResource(R.string.next))
                    }
                }
            }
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
