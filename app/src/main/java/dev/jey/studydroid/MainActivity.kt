package dev.jey.studydroid

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    /** Decks shared to the app (share sheet or "open with"), waiting to be imported by the UI. */
    private val incoming = mutableStateListOf<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        val haptics = Haptics(applicationContext).apply { enabled = store.vibration }
        if (savedInstanceState == null) receive(intent)
        setContent {
            CompositionLocalProvider(LocalHaptics provides haptics) { StudyTheme { App(store, incoming) } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent?) {
        intent ?: return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uris += it }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) uris += uri
                else intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                    val name = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
                        ?: "deck-${System.currentTimeMillis()}"
                    incoming += safeName(name) to text
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
            }
        }
        for (uri in uris) runCatching {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            incoming += safeName(displayName(this, uri)) to text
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
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography.hyphenated(), content = content)
}

/**
 * Breaks long words with a hyphen ("Versicherungspflicht-grenze") instead of chopping off
 * the last letter. [lang] picks the hyphenation rules, e.g. the deck's language.
 */
fun Typography.hyphenated(lang: String? = null): Typography {
    val locales = lang?.let { androidx.compose.ui.text.intl.LocaleList(it) }
    fun TextStyle.h() = copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph, localeList = locales ?: localeList)
    return Typography(
        displayLarge.h(), displayMedium.h(), displaySmall.h(),
        headlineLarge.h(), headlineMedium.h(), headlineSmall.h(),
        titleLarge.h(), titleMedium.h(), titleSmall.h(),
        bodyLarge.h(), bodyMedium.h(), bodySmall.h(),
        labelLarge.h(), labelMedium.h(), labelSmall.h(),
    )
}

// ---------- Import helpers ----------

fun displayName(ctx: Context, uri: Uri): String =
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "deck-${System.currentTimeMillis()}"

/** File name safe for the deck folder, always ending in .md. */
fun safeName(name: String): String {
    val base = name.substringAfterLast('/').removeSuffix(".md").removeSuffix(".txt")
        .replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim().ifEmpty { "deck" }.take(60)
    return "$base.md"
}

/** Imports decks and shows one toast with the result. Returns true if anything was added. */
private fun importAll(ctx: Context, store: Store, files: List<Pair<String, String>>): Boolean {
    val ok = mutableListOf<String>()
    val failed = mutableListOf<String>()
    for ((name, text) in files) {
        when (val r = store.importDeck(name, text)) {
            null -> failed += name
            else -> ok += "${r.name} (${r.cards.size})"
        }
    }
    val msg = buildList {
        if (ok.isNotEmpty()) add(ctx.getString(R.string.imported, ok.joinToString()))
        if (failed.isNotEmpty()) add(ctx.getString(R.string.import_no_cards, failed.joinToString()))
    }.joinToString("\n")
    if (msg.isNotEmpty()) Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    return ok.isNotEmpty()
}

@Composable
private fun rememberDeckPicker(store: Store, onChanged: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val files = uris.mapNotNull { uri ->
            runCatching {
                safeName(displayName(ctx, uri)) to ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            }.getOrNull()
        }
        if (importAll(ctx, store, files)) onChanged()
    }
    return { launcher.launch(arrayOf("text/*", "application/octet-stream")) }
}

private fun copyPrompt(ctx: Context) {
    val lang = if (java.util.Locale.getDefault().language == "de") "de" else "en"
    val prompt = ctx.assets.open("prompt/$lang.md").bufferedReader().use { it.readText() }
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("StudyDroid prompt", prompt))
    // Android 13+ shows its own "copied" popup.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, R.string.prompt_copied, Toast.LENGTH_LONG).show()
}

// ---------- Navigation ----------

private sealed interface Screen {
    val depth: Int
    data object Home : Screen { override val depth = 0 }
    data object Decks : Screen { override val depth = 1 }
    data object Stats : Screen { override val depth = 1 }
    data class Session(val cards: List<Card>, val pool: List<Card>) : Screen { override val depth = 2 }
    data class Done(val right: Int, val total: Int) : Screen { override val depth = 3 }
}

