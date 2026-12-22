package fitness.gym.logic

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageSamplingTest {
    @Test
    fun `a list thumbnail halves a 400 px picture`() {
        // 64 x 48 dp at a 2.6 density is about 166 x 125 px.
        assertEquals(2, ImageSampling.sampleSize(400, 267, 166, 125))
    }

    @Test
    fun `never shrinks below the slot`() {
        assertEquals(1, ImageSampling.sampleSize(400, 267, 300, 100))
        assertEquals(1, ImageSampling.sampleSize(400, 267, 100, 200))
        assertEquals(4, ImageSampling.sampleSize(400, 267, 100, 60))
    }

    @Test
    fun `a picture smaller than its slot is decoded whole`() {
        assertEquals(1, ImageSampling.sampleSize(267, 400, 1000, 1000))
    }

    @Test
    fun `unknown sizes decode whole`() {
        assertEquals(1, ImageSampling.sampleSize(0, 267, 100, 100))
        assertEquals(1, ImageSampling.sampleSize(400, 267, 0, 0))
    }
}
