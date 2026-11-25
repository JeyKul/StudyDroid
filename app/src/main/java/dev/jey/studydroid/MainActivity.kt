package dev.jey.studydroid

import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        val haptics = Haptics(applicationContext)
        setContent {
            CompositionLocalProvider(LocalHaptics provides haptics) { StudyTheme { App(store) } }
        }
    }
}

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

// ---------- Navigation ----------

private sealed interface Screen {
    data object Home : Screen
    data object Decks : Screen
    data class Session(val cards: List<Card>, val pool: List<Card>) : Screen
    data class Done(val right: Int, val total: Int) : Screen
    data object Stats : Screen
}

@Composable
private fun App(store: Store) {
    var decks by remember { mutableStateOf(store.loadDecks()) }
    var disabled by remember { mutableStateOf(store.disabled) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val active = decks.filter { it.file !in disabled }.flatMap { it.cards }

    BackHandler(enabled = screen != Screen.Home && screen !is Screen.Session) { screen = Screen.Home }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        val s0 = screen
        if (s0 is Screen.Session) {
            Session(store, s0.cards, s0.pool,
                onDone = { results, best -> store.commitSession(results, best); screen = Screen.Done(results.count { it.second > 0 }, s0.cards.size) },
                onLeave = { screen = Screen.Home })
            return@Surface
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                when (val s = screen) {
                    Screen.Home -> Home(store, active, onStart = { screen = Screen.Session(store.pickSession(active), active) }, onDecks = { screen = Screen.Decks }, onStats = { screen = Screen.Stats })
                    Screen.Decks -> Decks(store, decks, disabled,
                        onToggle = { file, on -> disabled = if (on) disabled - file else disabled + file; store.disabled = disabled },
                        onChanged = { decks = store.loadDecks() },
                        onBack = { screen = Screen.Home })
                    is Screen.Session -> {}
                    Screen.Stats -> Stats(store, decks.filter { it.file !in disabled }, onBack = { screen = Screen.Home })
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
private fun Home(store: Store, cards: List<Card>, onStart: () -> Unit, onDecks: () -> Unit, onStats: () -> Unit) {
    val haptics = LocalHaptics.current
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
                haptics.press()
                if (cards.isEmpty()) Toast.makeText(ctx, noCards, Toast.LENGTH_SHORT).show() else onStart()
            },
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) { Text(stringResource(R.string.start), style = MaterialTheme.typography.titleLarge) }
        Row {
            TextButton(onClick = onStats) { Text(stringResource(R.string.stats)) }
            TextButton(onClick = onDecks) { Text(stringResource(R.string.decks)) }
        }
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
        val copied = stringResource(R.string.prompt_copied)
        OutlinedButton(onClick = {
            val lang = if (java.util.Locale.getDefault().language == "de") "de" else "en"
            val prompt = ctx.assets.open("prompt/$lang.md").bufferedReader().use { it.readText() }
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("StudyDroid prompt", prompt))
            // Android 13+ shows its own "copied" popup.
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, copied, Toast.LENGTH_LONG).show()
        }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.copy_prompt)) }
        Text(stringResource(R.string.prompt_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onBack, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.back)) }
    }
}

private fun displayName(ctx: android.content.Context, uri: Uri): String =
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "deck-${System.currentTimeMillis()}.md"

// ---------- Stats ----------

@Composable
private fun Stats(store: Store, decks: List<Deck>, onBack: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.stats), style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(store.streak, stringResource(R.string.streak), Modifier.weight(1f))
            Stat(store.bestCombo, stringResource(R.string.best_combo), Modifier.weight(1f))
            Stat(store.xp, stringResource(R.string.xp), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(store.sessions, stringResource(R.string.rounds), Modifier.weight(1f))
            Stat(store.answered, stringResource(R.string.answered), Modifier.weight(1f))
            Stat(if (store.answered == 0) 0 else store.firstTry * 100 / store.answered, stringResource(R.string.first_try_pct), Modifier.weight(1f))
        }
        Text(stringResource(R.string.mastery), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        for (deck in decks) {
            val boxes = deck.cards.map { store.state(it.id) }
            val learned = boxes.count { it.box >= 3 }
            val started = boxes.count { it.seen > 0 }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(deck.name, style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(progress = { if (deck.cards.isEmpty()) 0f else learned.toFloat() / deck.cards.size }, Modifier.fillMaxWidth())
                    Text(stringResource(R.string.mastery_line, learned, started, deck.cards.size),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        TextButton(onClick = onBack, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.back)) }
    }
}

// ---------- Done ----------

@Composable
private fun Done(store: Store, s: Screen.Done, onAgain: () -> Unit, onHome: () -> Unit) {
    val haptics = LocalHaptics.current
    LaunchedEffect(Unit) { haptics.right() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.done), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.result, s.right, s.total), style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(store.streak, stringResource(R.string.streak), Modifier.weight(1f))
            Stat(store.xp, stringResource(R.string.xp), Modifier.weight(1f))
        }
        Button(onClick = { haptics.press(); onAgain() }, Modifier.fillMaxWidth().height(64.dp)) { Text(stringResource(R.string.again), style = MaterialTheme.typography.titleLarge) }
        TextButton(onClick = onHome) { Text(stringResource(R.string.home)) }
    }
}
