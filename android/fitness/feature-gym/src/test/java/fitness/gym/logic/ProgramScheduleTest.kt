package fitness.gym.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProgramScheduleTest {
    // 2026-11-04 is a Wednesday.
    private val start = LocalDate.of(2026, 11, 4)

    @Test
    fun `weeks start on Monday`() {
        assertEquals(LocalDate.of(2026, 11, 2), ProgramSchedule.weekStart(start))
        assertEquals(LocalDate.of(2026, 11, 2), ProgramSchedule.weekStart(LocalDate.of(2026, 11, 8)))
        assertEquals(LocalDate.of(2026, 11, 9), ProgramSchedule.weekStart(LocalDate.of(2026, 11, 9)))
    }

    @Test
    fun `the block week counts from the starting week and wraps`() {
        assertEquals(1, ProgramSchedule.blockWeek(start, start))
        assertEquals(1, ProgramSchedule.blockWeek(start, LocalDate.of(2026, 11, 8)))
        assertEquals(2, ProgramSchedule.blockWeek(start, LocalDate.of(2026, 11, 9)))
        assertEquals(6, ProgramSchedule.blockWeek(start, LocalDate.of(2026, 12, 7)))
        assertEquals(1, ProgramSchedule.blockWeek(start, LocalDate.of(2026, 12, 14)))
        assertEquals(5, ProgramSchedule.blockWeek(start, LocalDate.of(2026, 11, 30), blockWeeks = 5))
    }

    @Test
    fun `the last week of a block is lighter`() {
        assertFalse(ProgramSchedule.isLighterWeek(start, LocalDate.of(2026, 12, 6)))
        assertTrue(ProgramSchedule.isLighterWeek(start, LocalDate.of(2026, 12, 7)))
        assertTrue(ProgramSchedule.isLighterWeek(start, LocalDate.of(2026, 12, 13)))
        assertFalse(ProgramSchedule.isLighterWeek(start, LocalDate.of(2026, 12, 14)))
    }

    @Test
    fun `a lighter week taken by hand lasts through its last day`() {
        val until = LocalDate.of(2026, 11, 18)
        assertTrue(ProgramSchedule.isLighterWeek(start, LocalDate.of(2026, 11, 12), lighterUntil = until))
        assertTrue(ProgramSchedule.isLighterWeek(start, until, lighterUntil = until))
        assertFalse(ProgramSchedule.isLighterWeek(start, until.plusDays(1), lighterUntil = until))
    }

    @Test
    fun `next is the first core routine not done this week, then the optional one`() {
        val core = listOf(1L, 2L, 3L)
        val optional = listOf(4L)
        assertEquals(ProgramSchedule.Next(1, false), ProgramSchedule.next(core, optional, emptySet()))
        assertEquals(ProgramSchedule.Next(2, false), ProgramSchedule.next(core, optional, setOf(1L, 3L)))
        assertEquals(ProgramSchedule.Next(4, true), ProgramSchedule.next(core, optional, setOf(1L, 2L, 3L)))
        assertNull(ProgramSchedule.next(core, optional, setOf(1L, 2L, 3L, 4L)))
        assertNull(ProgramSchedule.next(core, emptyList(), core))
    }
}
