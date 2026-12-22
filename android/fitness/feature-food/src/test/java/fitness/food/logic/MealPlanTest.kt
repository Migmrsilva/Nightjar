package fitness.food.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class MealPlanTest {
    // Wednesday 2 December 2026.
    private val today = LocalDate.of(2026, 12, 2)
    private val eps = 1e-9

    @Test
    fun weeksRunMondayToSunday() {
        assertEquals(LocalDate.of(2026, 11, 30), MealPlan.weekStart(today))
        assertEquals(LocalDate.of(2026, 11, 30), MealPlan.weekStart(LocalDate.of(2026, 11, 30)))
        assertEquals(LocalDate.of(2026, 11, 30), MealPlan.weekStart(LocalDate.of(2026, 12, 6)))
        val week = MealPlan.week(MealPlan.weekStart(today))
        assertEquals(7, week.size)
        assertEquals(DayOfWeek.MONDAY, week.first().dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, week.last().dayOfWeek)
    }

    @Test
    fun theCurrentWeekAndTheNextFourCanBePlanned() {
        assertEquals(LocalDate.of(2027, 1, 3), MealPlan.lastPlannable(today))
        assertEquals(LocalDate.of(2026, 12, 28), MealPlan.lastWeekStart(today))
        assertTrue("Monday of this week", MealPlan.canPlan(LocalDate.of(2026, 11, 30), today))
        assertTrue(MealPlan.canPlan(LocalDate.of(2027, 1, 3), today))
        assertFalse("last week is read-only", MealPlan.canPlan(LocalDate.of(2026, 11, 29), today))
        assertFalse("five weeks ahead", MealPlan.canPlan(LocalDate.of(2027, 1, 4), today))
    }

    @Test
    fun copiesGoOnlyToTodayAndLater() {
        assertFalse(MealPlan.canCopyTo(LocalDate.of(2026, 12, 1), today))
        assertTrue(MealPlan.canCopyTo(today, today))
        assertTrue(MealPlan.canCopyTo(LocalDate.of(2027, 1, 3), today))
        assertFalse(MealPlan.canCopyTo(LocalDate.of(2027, 1, 4), today))
    }

    @Test
    fun anEatenItemWhoseEntryWasDeletedIsPlannedAgain() {
        assertEquals(PlanState.EATEN, MealPlan.shownState(PlanState.EATEN, logged = true))
        assertEquals(PlanState.PLANNED, MealPlan.shownState(PlanState.EATEN, logged = false))
        assertEquals(PlanState.SKIPPED, MealPlan.shownState(PlanState.SKIPPED, logged = false))
        assertEquals(PlanState.PLANNED, MealPlan.shownState(PlanState.PLANNED, logged = false))
        assertEquals(PlanState.PLANNED, PlanState.fromKey("something else"))
    }

    @Test
    fun portionsLeftCountWhatHasNoSlot() {
        assertEquals(6.0, MealPlan.portionsLeft(6, 225.0, 0.0), eps)
        assertEquals(3.0, MealPlan.portionsLeft(6, 225.0, 675.0), eps)
        assertEquals(2.5, MealPlan.portionsLeft(6, 225.0, 787.5), eps)
        assertEquals("never below zero", 0.0, MealPlan.portionsLeft(2, 225.0, 900.0), eps)
        assertEquals(0.0, MealPlan.portionsLeft(2, 0.0, 0.0), eps)
    }

    @Test
    fun shopLineTicks() {
        val line = ShopLine(1, "Eggs", 300.0, false, "egg", 60.0, tickedGrams = null)
        assertFalse(line.ticked)
        assertNull(line.stillToBuy)
        assertEquals(5.0, line.unitCount!!, eps)
        assertTrue(line.copy(tickedGrams = 300.0).ticked)
        val grown = line.copy(tickedGrams = 180.0)
        assertFalse("the plan grew past the tick", grown.ticked)
        assertEquals(120.0, grown.stillToBuy!!, eps)
    }
}
