package fitness.food.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SearchAndDaysTest {
    private val eps = 1e-9

    // --- Search ---

    private val foods = listOf(
        SearchItem(1, "Kipfilet, gebakken", null),
        SearchItem(2, "Rice, white, cooked", null),
        SearchItem(3, "Crème fraîche", "Isigny"),
        SearchItem(4, "Skyr naturel", "Arla"),
        SearchItem(5, "Brown rice, cooked", null),
        SearchItem(6, "Rice cakes", "Tesco"),
        SearchItem(7, "Licorice", null),
    )

    private fun search(q: String, uses: Map<Long, Int> = emptyMap()) = FoodSearch.rank(foods, q, uses).map { it.id }

    @Test
    fun normalizeDropsCaseAccentsAndPunctuation() {
        assertEquals("creme fraiche", FoodSearch.normalize("Crème  Fraîche!"))
        assertEquals("kipfilet gebakken", FoodSearch.normalize("Kipfilet, gebakken"))
    }

    @Test
    fun everyWordMustMatchNameOrBrand() {
        assertEquals(listOf(1L), search("kip gebak"))
        assertEquals(listOf(3L), search("creme isigny"))
        assertEquals(listOf(4L), search("arla"))
        assertTrue(search("rice chicken").isEmpty())
    }

    @Test
    fun namesStartingWithTheQueryComeFirst() {
        // "Rice, white, cooked" and "Rice cakes" start with it, the cooked one first; "Brown rice" has a word
        // starting with it; "Licorice" only contains it.
        assertEquals(listOf(2L, 6L, 5L, 7L), search("rice"))
    }

    @Test
    fun loggedFoodsComeFirst() {
        assertEquals(listOf(5L, 2L, 6L, 7L), search("rice", mapOf(5L to 1)))
        assertEquals(listOf(2L, 5L, 6L, 7L), search("rice", mapOf(5L to 1, 2L to 4)))
    }

    private val everyday = listOf(
        SearchItem(11, "Eggplant, raw", null),
        SearchItem(12, "Egg, whole, raw, fresh", null),
        SearchItem(13, "Rice, white, long-grain, regular, raw, enriched", null),
        SearchItem(14, "Rice, white, long-grain, regular, enriched, cooked", null),
        SearchItem(15, "Oats", null),
        SearchItem(16, "Cereals, oats, regular and quick, not fortified, dry", null),
        SearchItem(17, "Cereals, oats, regular and quick, not fortified, cooked with water, without salt", null),
        SearchItem(18, "Bananas, raw", null),
    )

    private fun searchEveryday(q: String) = FoodSearch.rank(everyday, q).map { it.id }

    @Test
    fun aWholeFirstWordBeatsAPrefix() {
        assertEquals(listOf(12L, 11L), searchEveryday("egg"))
    }

    @Test
    fun theCookedFormComesBeforeTheDryOne() {
        assertEquals(listOf(14L, 13L), searchEveryday("rice white"))
        assertEquals(listOf(15L, 17L, 16L), searchEveryday("oats"))
        assertEquals(listOf(17L, 16L), searchEveryday("cereals oats"))
    }

    @Test
    fun typingTheFormKeepsItsOrderPlain() {
        // A form in the query ("raw", "dry", "cooked") is what is wanted, so form gives no head start.
        assertEquals(listOf(13L), searchEveryday("rice raw"))
        assertEquals(listOf(16L), searchEveryday("oats dry"))
        assertEquals(listOf(17L), searchEveryday("oats cooked"))
    }

    @Test
    fun aPluralFindsTheSingular() {
        assertEquals(listOf(12L), searchEveryday("eggs whole"))
        assertEquals(listOf(18L), searchEveryday("banana"))
        assertEquals(listOf(18L), searchEveryday("bananas"))
    }

    @Test
    fun preparedSearchMatchesTheListSearch() {
        val prepared = FoodSearch.prepare(everyday)
        for (q in listOf("egg", "rice", "oats", "eggs", "raw")) {
            assertEquals(q, FoodSearch.rank(everyday, q), FoodSearch.rank(prepared, q))
        }
    }

    @Test
    fun blankQueryFindsNothing() {
        assertTrue(search("  ").isEmpty())
    }

    // --- Day totals and meal times ---

    private val zone = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 12, 2)

    private fun at(date: LocalDate, h: Int, m: Int) = date.atTime(h, m).atZone(zone)

    private fun ms(t: ZonedDateTime) = t.toInstant().toEpochMilli()

    @Test
    fun eatenAtIsNowForToday() {
        val now = at(day, 13, 5)
        assertEquals(now, FoodDays.eatenAt(day, MealSlot.BREAKFAST, now))
    }

    @Test
    fun lateSnackOnYesterdaysPageIsNow() {
        val now = at(day.plusDays(1), 0, 40)
        assertEquals(now, FoodDays.eatenAt(day, MealSlot.SNACKS, now))
        // After 04:00 the previous day's page means the slot's usual time.
        val morning = at(day.plusDays(1), 9, 0)
        assertEquals(at(day, 19, 0), FoodDays.eatenAt(day, MealSlot.DINNER, morning))
    }

    @Test
    fun otherDaysUseTheSlotTime() {
        val now = at(day, 10, 0)
        assertEquals(at(day.minusDays(3), 12, 30), FoodDays.eatenAt(day.minusDays(3), MealSlot.LUNCH, now))
    }

    @Test
    fun summarizeAddsTheDayAndFindsTheLastMeal() {
        val items = listOf(
            EatenItem(Macros(372.0, 13.5, 58.7, 7.0), 60.0, ms(at(day, 8, 0))),
            EatenItem(Macros(165.0, 31.0, 0.0, 3.6), 150.0, ms(at(day, 19, 45))),
            EatenItem(Macros(63.0, 11.0, 4.0, 0.2), 250.0, ms(at(day, 15, 0)), isEstimate = true),
        )
        val food = FoodDays.summarize(day, items, zone)!!
        assertEquals(223.2 + 247.5 + 157.5, food.kcal, eps)
        assertEquals(8.1 + 46.5 + 27.5, food.proteinG, eps)
        assertEquals(35.22 + 0.0 + 10.0, food.carbsG, eps)
        assertEquals(4.2 + 5.4 + 0.5, food.fatG, eps)
        assertEquals(3, food.entries)
        assertEquals(19 * 60 + 45, food.lastMealMinutes)
        assertTrue(food.hasEstimate)
    }

    @Test
    fun lateSnackCountsPastMidnight() {
        val items = listOf(EatenItem(Macros(100.0, 5.0, 10.0, 2.0), 100.0, ms(at(day.plusDays(1), 0, 30))))
        assertEquals(24 * 60 + 30, FoodDays.summarize(day, items, zone)!!.lastMealMinutes)
    }

    @Test
    fun nothingLoggedIsNoDay() {
        assertNull(FoodDays.summarize(day, emptyList(), zone))
    }

    @Test
    fun dstDayUsesClockTime() {
        // 29 March 2026: clocks go forward at 02:00 in Berlin; 20:00 is still 20:00, though 19 hours after midnight.
        val dst = LocalDate.of(2026, 3, 29)
        val items = listOf(EatenItem(Macros.ZERO, 100.0, ms(dst.atTime(LocalTime.of(20, 0)).atZone(zone))))
        assertEquals(20 * 60, FoodDays.summarize(dst, items, zone)!!.lastMealMinutes)
    }
}
