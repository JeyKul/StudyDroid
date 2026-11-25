package dev.jey.studydroid

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Wrong answers that look like the right one. Another card's answer is a giveaway
 * ("Die Bundesagentur für Arbeit" as an option for a question about a percentage),
 * so instead the right answer gets one detail changed: a number, a swapped pair,
 * an opposite. To pick the right option you have to know the detail.
 */
object Variants {
    /** Word stems that flip into each other. Endings are kept: "gesetzlichen" → "privaten". */
    private val opposites = mapOf(
        "de" to listOf(
            "gesetzlich" to "privat", "Arbeitgeber" to "Arbeitnehmer", "mehr" to "weniger",
            "höher" to "niedriger", "steigt" to "sinkt", "Brutto" to "Netto", "brutto" to "netto",
            "monatlich" to "jährlich", "Monat" to "Jahr", "befristet" to "unbefristet", "älter" to "jünger",
        ),
        "en" to listOf(
            "public" to "private", "employer" to "employee", "more" to "less",
            "higher" to "lower", "gross" to "net", "monthly" to "yearly", "rises" to "falls",
        ),
    )
    private val endings = setOf("", "e", "en", "er", "es", "em", "n", "s", "lohn", "lohns", "einkommen", "einkommens", "arbeitsentgelts")

