package fitness.gym.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickTargetTest {

    @Test
    fun `every target survives the trip through a route argument`() {
        listOf(PickTarget.Routine(12), PickTarget.AddToSession(3), PickTarget.Swap(40)).forEach {
            assertEquals(it, PickTarget.decode(it.encode()))
        }
    }

    @Test
    fun `no argument or a malformed one means browsing, not picking`() {
        assertNull(PickTarget.decode(null))
        assertNull(PickTarget.decode(""))
        assertNull(PickTarget.decode("routine"))
        assertNull(PickTarget.decode("routine:x"))
        assertNull(PickTarget.decode("other:4"))
    }
}
