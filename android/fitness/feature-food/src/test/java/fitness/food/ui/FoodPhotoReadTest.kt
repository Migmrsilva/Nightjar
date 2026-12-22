package fitness.food.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import fitness.ai.image.AiImages
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The food photo flow's first step: the picture the camera or the picker hands back, made small for the AI.
 * Real decoding (Robolectric's native graphics), so a picture that cannot be read shows up as null here just as
 * it does on the phone. Lives in this module because it is the one with Robolectric; [AiImages] is core-ai's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoodPhotoReadTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun photo(width: Int, height: Int, name: String = "meal.jpg"): File {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(image).drawColor(Color.rgb(200, 120, 40))
        return folder.newFile(name).also { file ->
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        }
    }

    private fun read(file: File): ByteArray? = runBlocking { AiImages.jpeg(context, Uri.fromFile(file)) }

    private fun size(jpeg: ByteArray): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        return bounds.outWidth to bounds.outHeight
    }

    @Test
    fun `a phone photo is read and made small`() {
        val jpeg = checkNotNull(read(photo(3000, 2000))) { "the photo could not be opened" }
        assertEquals(1024 to 683, size(jpeg))
    }

    @Test
    fun `a small photo keeps its size`() {
        val jpeg = checkNotNull(read(photo(800, 600)))
        assertEquals(800 to 600, size(jpeg))
    }

    @Test
    fun `a photo taken sideways comes out upright`() {
        val file = photo(3000, 2000)
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val jpeg = checkNotNull(read(file))
        assertEquals(683 to 1024, size(jpeg))
    }

    @Test
    fun `a camera that saved nothing is unreadable, not a crash`() {
        assertNull(read(folder.newFile("empty.jpg")))
        assertNull(read(File(folder.root, "missing.jpg")))
    }

    @Test
    fun `a file that is not a picture is unreadable`() {
        val file = folder.newFile("notes.jpg").apply { writeText("not a picture") }
        assertNull(read(file))
    }
}