@Composable
private fun App(store: Store, incoming: MutableList<Pair<String, String>>) {
    val ctx = LocalContext.current
    var decks by remember { mutableStateOf(store.loadDecks()) }
    var disabled by remember { mutableStateOf(store.disabled) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val active = decks.filter { it.file !in disabled }.flatMap { it.cards }

    // Decks shared to the app: import, then show them.
    LaunchedEffect(incoming.size) {
        if (incoming.isEmpty()) return@LaunchedEffect
        val files = incoming.toList()
        incoming.clear()
        if (importAll(ctx, store, files)) {
            decks = store.loadDecks()
            if (screen !is Screen.Session) screen = Screen.Decks
        }
    }

    BackHandler(enabled = screen != Screen.Home && screen !is Screen.Session) { screen = Screen.Home }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            targetState = screen,
            contentKey = { it::class },
            transitionSpec = {
                // Deeper screens slide in from the right, going back slides to the right.
                val forward = targetState.depth >= initialState.depth
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(280)) { dir * it / 4 } + fadeIn(tween(280))) togetherWith
                    (slideOutHorizontally(tween(220)) { -dir * it / 4 } + fadeOut(tween(180)))
            },
            label = "screen",
        ) { s ->
            if (s is Screen.Session) {
                Session(store, s.cards, s.pool,
                    onDone = { results, best -> store.commitSession(results, best); screen = Screen.Done(results.count { it.second > 0 }, s.cards.size) },
                    onLeave = { screen = Screen.Home })
                return@AnimatedContent
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                    val start = { screen = Screen.Session(store.pickSession(active), active) }
                    when (s) {
                        Screen.Home ->
                            if (decks.isEmpty()) Setup(store, onChanged = { decks = store.loadDecks() })
                            else Home(store, active, onStart = start, onDecks = { screen = Screen.Decks }, onStats = { screen = Screen.Stats })
                        Screen.Decks -> Decks(store, decks, disabled,
                            onToggle = { file, on -> disabled = if (on) disabled - file else disabled + file; store.disabled = disabled },
                            onChanged = { decks = store.loadDecks() },
                            onBack = { screen = Screen.Home })
                        Screen.Stats -> Stats(store, decks.filter { it.file !in disabled }, onBack = { screen = Screen.Home })
                        is Screen.Done -> Done(store, s, onAgain = start, onHome = { screen = Screen.Home })
                        is Screen.Session -> {}
                    }
                }
            }
        }
    }
}

// ---------- Setup (no decks yet) ----------

@Composable
private fun Setup(store: Store, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberDeckPicker(store, onChanged)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("StudyDroid", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.setup_text), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Button(onClick = pick, Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.import_deck), style = MaterialTheme.typography.titleLarge)
        }
        OutlinedButton(onClick = { copyPrompt(ctx) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.copy_prompt)) }
        Text(stringResource(R.string.prompt_help), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Text(stringResource(R.string.share_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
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
            TextButton(onClick = { haptics.tap(); onStats() }) { Text(stringResource(R.string.stats)) }
            TextButton(onClick = { haptics.tap(); onDecks() }) { Text(stringResource(R.string.decks)) }
        }
        var vibration by remember { mutableStateOf(store.vibration) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.vibration), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Switch(vibration, onCheckedChange = {
                vibration = it
                store.vibration = it
                haptics.enabled = it
                haptics.press()
            }, Modifier.scale(0.8f))
        }
    }
}

// ---------- Progress bar: new / learning / learned ----------

private data class Mastery(val new: Int, val learning: Int, val learned: Int, val due: Int) {
    val total get() = new + learning + learned
}

private fun mastery(store: Store, deck: Deck): Mastery {
    val now = System.currentTimeMillis()
    val states = deck.cards.map { store.progress[it.id] }
    return Mastery(
        new = states.count { it == null },
        learning = states.count { it != null && it.box < 3 },
        learned = states.count { it != null && it.box >= 3 },
        due = states.count { it == null || it.due <= now },
    )
}

@Composable
private fun MasteryBar(m: Mastery) {
    val learning = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (m.learned > 0) Box(Modifier.weight(m.learned.toFloat()).fillMaxHeight().background(OkColor))
        if (m.learning > 0) Box(Modifier.weight(m.learning.toFloat()).fillMaxHeight().background(learning))
        if (m.new > 0) Spacer(Modifier.weight(m.new.toFloat()))
    }
}

@Composable
private fun MasteryLegend(m: Mastery) = Text(
    stringResource(R.string.mastery_line, m.learned, m.learning, m.new),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

// ---------- Decks ----------

@Composable
private fun Decks(store: Store, decks: List<Deck>, disabled: Set<String>, onToggle: (String, Boolean) -> Unit, onChanged: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberDeckPicker(store, onChanged)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.decks), style = MaterialTheme.typography.headlineMedium)
        for (deck in decks) {
            val m = mastery(store, deck)
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deck.file !in disabled, onCheckedChange = { onToggle(deck.file, it) })
                        Column(Modifier.weight(1f)) {
                            Text(deck.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.cards, deck.cards.size) + " · " + stringResource(R.string.due_count, m.due) +
                                    if (deck.problems.isNotEmpty()) " · " + stringResource(R.string.problems, deck.problems.size) else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (deck.problems.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { store.removeDeck(deck); onChanged() }) { Text(stringResource(R.string.remove)) }
                    }
                    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MasteryBar(m)
                        MasteryLegend(m)
                    }
                }
            }
        }
        FilledTonalButton(onClick = pick, Modifier.fillMaxWidth()) { Text(stringResource(R.string.import_deck)) }
        OutlinedButton(onClick = { copyPrompt(ctx) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.copy_prompt)) }
        Text(stringResource(R.string.prompt_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.share_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onBack, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.back)) }
    }
}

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
            val m = mastery(store, deck)
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(deck.name, style = MaterialTheme.typography.titleSmall)
                    MasteryBar(m)
                    MasteryLegend(m)
                }
            }
        }
        Text(stringResource(R.string.mastery_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
