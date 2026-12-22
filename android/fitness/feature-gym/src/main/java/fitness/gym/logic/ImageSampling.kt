package fitness.gym.logic

/** How much to shrink a picture while decoding it, for a slot of a given size. Pure Kotlin. */
object ImageSampling {
    /**
     * The largest power of two that keeps the decoded picture at least [reqWidth] × [reqHeight], so it
     * never looks soft in its slot. 1 when either size is unknown or the picture is already small.
     */
    fun sampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
        var sample = 1
        while (srcWidth / (sample * 2) >= reqWidth && srcHeight / (sample * 2) >= reqHeight) sample *= 2
        return sample
    }
}