    private val numberWords = mapOf(
        "de" to listOf("ein", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf", "zwölf"),
        "en" to listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve"),
    )

    private val wordRe = Regex("\\p{L}+")
    private val numberRe = Regex("\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|\\d+(?:,\\d+)?")

    /** Plausible wrong versions of [answer] (a sentence or a single gap word), never the answer itself. */
    fun of(answer: String, lang: String, deck: List<Card> = emptyList()): List<String> {
        val out = linkedSetOf<String>()
        out += swapNumbers(answer)
        out += flipOpposites(answer, lang)
        out += changeNumbers(answer, deck)
        out += changeNumberWords(answer, lang)
        val right = Exercises.fold(answer)
        return out.filter { Exercises.fold(it) != right }.distinctBy { Exercises.fold(it) }
    }

    private fun matchCase(like: String, word: String) =
        if (like.first().isUpperCase()) word.replaceFirstChar { it.uppercase() } else word.replaceFirstChar { it.lowercase() }

    /** Flip every opposite in one go, and each pair on its own, so "weniger … mehr" becomes "mehr … weniger". */
    private fun flipOpposites(s: String, lang: String): List<String> {
        val pairs = opposites[lang] ?: return emptyList()
        fun flip(w: String, only: Pair<String, String>?): String? {
            for (p in if (only != null) listOf(only) else pairs) for ((a, b) in listOf(p, p.second to p.first)) {
                if (!w.startsWith(a, ignoreCase = true)) continue
                val rest = w.substring(a.length)
                if (rest.lowercase() in endings) return matchCase(w, b) + rest
            }
            return null
        }
        val hits = pairs.filter { p -> wordRe.findAll(s).any { flip(it.value, p) != null } }
        val all = wordRe.replace(s) { flip(it.value, null) ?: it.value }
        val each = hits.map { p -> wordRe.replace(s) { flip(it.value, p) ?: it.value } }
        // "gesetzliche und private" → "private und gesetzliche" says the same thing: drop pure reorders.
        val words = { x: String -> wordRe.findAll(x.lowercase()).map { it.value }.sorted().toList() }
        val same = words(s)
        val negated = Regex("\\s+nicht\\b").takeIf { lang == "de" && it.containsMatchIn(s) }?.replace(s, "")
        // But "weniger Zahler für mehr Bezieher" → "mehr Zahler für weniger Bezieher" is a real change.
        val coordinated = Regex("(\\p{L}+),? (?:und|oder|and|or) (\\p{L}+)").findAll(s)
            .any { flip(it.groupValues[1], null) != null && flip(it.groupValues[2], null) != null }
        return (listOf(all) + each).filter { !coordinated || words(it) != same } + listOfNotNull(negated)
    }

    private fun parse(n: String) = n.replace(".", "").replace(',', '.').toDouble()

    /** German style, same number of decimals as [like]: 5.812,50 */
    private fun format(v: Double, like: String): String {
        val decimals = like.substringAfter(',', "").length
        val scaled = (abs(v) * Math.pow(10.0, decimals.toDouble())).roundToLong()
        val whole = (scaled / Math.pow(10.0, decimals.toDouble()).toLong()).toString()
        val grouped = if (like.contains('.') || whole.length > 4) whole.reversed().chunked(3).joinToString(".").reversed() else whole
        if (decimals == 0) return grouped
        val frac = (scaled % Math.pow(10.0, decimals.toDouble()).toLong()).toString().padStart(decimals, '0')
        return "$grouped,$frac"
    }

    /** Two numbers in one answer swap places: "60 % … 67 %" → "67 % … 60 %". */
    private fun swapNumbers(s: String): List<String> {
        val ns = numberRe.findAll(s).toList()
        if (ns.size < 2) return emptyList()
        val (a, b) = ns[0] to ns[1]
        if (a.value == b.value) return emptyList()
        return listOf(s.substring(0, a.range.first) + b.value + s.substring(a.range.last + 1, b.range.first) + a.value + s.substring(b.range.last + 1))
    }

    /**
     * Each number changed to a believable neighbour: other numbers with the same unit from the deck
     * first (so 70 % may become 67 %), then nearby values (6.450 → 5.812,50 style shifts).
     */
    private fun changeNumbers(s: String, deck: List<Card>): List<String> {
        val out = mutableListOf<String>()
        for (m in numberRe.findAll(s)) {
            val v = parse(m.value)
            val unit = unitAfter(s, m.range.last + 1)
            val fromDeck = if (unit.isEmpty()) emptyList() else deck.asSequence()
                .flatMap { c -> numberRe.findAll(c.answer).filter { unitAfter(c.answer, it.range.last + 1) == unit }.map { it.value } }
                .filter { val x = parse(it); x != v && x / v in 0.4..2.5 }.distinct().toList().shuffled()
            val near = when {
                v >= 100 -> listOf(0.8, 0.9, 1.1, 1.25).map { f -> roundLike(v * f, v) }
                v == v.toLong().toDouble() && v < 100 -> listOf(v - 2, v - 1, v + 1, v + 2, v * 2, v / 2).filter { it > 0 && it == it.toLong().toDouble() }
                else -> listOf(v * 2, v + 0.25, v + 0.5, v - 0.25).filter { it > 0 }
            }.filter { it != v && (unit != "%" || it <= 100) }.shuffled().map { format(it, m.value) }
            for (n in (fromDeck.take(2) + near).distinct().take(3))
                out += s.substring(0, m.range.first) + n + s.substring(m.range.last + 1)
        }
        return out.shuffled()
    }

    /** Round a changed amount the way prices look: 7.095 → 7.100, 5.160 → 5.150. */
    private fun roundLike(x: Double, original: Double): Double {
        val step = when { original >= 10_000 -> 500.0; original >= 1_000 -> 50.0; else -> 5.0 }
        return (x / step).roundToLong() * step
    }

    private fun unitAfter(s: String, from: Int): String =
        Regex("^\\s*(%|\\p{L}+)").find(s.substring(from))?.groupValues?.get(1)?.lowercase()?.let { if (it == "prozent") "%" else it } ?: ""

    /** "zwei Wochen" → "drei Wochen", "zwölf Monaten" → "zehn Monaten". */
    private fun changeNumberWords(s: String, lang: String): List<String> {
        val words = numberWords[lang] ?: return emptyList()
        val out = mutableListOf<String>()
        for (m in wordRe.findAll(s)) {
            val i = words.indexOf(m.value.lowercase())
            if (i < 1) continue // skip "ein": it is mostly an article
            for (j in listOf(i - 1, i + 1, i + 2, i - 2).filter { it in 1 until words.size }.shuffled().take(2))
                out += s.substring(0, m.range.first) + matchCase(m.value, words[j]) + s.substring(m.range.last + 1)
        }
        return out
    }
}
