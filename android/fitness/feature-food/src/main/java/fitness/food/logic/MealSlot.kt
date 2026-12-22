package fitness.food.logic

import java.time.LocalTime

/** The spec's meal slots, in the order of the day. [key] is the stored value. */
enum class MealSlot(val key: String, val typicalTime: LocalTime) {
    BREAKFAST("breakfast", LocalTime.of(8, 0)),
    LUNCH("lunch", LocalTime.of(12, 30)),
    DINNER("dinner", LocalTime.of(19, 0)),
    SNACKS("snacks", LocalTime.of(15, 30));

    companion object {
        fun fromKey(key: String?): MealSlot = entries.firstOrNull { it.key == key } ?: SNACKS

        /** The slot something logged at [time] most likely belongs to; the user can always move it. */
        fun forTime(time: LocalTime): MealSlot = when {
            time.isBefore(LocalTime.of(4, 0)) -> SNACKS
            time.isBefore(LocalTime.of(11, 0)) -> BREAKFAST
            time.isBefore(LocalTime.of(15, 0)) -> LUNCH
            time.isBefore(LocalTime.of(17, 0)) -> SNACKS
            time.isBefore(LocalTime.of(22, 0)) -> DINNER
            else -> SNACKS
        }
    }
}
