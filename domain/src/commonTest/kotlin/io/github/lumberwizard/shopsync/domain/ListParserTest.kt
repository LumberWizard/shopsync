package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.ListParser.Entry
import kotlin.test.Test
import kotlin.test.assertEquals

class ListParserTest {
    private fun names(text: String, known: Set<String> = emptySet()) =
        ListParser.parse(text) { NameKey.of(it) in known.map(NameKey::of) }.map { it.name }

    @Test fun splitsOnLinesCommasAndAnd() {
        assertEquals(listOf("milk", "bread", "eggs", "butter"), names("milk, bread and eggs\nbutter"))
    }

    @Test fun splitsHebrewAnd() {
        assertEquals(listOf("חלב", "לחם", "ביצים"), names("חלב, לחם וביצים"))
        assertEquals(listOf("חלב", "לחם"), names("חלב ו לחם"))
    }

    @Test fun keepsWordsThatStartWithVav() {
        assertEquals(listOf("קרם וניל", "מים"), names("קרם וניל ומים"))
        assertEquals(listOf("ופלים"), names("ופלים"))
    }

    @Test fun aKnownItemIsNotSplit() {
        assertEquals(listOf("שמן ורוטב"), names("שמן ורוטב", known = setOf("שמן ורוטב")))
    }

    @Test fun readsQuantities() {
        assertEquals(
            listOf(
                Entry("milk", 2.0),
                Entry("bread", 3.0),
                Entry("חלב", 2.0),
                Entry("בקבוקי מים", 3.0),
                Entry("cheese", 0.5),
                Entry("apples", 4.0),
                Entry("rolls", 6.0),
            ),
            ListParser.parse(
                """
                2 milk
                bread x3
                חלב x2
                3 בקבוקי מים
                ½ cheese
                apples (4)
                6x rolls
                """.trimIndent(),
            ),
        )
    }

    @Test fun numbersThatArePartOfTheName() {
        assertEquals(listOf(Entry("1% milk"), Entry("7up")), ListParser.parse("1% milk\n7up"))
    }

    @Test fun stripsListMarkersAndCheckboxes() {
        assertEquals(
            listOf("milk", "bread", "eggs", "tea", "jam", "honey"),
            names(
                """
                - milk
                • bread
                1. eggs
                2) tea
                [ ] jam
                ☐ honey
                """.trimIndent(),
            ),
        )
    }

    @Test fun numberedMarkerIsNotAQuantityButADecimalIs() {
        assertEquals(listOf(Entry("eggs"), Entry("kg flour", 1.5)), ListParser.parse("1. eggs\n1.5 kg flour"))
    }

    @Test fun mergesDuplicatesAddingQuantities() {
        assertEquals(listOf(Entry("Milk", 3.0), Entry("bread")), ListParser.parse("Milk x2, bread\nmilk x1, bread"))
        assertEquals(listOf(Entry("tea", 2.0)), ListParser.parse("tea\n2 tea"))
    }

    @Test fun mergesHebrewWithAndWithoutNiqqud() {
        assertEquals(listOf(Entry("חָלָב")), ListParser.parse("חָלָב\nחלב"))
    }

    @Test fun dropsEmptyAndPunctuationOnlyLines() {
        assertEquals(listOf("milk"), names(listOf("", "", "- ", "...", "123", "milk!").joinToString("\n")))
    }

    @Test fun longNamesAreCut() {
        assertEquals(80, names("a".repeat(200)).single().length)
    }
}
