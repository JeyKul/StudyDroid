package dev.jey.studydroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicTest {
    private val deck = DeckParser.parse("wipo.md", javaClass.getResource("/wipo.md")!!.readText())

    @Test fun parsesDeckWithoutFrontMatter() {
        assertEquals(emptyList<String>(), deck.problems)
        assertEquals(33, deck.cards.size)
    }

    @Test fun topicIsIdWithoutNumber() {
        assertEquals("sv-kranken", Exercises.topic("sv-kranken-003"))
        assertEquals("net-dns", Exercises.topic("net-dns-001"))
    }

    @Test fun sameTopicRanksHigherThanOtherTopic() {
        val kranken = deck.cards.filter { it.id.startsWith("sv-kranken") }
        val geschichte = deck.cards.first { it.id.startsWith("sv-geschichte") }
        assertTrue(Exercises.relatedness(kranken[0], kranken[1]) > Exercises.relatedness(kranken[0], geschichte))
    }

    @Test fun numberGapGetsNumberOptions() {
        val card = deck.cards.first { it.id == "sv-kranken-002" } // 6.450 Euro
        repeat(30) {
            val ex = Exercises.make(card, deck.cards, 0, false)
            if (ex is Exercise.Gap) ex.options.forEach { o -> assertTrue("$o should be a number", o.any(Char::isDigit)) }
        }
    }

    @Test fun choiceNeverUsesOtherCardsAnswers() {
        val answers = deck.cards.map { it.answer }.toSet()
        for (card in deck.cards) repeat(10) {
            val ex = Exercises.make(card, deck.cards, 0, false)
            if (ex is Exercise.Choose) ex.options.filter { it != card.answer }.forEach { o ->
                assertTrue("\"$o\" is another card's answer", o !in answers)
            }
        }
    }

    @Test fun variantsChangeOneDetail() {
        val v = Variants.of("Ohne Kinder beträgt es 60 %, mit Kindern 67 % des vorherigen Nettoeinkommens.", "de", deck.cards)
        assertTrue(v.contains("Ohne Kinder beträgt es 67 %, mit Kindern 60 % des vorherigen Nettoeinkommens."))
        assertTrue(v.contains("Ohne Kinder beträgt es 60 %, mit Kindern 67 % des vorherigen Bruttoeinkommens."))
        assertTrue(Variants.of("Immer weniger Beitragszahler für immer mehr Rentenbezieher.", "de")
            .contains("Immer mehr Beitragszahler für immer weniger Rentenbezieher."))
    }

    @Test fun reorderedPairIsNotAVariant() {
        assertEquals(emptyList<String>(), Variants.of("Die gesetzlichen und privaten Krankenkassen.", "de"))
    }

    @Test fun cardWithoutDetailGetsNoChoice() {
        val card = deck.cards.first { it.id == "sv-arbeit-001" } // Bundesagentur in Nürnberg
        repeat(30) { assertTrue(Exercises.make(card, deck.cards, 0, false) !is Exercise.Choose) }
    }

    @Test fun answerWrappedOntoTwoLinesIsJoined() {
        val d = DeckParser.parse("x.md", "## Frage?\nid: x-1\nanswer: Erste Hälfte\nzweite Hälfte.\nkeys:\n- Hälfte\n")
        assertEquals(emptyList<String>(), d.problems)
        assertEquals("Erste Hälfte zweite Hälfte.", d.cards.single().answer)
    }
}
