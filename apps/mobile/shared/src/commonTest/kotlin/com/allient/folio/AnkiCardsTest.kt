package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AnkiCardsTest {
    private val basic = AnkiModel(listOf("Front", "Back"), listOf("{{Front}}" to "{{FrontSide}}<hr id=answer>{{Back}}", "{{Back}}" to "{{FrontSide}}<hr id=answer>{{Front}}"))
    private val clozes = AnkiModel(listOf("Text", "Extra"), listOf("{{cloze:Text}}" to "{{cloze:Text}}<br>{{Extra}}"), cloze = true)

    @Test
    fun aBasicNoteMakesAQuestionAndAnAnswer() {
        val values = listOf("What does the <b>AV node</b> do?", "Delays the impulse&nbsp;<i>0.1&nbsp;s</i>")
        val (question, answer) = AnkiCards.card(basic, values, 0)!!
        assertEquals("What does the AV node do?", question.text)
        assertEquals("Delays the impulse 0.1 s", answer.text)
        assertEquals("Delays the impulse 0.1 s", AnkiCards.card(basic, values, 1)!!.first.text, "the reversed card")
    }

    @Test
    fun anEmptyQuestionMakesNoCard() {
        assertNull(AnkiCards.card(basic, listOf(" <br> ", "x"), 0))
        assertNull(AnkiCards.card(basic, listOf("a", "b"), 5))
        assertNull(AnkiCards.card(clozes, listOf("{{c1::a}}", ""), 1), "there is no second cloze")
    }

    @Test
    fun theQuestionIsNotRepeatedInTheAnswer() {
        val model = AnkiModel(listOf("F", "B"), listOf("{{F}}" to "{{F}}<br>{{B}}"))
        assertEquals("answer", AnkiCards.card(model, listOf("question", "answer"), 0)!!.second.text)
    }

    @Test
    fun aClozeHidesOnePartAndAnswersIt() {
        val values = listOf("{{c1::Digoxin}} blocks the {{c2::Na/K pump::which pump}} and raises {{c1::calcium}}", "Toxic at low K")
        val (question, answer) = AnkiCards.card(clozes, values, 0)!!
        assertEquals("[…] blocks the Na/K pump and raises […]", question.text)
        assertEquals("Digoxin\ncalcium\nToxic at low K", answer.text)
        assertEquals("Digoxin blocks the [which pump] and raises calcium", AnkiCards.card(clozes, values, 1)!!.first.text)
    }

    @Test
    fun nestedClozesAreRead() {
        assertEquals("[…] end", AnkiCards.cloze("{{c1::outer {{c2::inner}} part}} end", 1, false))
        assertEquals("outer inner part", AnkiCards.cloze("{{c1::outer {{c2::inner}} part}} end", 1, true))
        assertEquals("outer […] part end", AnkiCards.cloze("{{c1::outer {{c2::inner}} part}} end", 2, false))
        assertEquals("broken", AnkiCards.cloze("{{c1::broken", 1, true), "an unfinished cloze never fails")
    }

    @Test
    fun conditionalPartsFollowTheFields() {
        val model = AnkiModel(listOf("Q", "Hint", "A"), listOf("{{Q}}{{#Hint}} ({{Hint}}{{#A}}, {{A}}{{/A}}){{/Hint}}{{^Hint}} no hint{{/Hint}}" to "{{A}}"))
        assertEquals("q (h, a)", AnkiCards.card(model, listOf("q", "h", "a"), 0)!!.first.text)
        assertEquals("q no hint", AnkiCards.card(model, listOf("q", "<br>", "a"), 0)!!.first.text)
    }

    @Test
    fun htmlBecomesPlainLinesAndPictures() {
        val side = AnkiCards.side("<style>.a{color:red}</style><div>One &amp; two</div><div><br></div><p>x &lt; 3</p><img class=\"b\" src=\"heart 1.png\"><img src='b.jpg'/><img src=c.gif>[sound:a.mp3]<img src=\"https://x.org/t.png\">")
        assertEquals("One & two\nx < 3", side.text)
        assertEquals(listOf("heart 1.png", "b.jpg", "c.gif"), side.pictures)
        assertEquals("E = mc^2", AnkiCards.side("\\(E = mc^2\\)").text)
        assertEquals("a < b and c > d", AnkiCards.side("a < b and c > d").text)
    }

    @Test
    fun aScheduleIsCarriedOver() {
        assertNull(AnkiCards.review(0, 0, 12, 0, 0, 0, 0, 19000, 20000), "a new card")
        assertEquals(SpacedRepetition.Review(20040, 30, 2300, 6, 1), AnkiCards.review(2, 2, 1040, 30, 2300, 6, 1, 19000, 20000))
        assertEquals(20000, AnkiCards.review(1, 1, 20000L * 86_400 + 60, 0, 0, 1, 0, 19000, 20000)!!.due)
        assertEquals(1300, AnkiCards.review(2, 2, 5, 3, 1000, 2, 0, 19000, 20000)!!.ease)
    }

    @Test
    fun protocolBuffersAreReadAndDamageIsRefused() {
        // 1: "ab", 5: varint 300, 2: "c"
        val bytes = byteArrayOf(0x0a, 2, 97, 98, 0x28, 0xAC.toByte(), 2, 0x12, 1, 99)
        val texts = HashMap<Int, String>(); val numbers = HashMap<Int, Long>()
        ProtoFields(bytes).read(number = { f, v -> numbers[f] = v }, part = { f, v -> texts[f] = v.decodeToString() })
        assertEquals(mapOf(1 to "ab", 2 to "c"), texts); assertEquals(mapOf(5 to 300L), numbers)
        assertFailsWith<IllegalArgumentException> { ProtoFields(byteArrayOf(0x0a, 90, 1)).read() }
    }
}
