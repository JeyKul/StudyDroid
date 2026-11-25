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
            Session(store, s0.cards, s0.pool, onDone = { r -> store.touchStreak(); screen = Screen.Done(r, s0.cards.size) })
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
