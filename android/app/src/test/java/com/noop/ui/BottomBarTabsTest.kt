package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bottom bar's tab set, and the one rule about it that nothing enforced (#2218).
 *
 * Promoting Coach to a tab was a four-part change, and the part that nearly shipped wrong was leaving
 * it in the More sheet as well, so one destination would have appeared in two places at once. That is
 * not a thing a reader spots: the two lists sit four hundred lines apart and neither mentions the
 * other. It is exactly a thing a test spots.
 *
 * Pure data, so this runs in the plain-JVM suite. There is no Compose-capable harness in this repo, so
 * nothing here can assert what the bar RENDERS; what it can assert is the rule the rendering depends on.
 */
class BottomBarTabsTest {

    private val barTabs = barLeadingTabs + barTrailingTabs

    /** The bar and the More sheet must be disjoint, which is the invariant the drawer's own note claims. */
    @Test
    fun noBarTabIsAlsoListedInTheMoreSheet() {
        val inDrawer = drawerGroups.flatMap { it.items }.toSet()
        val both = barTabs.map { it.dest }.filter { it in inDrawer }
        assertTrue("a bar tab must not also appear in the More sheet, found $both", both.isEmpty())
    }

    /**
     * FORK: the fork's bar is Today, Train, Meals, Sleep, then More, which the bar appends itself
     * (docs/FORK_CHANGES.md, FC-005; docs/DECISIONS.md, D-033). Upstream matches iOS: Today, Trends, Sleep, Coach.
     */
    @Test
    fun theBarCarriesTheForkFourTabs() {
        assertEquals(
            listOf(Destination.Today, Destination.FitnessTrain, Destination.FitnessMeals, Destination.Sleep),
            barTabs.map { it.dest },
        )
    }

    /** FORK: Trends and Coach left the bar, so the More page must still reach them (D-033). */
    @Test
    fun trendsAndCoachAreOnTheMorePage() {
        val inDrawer = drawerGroups.flatMap { it.items }
        assertTrue(Destination.Trends in inDrawer)
        assertTrue(Destination.Coach in inDrawer)
    }

    /** FORK: the Coach master switch hides the Coach row, as it hid the tab, and nothing else (D-033). */
    @Test
    fun coachSwitchHidesOnlyTheCoachRow() {
        drawerGroups.forEach { group ->
            assertEquals(group.items, moreItemsFor(group, coachEnabled = true))
            assertEquals(group.items.filterNot { it == Destination.Coach }, moreItemsFor(group, coachEnabled = false))
        }
    }

    /** A destination cannot occupy two slots; the More slot's selected state derives from this list. */
    @Test
    fun theBarHasNoDuplicateDestinations() {
        assertEquals(barTabs.map { it.dest }.distinct().size, barTabs.size)
    }

    /** Every tab carries a label, so no slot can render an empty word or an empty a11y description. */
    @Test
    fun everyTabHasALabelResource() {
        assertTrue(barTabs.all { it.labelRes != 0 })
    }
}
