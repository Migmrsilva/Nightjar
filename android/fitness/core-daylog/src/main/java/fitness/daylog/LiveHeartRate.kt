package fitness.daylog

import kotlinx.coroutines.flow.StateFlow

/**
 * The strap's live heart rate, for screens used while training. Like [RecoverySource] it is the only door to
 * the strap app's live data: the gym depends on this interface, the app supplies the strap-backed one.
 *
 * Live heart rate costs strap battery, so it streams only while someone holds it: call [acquire] when a screen
 * that shows it appears and [release] when it goes. The strap app counts holders, so its own live screens and
 * these share one stream.
 */
interface LiveHeartRate {
    /** Smoothed beats per minute, or null when no strap is streaming. */
    val bpm: StateFlow<Int?>

    /** The user's maximum heart rate from the strap app's profile, for zones. */
    val maxHr: Int

    /** The heart-rate zone 1 to 5 for [bpm] in the strap app's zone model, 0 below zone 1. */
    fun zone(bpm: Int): Int

    fun acquire()

    fun release()
}
