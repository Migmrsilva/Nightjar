package fitness.gym.ui

import fitness.gym.library.Equipment
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgramDraftTest {
    @Test
    fun draftsGetOwnedEquipmentInOrderPlusBodyweight() {
        assertEquals(
            listOf("barbell", "dumbbell", "cable", "bodyweight"),
            draftEquipment(setOf(Equipment.CABLE, Equipment.BARBELL, Equipment.DUMBBELL, Equipment.BODY_ONLY, Equipment.OTHER)),
        )
        assertEquals(listOf("bodyweight"), draftEquipment(emptySet()))
    }
}
