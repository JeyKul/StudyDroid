package dev.jey.studydroid

import java.text.Normalizer

/**
 * One card of a StudyCraft deck. Same Markdown format as the Minecraft mod
 * (see DeckParser.java in JeyKul/studycraft), so decks and card ids are shared.
 *
 * Optional fields only StudyDroid uses:
 *   gap: Ping sendet {ICMP}-Echo-Requests.   sentence with the gap word in {braces}
 *   distractors: TCP, UDP, ARP              wrong options for tap exercises
 */
data class Card(
    val id: String,
    val question: String,
    val answer: String,
    val keys: List<List<String>>,
    val wrong: List<List<String>>,
    val distractors: List<String>,
    val gap: String,
    val lang: String,
    val deck: String = "",
)

data class Deck(val file: String, val name: String, val lang: String, val cards: List<Card>, val problems: List<String>)

object DeckParser {
    private val notesTitles = setOf("notizen", "notes", "notatki", "biljeske", "beleske", "zabiljeske")
    private val cardFields = setOf("id", "answer", "keys", "wrong", "source", "image", "imagehint", "gap", "distractors")

    private class Builder(val question: String, val line: Int) {
        var id = ""
        var answer = ""
        var gap = ""
        val keys = mutableListOf<List<String>>()
        val wrong = mutableListOf<List<String>>()
        var distractors = listOf<String>()
    }

    private fun splitField(line: String): Pair<String, String>? {
        val colon = line.indexOf(':')
        if (colon <= 0) return null
        val name = line.substring(0, colon).trim().lowercase()
        if (!name.matches(Regex("[a-z]+"))) return null
        return name to line.substring(colon + 1).trim()
    }

    fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()

    /** Never throws on bad content: broken cards are skipped and listed in [Deck.problems]. */
    fun parse(file: String, text: String): Deck {
        val lines = text.lines()
        val cards = mutableListOf<Card>()
        val problems = mutableListOf<String>()
        var deckName = file.removeSuffix(".md")
        var lang = "de"
        var i = 0

        if (lines.isNotEmpty() && lines[0].trim() == "---") {
            var end = -1
            for (j in 1 until lines.size) {
                if (lines[j].trim() == "---") { end = j; break }
                val kv = splitField(lines[j]) ?: continue
                if (kv.first == "deck" && kv.second.isNotEmpty()) deckName = kv.second
                if (kv.first == "lang" && kv.second.isNotEmpty()) lang = kv.second.lowercase()
            }
            if (end < 0) problems += "$file:1: front matter not closed with ---" else i = end + 1
        }

        var inNotes = false
        var cur: Builder? = null
        var list: String? = null
        var last: String? = null // last field name, to join wrapped lines

        fun finish() {
            val b = cur ?: return
            val missing = buildList {
                if (b.id.isEmpty()) add("id")
                if (b.answer.isEmpty()) add("answer")
                if (b.keys.isEmpty()) add("keys")
            }
            if (missing.isNotEmpty()) problems += "$file:${b.line}: card skipped, missing ${missing.joinToString()}"
            else cards += Card(b.id, b.question, b.answer, b.keys.toList(), b.wrong.toList(), b.distractors, b.gap, lang, deckName)
            cur = null
        }

        while (i < lines.size) {
            val line = lines[i].trim()
            val no = i + 1
            i++
            if (line.startsWith("# ")) {
                finish()
                inNotes = plain(line.substring(2)) in notesTitles
                list = null
                continue
            }
            if (inNotes) continue
            if (line.startsWith("## ")) {
                finish()
                cur = Builder(line.substring(3).trim(), no)
                list = null
                last = null
                continue
            }
            if (line.isEmpty()) continue
            val b = cur
            if (b == null) {
                val kv = splitField(line)
                if (kv != null && kv.first in cardFields) problems += "$file:$no: field \"${kv.first}\" outside a card"
                continue
            }
            if (line.startsWith("- ") && list != null) {
                val concept = line.substring(2).split('|').map { it.trim() }.filter { it.isNotEmpty() }
                when {
                    concept.isEmpty() -> problems += "$file:$no: empty list item"
                    list == "keys" -> b.keys += concept
                    else -> b.wrong += concept
                }
                continue
            }
            val kv = splitField(line)
            if (kv == null) {
                // AI generators sometimes wrap the answer onto the next line: join it back.
                if (last == "answer" && !line.startsWith("- ")) { b.answer = (b.answer + " " + line).trim(); continue }
                if (last == "gap") { b.gap = (b.gap + " " + line).trim(); continue }
                problems += "$file:$no: not understood: $line"; continue
            }
            list = null
            last = kv.first
            when (kv.first) {
                "id" -> b.id = kv.second
                "answer" -> b.answer = kv.second
                "gap" -> b.gap = kv.second
                "distractors" -> b.distractors = kv.second.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                "keys", "wrong" -> list = kv.first
                "source", "image", "imagehint" -> {}
                else -> problems += "$file:$no: unknown field \"${kv.first}\""
            }
        }
        finish()
        return Deck(file, deckName, lang, cards, problems)
    }
}
