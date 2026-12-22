package fitness.food.barcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * The reader against barcodes drawn here from the published bit patterns (written out independently of the
 * reader's width tables), at awkward module widths, blurred, unevenly lit and noisy.
 */
class BarcodeReaderTest {
    private val lCodes = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
    private val gCodes = listOf("0100111", "0110011", "0011011", "0100001", "0011101", "0111001", "0000101", "0010001", "0001001", "0010111")
    private val rCodes = listOf("1110010", "1100110", "1101100", "1000010", "1011100", "1001110", "1010000", "1000100", "1001000", "1110100")
    private val ean13Parity = listOf("LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL")
    private val upcEParityNs0 = listOf("GGGLLL", "GGLGLL", "GGLLGL", "GGLLLG", "GLGGLL", "GLLGGL", "GLLLGG", "GLGLGL", "GLGLLG", "GLLGLG")

    private fun ean13Modules(code: String): String {
        val parity = ean13Parity[code[0] - '0']
        val left = (1..6).joinToString("") { i -> val d = code[i] - '0'; if (parity[i - 1] == 'L') lCodes[d] else gCodes[d] }
        val right = (7..12).joinToString("") { rCodes[code[it] - '0'] }
        return "101" + left + "01010" + right + "101"
    }

    private fun ean8Modules(code: String): String =
        "101" + (0..3).joinToString("") { lCodes[code[it] - '0'] } + "01010" + (4..7).joinToString("") { rCodes[code[it] - '0'] } + "101"

    private fun upcEModules(code: String): String {
        val ns0 = upcEParityNs0[code[7] - '0']
        val parity = if (code[0] == '0') ns0 else ns0.map { if (it == 'L') 'G' else 'L' }.joinToString("")
        return "101" + (1..6).joinToString("") { i -> val d = code[i] - '0'; if (parity[i - 1] == 'L') lCodes[d] else gCodes[d] } + "010101"
    }

    /**
     * Draws [modules] (1 is a bar) as one scan line: [quiet] white modules each side, [margin] pixels of
     * background either end, each pixel the share of it that is bar, then a box blur, lighting that changes
     * across the line, and noise.
     */
    private fun render(
        modules: String,
        moduleWidth: Double,
        quiet: Int = 10,
        margin: Int = 40,
        blur: Int = 1,
        noise: Int = 0,
        white: Int = 220,
        black: Int = 35,
        lightDrop: Int = 0,
        seed: Int = 1,
    ): IntArray {
        val all = "0".repeat(quiet) + modules + "0".repeat(quiet)
        val width = (all.length * moduleWidth).toInt() + 2 * margin
        val coverage = DoubleArray(width)
        for (x in 0 until width) {
            val a = (x - margin) / moduleWidth
            val b = (x + 1 - margin) / moduleWidth
            var m = floor(a).toInt()
            var covered = 0.0
            while (m < b) {
                val from = max(a, m.toDouble())
                val to = min(b, m + 1.0)
                if (m in all.indices && all[m] == '1') covered += to - from
                m++
            }
            coverage[x] = covered / (b - a)
        }
        val blurred = DoubleArray(width) { x ->
            var sum = 0.0
            var n = 0
            for (k in -blur..blur) {
                val i = x + k
                if (i in 0 until width) {
                    sum += coverage[i]
                    n++
                }
            }
            sum / n
        }
        val random = Random(seed)
        return IntArray(width) { x ->
            val light = white - lightDrop * x / width
            val v = light - (light - black) * blurred[x] + if (noise > 0) random.nextInt(-noise, noise + 1) else 0
            v.toInt().coerceIn(0, 255)
        }
    }

    private fun read(line: IntArray) = BarcodeReader.decodeLine(line)

    @Test
    fun checkDigits() {
        assertEquals(1, Gtin.checkDigit("400638133393"))
        assertTrue(Gtin.isValid("4006381333931"))
        assertTrue(Gtin.isValid("96385074"))
        assertTrue(Gtin.isValid("036000291452"))
        assertTrue(!Gtin.isValid("4006381333932"))
        assertTrue(!Gtin.isValid("40063813339"))
    }

    @Test
    fun upcEExpands() {
        assertEquals("042100005264", Gtin.expandUpcE("04252614"))
        assertEquals("012345000058", Gtin.expandUpcE("01234558"))
        assertEquals("012300000452", Gtin.expandUpcE("01234532"))
        assertEquals("012340000052", Gtin.expandUpcE("01234542"))
        assertNull(Gtin.expandUpcE("21234565"))
    }

    @Test
    fun typedCodes() {
        assertEquals(Barcode("4006381333931", BarcodeFormat.EAN_13), Gtin.parseTyped("4006381333931"))
        assertEquals(Barcode("0036000291452", BarcodeFormat.EAN_13), Gtin.parseTyped("0 36000 29145 2"))
        assertEquals(Barcode("96385074", BarcodeFormat.EAN_8), Gtin.parseTyped("9638 5074"))
        assertEquals(Barcode("04252614", BarcodeFormat.UPC_E), Gtin.parseTyped("04252614"))
        assertNull(Gtin.parseTyped("4006381333932"))
        assertNull(Gtin.parseTyped("12345"))
        assertNull(Gtin.parseTyped("abc"))
    }

    @Test
    fun lookupCodesTryTheUsualSpellings() {
        assertEquals(listOf("0036000291452", "036000291452"), Barcode("0036000291452", BarcodeFormat.EAN_13).lookupCodes)
        assertEquals(listOf("4006381333931"), Barcode("4006381333931", BarcodeFormat.EAN_13).lookupCodes)
        assertEquals(listOf("0042100005264", "042100005264", "04252614"), Barcode("04252614", BarcodeFormat.UPC_E).lookupCodes)
    }

    @Test
    fun readsCleanEan13BothWays() {
        val line = render(ean13Modules("4006381333931"), 3.0, blur = 0)
        assertEquals(Barcode("4006381333931", BarcodeFormat.EAN_13), read(line))
        assertEquals(Barcode("4006381333931", BarcodeFormat.EAN_13), read(line.reversedArray()))
    }

    private val ean13Codes = listOf("4006381333931", "8710398500403", "5449000000996", "0036000291452", "9780201379624")

    /** Reads every code at every size over three noise patterns. */
    private fun assertReadsAll(sizes: List<Double>, blur: Int, noise: Int) {
        for (code in ean13Codes) for (moduleWidth in sizes) for (seed in 1..3) {
            val line = render(ean13Modules(code), moduleWidth, blur = blur, noise = noise, lightDrop = 70, seed = seed)
            assertEquals("$code at $moduleWidth px, blur $blur, seed $seed", code, read(line)?.digits)
        }
    }

    @Test
    fun readsSharpSmallEan13() = assertReadsAll(listOf(1.7, 2.0, 2.35), blur = 0, noise = 12)

    @Test
    fun readsSoftEan13FromAboutTwoAndAHalfPixelsPerBar() = assertReadsAll(listOf(2.7, 3.0, 3.6, 5.2, 7.0), blur = 1, noise = 12)

    @Test
    fun readsBlurredEan13WhenTheBarsAreWider() = assertReadsAll(listOf(4.5, 5.2, 7.0), blur = 2, noise = 12)

    @Test
    fun readsLowContrast() {
        val line = render(ean13Modules("8710398500403"), 2.8, white = 170, black = 90, noise = 6, lightDrop = 30)
        assertEquals("8710398500403", read(line)?.digits)
    }

    @Test
    fun readsEan8() {
        val line = render(ean8Modules("96385074"), 2.6, noise = 10, lightDrop = 40)
        assertEquals(Barcode("96385074", BarcodeFormat.EAN_8), read(line))
        assertEquals(Barcode("96385074", BarcodeFormat.EAN_8), read(line.reversedArray()))
    }

    @Test
    fun readsUpcE() {
        for (code in listOf("04252614", "01234558", "11234555", "06543217")) {
            assertTrue(code, Gtin.expandUpcE(code)!!.let(Gtin::isValid))
            val line = render(upcEModules(code), 2.9, noise = 8)
            assertEquals(code, read(line)?.digits)
            assertEquals(BarcodeFormat.UPC_E, read(line)?.format)
        }
        assertEquals("04252614", read(render(upcEModules("04252614"), 3.1).reversedArray())?.digits)
    }

    @Test
    fun rejectsAWrongCheckDigit() {
        // Drawn with the last digit changed, so the bars are well formed but the check digit is wrong.
        assertNull(read(render(ean13Modules("4006381333932"), 3.0)))
    }

    @Test
    fun rejectsNoiseAndBlankLines() {
        val random = Random(7)
        repeat(20) { assertNull(read(IntArray(1280) { random.nextInt(0, 256) })) }
        assertNull(read(IntArray(1280) { 200 }))
        // Stripes that are not a barcode.
        assertNull(read(IntArray(1280) { if ((it / 6) % 2 == 0) 30 else 220 }))
    }

    @Test
    fun rejectsACodeWithoutAQuietZone() {
        assertNull(read(render(ean13Modules("4006381333931"), 3.0, quiet = 1, margin = 0, blur = 0)))
    }

    @Test
    fun readsAFrameEitherWayRound() {
        val line = render(ean13Modules("5449000000996"), 2.4, noise = 8, lightDrop = 40)
        val width = line.size + 20
        val height = 240
        // Horizontal: the barcode across the rows.
        val rows = ByteArray(width * height) { i -> val x = i % width - 10; (if (x in line.indices) line[x] else 220).toByte() }
        assertEquals("5449000000996", BarcodeReader.decodeFrame(rows, width, height)?.digits)
        // Turned a quarter: the barcode down the columns of a tall frame, with a row stride wider than the frame.
        val stride = height + 16
        val cols = ByteArray(stride * width) { i ->
            val y = i / stride - 10
            (if (y in line.indices) line[y] else 220).toByte()
        }
        assertEquals("5449000000996", BarcodeReader.decodeFrame(cols, height, width, rowStride = stride)?.digits)
        assertNull(BarcodeReader.decodeFrame(ByteArray(width * height) { 200.toByte() }, width, height))
    }

    @Test
    fun confirmerNeedsTwoMatchingFrames() {
        val a = Barcode("4006381333931", BarcodeFormat.EAN_13)
        val b = Barcode("8710398500403", BarcodeFormat.EAN_13)
        val confirmer = ScanConfirmer()
        assertNull(confirmer.offer(a))
        assertNull(confirmer.offer(null))
        assertNull(confirmer.offer(b))
        assertEquals(a, confirmer.offer(a))
        confirmer.reset()
        assertNull(confirmer.offer(b))
        assertEquals(b, confirmer.offer(b))
    }
}
