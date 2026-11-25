package dev.jey.studydroid

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Leitner box progress per card id. Ids match the mod, so progress can be synced later. */
data class CardState(val box: Int = 0, val due: Long = 0, val seen: Int = 0, val right: Int = 0)

class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("studydroid", Context.MODE_PRIVATE)
    private val progressFile = File(context.filesDir, "progress.json")
    val deckDir = File(context.filesDir, "decks").apply { mkdirs() }

    val progress: MutableMap<String, CardState> = loadProgress()
    var xp: Int
        get() = prefs.getInt("xp", 0)
        set(v) = prefs.edit().putInt("xp", v).apply()
    val streak: Int get() = prefs.getInt("streak", 0)
    var vibration: Boolean
        get() = prefs.getBoolean("vibration", true)
        set(v) = prefs.edit().putBoolean("vibration", v).apply()
    var disabled: Set<String>
        get() = prefs.getStringSet("disabled", emptySet())!!
        set(v) = prefs.edit().putStringSet("disabled", v).apply()

    private fun loadProgress(): MutableMap<String, CardState> {
        val map = mutableMapOf<String, CardState>()
        runCatching {
            val o = JSONObject(progressFile.readText())
            for (id in o.keys()) {
                val c = o.getJSONObject(id)
                map[id] = CardState(c.optInt("box"), c.optLong("due"), c.optInt("seen"), c.optInt("right"))
            }
        }
        return map
    }

    private fun saveProgress() {
        val o = JSONObject()
        for ((id, s) in progress) {
            o.put(id, JSONObject().put("box", s.box).put("due", s.due).put("seen", s.seen).put("right", s.right))
        }
        val tmp = File(progressFile.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(progressFile)
    }

    fun state(id: String) = progress[id] ?: CardState()

    /**
     * @param quality 2 = right on the first try, 1 = right on the second try, 0 = wrong
     * @return XP gained
     */
    fun record(id: String, quality: Int): Int {
        val s = state(id)
        val box = when (quality) {
            2 -> minOf(s.box + 1, INTERVALS.size - 1)
            1 -> s.box
            else -> maxOf(0, s.box - 2)
        }
        val due = System.currentTimeMillis() + when (quality) {
            2 -> INTERVALS[box]
            1 -> 10 * MINUTE
            else -> MINUTE
        }
        progress[id] = CardState(box, due, s.seen + 1, s.right + if (quality > 0) 1 else 0)
        val gained = xpFor(quality)
        xp += gained
        saveProgress()
        return gained
    }

    var sessions: Int
        get() = prefs.getInt("sessions", 0)
        private set(v) = prefs.edit().putInt("sessions", v).apply()
    var answered: Int
        get() = prefs.getInt("answered", 0)
        private set(v) = prefs.edit().putInt("answered", v).apply()
    var firstTry: Int
        get() = prefs.getInt("firstTry", 0)
        private set(v) = prefs.edit().putInt("firstTry", v).apply()
    var correct: Int
        get() = prefs.getInt("correct", 0)
        private set(v) = prefs.edit().putInt("correct", v).apply()
    var bestCombo: Int
        get() = prefs.getInt("bestCombo", 0)
        private set(v) = prefs.edit().putInt("bestCombo", v).apply()

    /** A finished round counts all at once; an abandoned round counts nothing. */
    fun commitSession(results: List<Pair<String, Int>>, combo: Int) {
        for ((id, q) in results) record(id, q)
        sessions += 1
        answered += results.size
        firstTry += results.count { it.second == 2 }
        correct += results.count { it.second > 0 }
        if (combo > bestCombo) bestCombo = combo
        touchStreak()
    }

    fun touchStreak() {
        val today = LocalDate.now().toString()
        val last = prefs.getString("lastDay", "")
        if (last == today) return
        val next = if (last == LocalDate.now().minusDays(1).toString()) streak + 1 else 1
        prefs.edit().putInt("streak", next).putString("lastDay", today).apply()
    }

    fun loadDecks(): List<Deck> =
        deckDir.listFiles().orEmpty().filter { it.name.endsWith(".md") }.sortedBy { it.name }
            .map { DeckParser.parse(it.name, it.readText()) }

    /** Saves the deck if it has at least one valid card; returns it, or null if it has none. */
    fun importDeck(fileName: String, text: String): Deck? {
        val deck = DeckParser.parse(fileName, text)
        if (deck.cards.isEmpty()) return null
        File(deckDir, fileName).writeText(text)
        return deck
    }

    fun removeDeck(deck: Deck) {
        File(deckDir, deck.file).delete()
    }

    /** Due cards first (most overdue first), then new ones, then whatever is due soonest. */
    fun pickSession(cards: List<Card>, size: Int = 10, newLimit: Int = 5): List<Card> {
        val now = System.currentTimeMillis()
        val due = cards.filter { progress[it.id]?.let { s -> s.due <= now } == true }.sortedBy { progress[it.id]!!.due }
        val fresh = cards.filter { it.id !in progress }.take(newLimit)
        val later = cards.filter { progress[it.id]?.let { s -> s.due > now } == true }.sortedBy { progress[it.id]!!.due }
        return (due + fresh + later).take(size)
    }

    fun dueCount(cards: List<Card>): Int {
        val now = System.currentTimeMillis()
        return cards.count { (progress[it.id]?.due ?: 0) <= now }
    }

    companion object {
        fun xpFor(quality: Int) = when (quality) { 2 -> 10; 1 -> 5; else -> 0 }

        const val MINUTE = 60_000L
        private const val DAY = 24 * 60 * MINUTE
        val INTERVALS = longArrayOf(0, 10 * MINUTE, DAY, 3 * DAY, 7 * DAY, 21 * DAY)
    }
}
