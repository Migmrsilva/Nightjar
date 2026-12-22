package fitness.ai.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelStoreTest {

    @Test
    fun `the file check is a plain SHA-256 in lowercase hex`() {
        val file = File.createTempFile("model", ".bin").apply { writeText("abc"); deleteOnExit() }
        val shares = mutableListOf<Float>()
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ModelStore.sha256(file) { shares += it },
        )
        assertEquals(1f, shares.last(), 0f)
    }

    @Test
    fun `the download is pinned to one revision and its expected hash`() {
        assertTrue(GemmaModel.URL.contains("/resolve/${GemmaModel.REVISION}/"))
        assertTrue(GemmaModel.URL.endsWith(GemmaModel.FILE_NAME))
        assertTrue(GemmaModel.URL.startsWith("https://"))
        assertTrue(Regex("[0-9a-f]{64}").matches(GemmaModel.SHA256))
    }
}
