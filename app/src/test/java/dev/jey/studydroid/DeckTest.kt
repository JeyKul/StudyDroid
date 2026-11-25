package dev.jey.studydroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeckTest {
    private val deck = DeckParser.parse("ap1-fisi.md", File("src/main/assets/decks/ap1-fisi.md").readText())

    @Test fun parsesBundledDeckWithoutProblems() {
        assertEquals(emptyList<String>(), deck.problems)
        assertEquals(12, deck.cards.size)
        assertEquals("de", deck.lang)
    }

    @Test fun reportsBrokenCardInsteadOfThrowing() {
        val d = DeckParser.parse("x.md", "## Frage?\nanswer: a\nkeys:\n- a\n\n## Gut?\nid: g\nanswer: b\nkeys:\n- b\n")
        assertEquals(1, d.cards.size)
        assertTrue(d.problems.single().contains("missing id"))
    }

    @Test fun everyCardYieldsAValidExerciseAtEveryBox() {
        repeat(20) {
            for (card in deck.cards) for (box in 0..5) {
                when (val ex = Exercises.make(card, deck.cards, box, canSpeak = true)) {
                    is Exercise.Gap -> { assertTrue(ex.word in ex.options); assertEquals(ex.options.size, ex.options.toSet().size) }
                    is Exercise.Choose -> assertTrue(ex.correct in ex.options)
                    is Exercise.Terms -> assertTrue(ex.options.containsAll(ex.right))
                    is Exercise.Order -> assertEquals(ex.words.sorted(), ex.tiles.sorted())
                    is Exercise.Speak -> {}
                    is Exercise.Match -> {
                        assertTrue(ex.pairs[card.question] == card.answer)
                        assertEquals(ex.left.toSet(), ex.pairs.keys)
                        assertEquals(ex.right.toSet(), ex.pairs.values.toSet())
                    }
                }
            }
        }
    }

    @Test fun gapDistractorsAreNeverSynonymsOfTheAnswer() {
        val card = deck.cards.first { it.id == "net-dns-001" }
        repeat(50) {
            val ex = Exercises.make(card, deck.cards, 0, false)
            if (ex is Exercise.Gap) {
                val syn = card.keys.flatten().map(Exercises::fold).toSet()
                ex.options.filter { it != ex.word }.forEach { assertTrue(it, Exercises.fold(it) !in syn) }
            }
        }
    }

    @Test fun spokenAnswerMatchesWithoutUmlauts() {
        val card = deck.cards.first { it.id == "sec-schutzziele-001" }
        assertEquals(listOf(true, true, true), Exercises.checkKeys(card, "vertraulichkeit, integritaet und verfuegbarkeit"))
        assertEquals(listOf(true, false, true), Exercises.checkKeys(card, "Vertraulichkeit und Verfügbarkeit"))
    }
}
