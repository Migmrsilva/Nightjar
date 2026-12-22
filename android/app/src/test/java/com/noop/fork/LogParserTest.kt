package com.noop.fork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class LogParserTest {
    private fun drafts(text: String) = LogParser.parse(text).map { it.draft }

    @Test
    fun theHeadlineExample() {
        assertEquals(
            listOf(Draft.Drink(LogKind.COFFEE, 2, null), Draft.Session("Running", 30)),
            drafts("2 coffees and a 30 min run"),
        )
    }

    @Test
    fun drinksKeepTheAmountThatWasSaid() {
        assertEquals(listOf(Draft.Drink(LogKind.WATER, 1, 500.0)), drafts("500ml water"))
        assertEquals(listOf(Draft.Drink(LogKind.WATER, 1, 1500.0)), drafts("1.5 l of water"))
        assertEquals(listOf(Draft.Drink(LogKind.WATER, 1, 330.0)), drafts("33 cl"))
        assertEquals(listOf(Draft.Drink(LogKind.WATER, 3, 250.0)), drafts("three glasses of water"))
        assertEquals(listOf(Draft.Drink(LogKind.TEA, 1, null)), drafts("a tea"))
        assertEquals(listOf(Draft.Drink(LogKind.COFFEE, 1, 120.0)), drafts("120mg coffee"))
        assertEquals(listOf(Draft.Drink(LogKind.COFFEE, 2, null)), drafts("two flat whites"))
    }

    @Test
    fun sessionLengthsInEveryUsualForm() {
        for ((said, min) in listOf(
            "ran for 45 minutes" to 45, "1h run" to 60, "1h30 run" to 90, "1 h 15 min run" to 75, "1.5 hours running" to 90,
            "half an hour run" to 30, "run for an hour" to 60, "30-min run" to 30,
        )) assertEquals(said, listOf(Draft.Session("Running", min)), drafts(said))
        assertEquals(listOf(Draft.Session("Strength", null)), drafts("gym"))
        assertEquals(listOf(Draft.Session("Soccer", 90)), drafts("football 90 min"))
    }

    @Test
    fun aCatalogueSportWithoutARuleIsStillFound() {
        assertEquals(Draft.Session("Kayaking", 40), LogParser.parse("40 min kayaking", catalogue = listOf("Kayaking")).single().draft)
    }

    @Test
    fun supplementsKeepTheirDoseAndTheUsersOwnNamesWin() {
        assertEquals(listOf(Draft.Take("Magnesium", "400 mg")), drafts("400mg magnesium"))
        assertEquals(Draft.Take("Night mix", null), LogParser.parse("night mix", known = listOf("Night mix")).single().draft)
    }

    @Test
    fun timesAreTakenOutBeforeTheRestIsRead() {
        val run = LogParser.parse("30 min run at 7:15 am").single()
        assertEquals(Draft.Session("Running", 30), run.draft)
        assertEquals(SaidTime(7, 15, ambiguous = false), run.time)
        assertEquals(SaidTime(12, 0, ambiguous = false), LogParser.parse("coffee 12pm").single().time)
        assertEquals(SaidTime(0, 30, ambiguous = false), LogParser.parse("water 12:30am").single().time)
        assertEquals(SaidTime(8, 0, ambiguous = true), LogParser.parse("coffee at 8").single().time)
        assertNull(LogParser.parse("30 min run").single().time)
        assertNull(LogParser.parse("coffee at 29").single().time)
    }

    @Test
    fun anAmbiguousHourMeansTheLastOneThatPassed() {
        val eight = SaidTime(8, 0, ambiguous = true)
        assertEquals(LocalTime.of(8, 0), eight.resolve(LocalTime.of(11, 0)))
        assertEquals(LocalTime.of(20, 0), eight.resolve(LocalTime.of(22, 0)))
        assertEquals(LocalTime.of(8, 0), eight.resolve(LocalTime.of(6, 0)))
        assertEquals(LocalTime.of(12, 0), SaidTime(12, 0, ambiguous = true).resolve(LocalTime.of(13, 0)))
        assertEquals(LocalTime.of(20, 0), SaidTime(20, 0, ambiguous = false).resolve(LocalTime.of(9, 0)))
    }

    @Test
    fun foodGoesToMealsAndTheRestStaysAsTyped() {
        assertEquals(listOf(Draft.Meal("lunch")), drafts("lunch"))
        assertEquals(listOf(Draft.Note("felt great")), drafts("felt great"))
        assertEquals(listOf(Draft.Note("sunny and warm")), drafts("sunny and warm"))
        assertEquals(emptyList<Draft>(), drafts("  , and "))
    }
}
