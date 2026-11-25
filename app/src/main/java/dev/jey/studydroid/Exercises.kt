package dev.jey.studydroid

/**
 * Tap and speak exercises built from ordinary cards. No AI: every exercise has one
 * checkable solution taken from the card.
 */
sealed interface Exercise {
    val card: Card

    data class Gap(override val card: Card, val before: String, val word: String, val after: String, val options: List<String>) : Exercise
    data class Choose(override val card: Card, val correct: String, val options: List<String>) : Exercise
    data class Terms(override val card: Card, val right: Set<String>, val options: List<String>) : Exercise
    data class Order(override val card: Card, val words: List<String>, val tiles: List<String>) : Exercise
    data class Speak(override val card: Card) : Exercise
    /** Assign each question (left) to its answer (right). [pairs] maps question to answer. */
    data class Match(override val card: Card, val pairs: Map<String, String>, val left: List<String>, val right: List<String>) : Exercise
}

object Exercises {
    /** ä→ae etc. so "Integritaet" from speech still matches "Integrität". */
    fun fold(s: String): String =
        DeckParser.plain(
            s.replace("ä", "ae").replace("Ä", "ae").replace("ö", "oe").replace("Ö", "oe")
                .replace("ü", "ue").replace("Ü", "ue").replace("ß", "ss"),
        ).replace(Regex("[^\\p{L}\\p{N} ]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun synonyms(card: Card) = card.keys.flatten().map(::fold).toSet()

    /** Own distractors and misconceptions first, then key terms of other cards. */
    private fun distractors(card: Card, deck: List<Card>, exclude: Set<String>): List<String> {
        val own = (card.distractors + card.wrong.map { it[0] }).shuffled()
        val others = deck.filter { it.id != card.id }.shuffled().map { it.keys[0][0] }
        val seen = exclude.toMutableSet()
        return (own + others).filter { val f = fold(it); f.isNotEmpty() && seen.add(f) }
    }

    /** A key term that appears in the answer, so it can be blanked out. */
    private fun findGap(card: Card): Triple<String, String, String>? {
        Regex("^(.*)\\{(.+?)\\}(.*)$").find(card.gap)?.let { m ->
            return Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        }
        for (group in card.keys.shuffled()) for (syn in group) {
            val re = Regex("(^|[^\\p{L}])(${Regex.escape(syn)}[\\p{L}-]*)", RegexOption.IGNORE_CASE)
            val m = re.find(card.answer) ?: continue
            val g = m.groups[2]!!
            return Triple(card.answer.substring(0, g.range.first), g.value, card.answer.substring(g.range.last + 1))
        }
        return null
    }

    private fun gap(card: Card, deck: List<Card>): Exercise? {
        val (before, word, after) = findGap(card) ?: return null
        val wrong = distractors(card, deck, synonyms(card) + fold(word)).take(3)
        if (wrong.size < 2) return null
        return Exercise.Gap(card, before, word, after, (wrong + word).shuffled())
    }

    private fun choose(card: Card, deck: List<Card>): Exercise? {
        val others = deck.filter { it.id != card.id && it.answer != card.answer }.shuffled().take(3)
        if (others.size < 2) return null
        return Exercise.Choose(card, card.answer, (others.map { it.answer } + card.answer).shuffled())
    }

    private fun terms(card: Card, deck: List<Card>): Exercise? {
        val right = card.keys.take(4).map { it[0] }
        val wrong = distractors(card, deck, synonyms(card)).take(maxOf(2, 6 - right.size))
        if (wrong.size < 2) return null
        return Exercise.Terms(card, right.toSet(), (right + wrong).shuffled())
    }

    private fun order(card: Card): Exercise? {
        val words = card.answer.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size !in 3..12) return null
        var tiles = words.shuffled()
        if (tiles == words) tiles = words.reversed()
        return Exercise.Order(card, words, tiles)
    }

    private fun match(card: Card, deck: List<Card>): Exercise? {
        val others = deck.filter { it.id != card.id }.distinctBy { it.answer }.filter { it.answer != card.answer }.shuffled().take(3)
        if (others.size < 2) return null
        val cards = others + card
        val pairs = cards.associate { it.question to it.answer }
        if (pairs.size != cards.size) return null
        return Exercise.Match(card, pairs, pairs.keys.shuffled(), pairs.values.shuffled())
    }

    /** Easy exercises for new cards, harder ones once a card has climbed a few boxes. */
    fun make(card: Card, deck: List<Card>, box: Int, canSpeak: Boolean): Exercise {
        val tiers: List<List<() -> Exercise?>> = listOf(
            listOf({ choose(card, deck) }, { gap(card, deck) }),
            listOf({ gap(card, deck) }, { terms(card, deck) }, { choose(card, deck) }, { match(card, deck) }),
            listOf({ terms(card, deck) }, { gap(card, deck) }, { order(card) }, { match(card, deck) }),
            listOf({ order(card) }, { terms(card, deck) }) + if (canSpeak) listOf({ Exercise.Speak(card) }) else emptyList(),
        )
        for (make in tiers[box.coerceIn(0, tiers.size - 1)].shuffled()) make()?.let { return it }
        return choose(card, deck) ?: Exercise.Speak(card)
    }

    /** Speech/typing check: every key group needs one synonym somewhere in what was said. */
    fun checkKeys(card: Card, text: String): List<Boolean> {
        val said = " " + fold(text) + " "
        return card.keys.map { g -> g.any { said.contains(" " + fold(it)) } }
    }
}
