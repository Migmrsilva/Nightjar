package fitness.food.barcode

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reads EAN-13 (and UPC-A), EAN-8 and UPC-E barcodes from camera luminance (docs/DECISIONS.md, D-032).
 * Pure Kotlin, so it is unit tested on rendered barcodes and needs no barcode library.
 *
 * Each scan line, sharpened and also smoothed, is turned into black and white in two ways (a threshold from the
 * line's histogram, and one from the local average, both with hysteresis so noise on a blurred edge cannot
 * split a bar), cut into runs of equal colour, and searched both ways for a start guard. The runs
 * after it are matched digit by digit against the standard bar patterns, and a code only counts when its
 * guards, quiet zones and check digit are all right. The camera screen also waits for the same code on two
 * frames before using it.
 */
object BarcodeReader {
    /** Widths of the four elements of each digit in the left half, odd parity, starting with a space. */
    private val L_PATTERNS = arrayOf(
        intArrayOf(3, 2, 1, 1), intArrayOf(2, 2, 2, 1), intArrayOf(2, 1, 2, 2), intArrayOf(1, 4, 1, 1), intArrayOf(1, 1, 3, 2),
        intArrayOf(1, 2, 3, 1), intArrayOf(1, 1, 1, 4), intArrayOf(1, 3, 1, 2), intArrayOf(1, 2, 1, 3), intArrayOf(3, 1, 1, 2),
    )

    /** Even parity: the odd patterns reversed. Right-half digits use the odd widths, starting with a bar. */
    private val G_PATTERNS = Array(10) { L_PATTERNS[it].reversedArray() }

    /** EAN-13's first digit, from which of the left six digits are even parity (bit 5 is the first digit). */
    private val EAN13_PARITY = intArrayOf(0x00, 0x0B, 0x0D, 0x0E, 0x13, 0x19, 0x1C, 0x15, 0x16, 0x1A)

    /** UPC-E number system 0: the even-parity digits for each check digit. Number system 1 is the opposite. */
    private val UPCE_PARITY = intArrayOf(0x38, 0x34, 0x32, 0x31, 0x2C, 0x26, 0x23, 0x2A, 0x29, 0x25)

    private val GUARD = intArrayOf(1, 1, 1)
    private val MIDDLE = intArrayOf(1, 1, 1, 1, 1)
    private val UPCE_END = intArrayOf(1, 1, 1, 1, 1, 1)

    /** How far a pattern may be from the ideal: on average, and for any one element, in modules. */
    private const val MAX_AVG_VARIANCE = 0.48
    private const val MAX_ELEMENT_VARIANCE = 0.7

    /** Quiet zone needed before and after a code, in modules (the standard asks for 7 to 11). */
    private const val QUIET_BEFORE = 4.0
    private const val QUIET_AFTER_EAN13 = 4.0
    private const val QUIET_AFTER_SHORT = 5.0

    /** A light or dark peak must stand out by this share of the line's contrast. */
    private const val PEAK_SHARE = 0.12

    /** Edge-found runs are kept in sixteenths of a pixel. */
    private const val SUBPIXEL = 16

    /** Half the hysteresis band, as a share of the line's contrast. */
    private const val HYSTERESIS = 0.08

    /** A digit's width may differ this much from 7 modules. */
    private const val DIGIT_WIDTH_TOLERANCE = 0.35

    /**
     * Searches a camera frame's luminance plane (Android's Y plane): [lines] rows across the middle of the frame,
     * then as many columns, since the camera may be turned either way. Returns the first code found.
     */
    fun decodeFrame(luminance: ByteArray, width: Int, height: Int, rowStride: Int = width, lines: Int = 12): Barcode? {
        val row = IntArray(width)
        for (i in 0 until lines) {
            val y = height / 5 + (height * 3 / 5) * i / maxOf(1, lines - 1)
            val offset = y * rowStride
            for (x in 0 until width) row[x] = luminance[offset + x].toInt() and 0xFF
            decodeLine(row)?.let { return it }
        }
        val column = IntArray(height)
        for (i in 0 until lines) {
            val x = width / 5 + (width * 3 / 5) * i / maxOf(1, lines - 1)
            for (y in 0 until height) column[y] = luminance[y * rowStride + x].toInt() and 0xFF
            decodeLine(column)?.let { return it }
        }
        return null
    }

    /** Decodes one scan line of luminance values (0 is black, 255 white), read either way round. */
    fun decodeLine(luminance: IntArray): Barcode? {
        if (luminance.size < 3) return null
        val smooth = smooth(luminance)
        val sharp = sharpen(luminance)
        val candidates = sequence {
            edgeRuns(luminance)?.let { yield(it) }
            edgeRuns(smooth)?.let { yield(it) }
            for (line in listOf(sharp, smooth)) {
                histogramThreshold(line)?.let { yield(runLengths(it)) }
                yield(runLengths(localThreshold(line)))
            }
        }
        for (runs in candidates) {
            decodeRuns(runs)?.let { return it }
            decodeRuns(reversed(runs))?.let { return it }
        }
        return null
    }

    /**
     * Runs from the edges between light and dark peaks, each edge where the line crosses halfway between the two
     * peaks, found to a sixteenth of a pixel. A blurred narrow bar never reaches a fixed threshold but is still a
     * dark peak, so this reads small, soft barcodes the thresholds miss. Null when the line is flat.
     */
    private fun edgeRuns(lum: IntArray): IntArray? {
        var min = 255
        var max = 0
        for (v in lum) {
            if (v < min) min = v
            if (v > max) max = v
        }
        val delta = maxOf(10.0, (max - min) * PEAK_SHARE)
        if (max - min < delta * 2) return null
        // Peaks that stand out from their neighbours by at least delta, alternating light and dark.
        val positions = ArrayList<Int>()
        var direction = 0
        var hi = 0
        var lo = 0
        for (i in lum.indices) {
            val v = lum[i]
            when (direction) {
                0 -> {
                    if (v > lum[hi]) hi = i
                    if (v < lum[lo]) lo = i
                    if (lum[hi] - v >= delta) {
                        positions.add(hi); direction = -1; lo = i
                    } else if (v - lum[lo] >= delta) {
                        positions.add(lo); direction = 1; hi = i
                    }
                }
                1 -> if (v > lum[hi]) hi = i else if (lum[hi] - v >= delta) {
                    positions.add(hi); direction = -1; lo = i
                }
                else -> if (v < lum[lo]) lo = i else if (v - lum[lo] >= delta) {
                    positions.add(lo); direction = 1; hi = i
                }
            }
        }
        positions.add(if (direction == 1) hi else lo)
        if (positions.size < 4) return null
        // Edges halfway between neighbouring peaks.
        val edges = DoubleArray(positions.size - 1)
        for (k in edges.indices) {
            val a = positions[k]
            val b = positions[k + 1]
            val mid = (lum[a] + lum[b]) / 2.0
            val falling = lum[a] > lum[b]
            var edge = (a + b) / 2.0
            for (j in a until b) {
                val crossed = if (falling) lum[j + 1] <= mid else lum[j + 1] >= mid
                if (crossed) {
                    val step = (lum[j + 1] - lum[j]).toDouble()
                    edge = j + if (step == 0.0) 0.5 else (mid - lum[j]) / step
                    break
                }
            }
            edges[k] = edge
        }
        // The first peak decides the colour of the first run; runs start with white.
        val firstDark = lum[positions[0]] < lum[positions[1]]
        val runs = ArrayList<Int>(edges.size + 2)
        if (firstDark) runs.add(0)
        runs.add((edges[0] * SUBPIXEL).roundToInt())
        for (k in 1 until edges.size) runs.add(((edges[k] - edges[k - 1]) * SUBPIXEL).roundToInt())
        runs.add(((lum.size - edges.last()) * SUBPIXEL).roundToInt())
        return runs.toIntArray()
    }

    /** The same runs read the other way, still starting with white. */
    private fun reversed(runs: IntArray): IntArray {
        val r = runs.reversedArray()
        return if (runs.size % 2 == 0) intArrayOf(0) + r else r
    }

    /** A -1, 4, -1 filter (weight 2), so blurred narrow bars keep their contrast. */
    private fun sharpen(lum: IntArray): IntArray {
        val out = lum.copyOf()
        for (x in 1 until lum.size - 1) out[x] = ((lum[x] * 4 - lum[x - 1] - lum[x + 1]) / 2).coerceIn(0, 255)
        return out
    }

    /** A 1, 2, 1 average, which calms sensor noise on wide bars. */
    private fun smooth(lum: IntArray): IntArray {
        val out = lum.copyOf()
        for (x in 1 until lum.size - 1) out[x] = (lum[x - 1] + 2 * lum[x] + lum[x + 1]) / 4
        return out
    }

    /**
     * Black and white with hysteresis: a pixel turns black below its threshold minus [band], and white again only
     * above the threshold plus [band], so a noisy edge crosses once.
     */
    private inline fun hysteresis(lum: IntArray, band: Double, threshold: (Int) -> Double): BooleanArray {
        val bits = BooleanArray(lum.size)
        var black = false
        for (i in lum.indices) {
            val t = threshold(i)
            if (black) {
                if (lum[i] > t + band) black = false
            } else if (lum[i] < t - band) {
                black = true
            }
            bits[i] = black
        }
        return bits
    }

    /**
     * Black below the valley between the line's two main brightness peaks, or null when the line has too
     * little contrast to hold a barcode.
     */
    private fun histogramThreshold(lum: IntArray): BooleanArray? {
        val buckets = IntArray(32)
        for (v in lum) buckets[v shr 3]++
        var first = 0
        for (i in buckets.indices) if (buckets[i] > buckets[first]) first = i
        var second = 0
        var secondScore = -1L
        for (i in buckets.indices) {
            val distance = (i - first).toLong()
            val score = buckets[i] * distance * distance
            if (score > secondScore) {
                second = i
                secondScore = score
            }
        }
        val dark = minOf(first, second)
        val light = maxOf(first, second)
        if (light - dark <= 2) return null
        // The valley, leaning towards the light peak, where narrow white gaps blur darker.
        var valley = light - 1
        var valleyScore = -1L
        for (i in light - 1 downTo dark + 1) {
            val fromDark = (i - dark).toLong()
            val score = fromDark * fromDark * (light - i) * (buckets[first] - buckets[i])
            if (score > valleyScore) {
                valley = i
                valleyScore = score
            }
        }
        val threshold = (valley shl 3).toDouble()
        val contrast = ((light - dark) shl 3).toDouble()
        return hysteresis(lum, contrast * HYSTERESIS) { threshold }
    }

    /** Black where darker than the average around it, with a band so flat areas keep their colour. */
    private fun localThreshold(lum: IntArray): BooleanArray {
        val n = lum.size
        val radius = (n / 16).coerceIn(12, 96)
        val prefix = LongArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + lum[i]
        var min = 255
        var max = 0
        for (v in lum) {
            if (v < min) min = v
            if (v > max) max = v
        }
        val band = maxOf(4.0, (max - min) * HYSTERESIS)
        return hysteresis(lum, band) { i ->
            val from = maxOf(0, i - radius)
            val to = minOf(n, i + radius + 1)
            (prefix[to] - prefix[from]).toDouble() / (to - from)
        }
    }

    /** Run lengths, starting with white (a zero-length white run when the line starts black). */
    private fun runLengths(bits: BooleanArray): IntArray {
        val runs = ArrayList<Int>()
        var colour = false
        var length = 0
        for (b in bits) {
            if (b == colour) {
                length++
            } else {
                runs.add(length)
                colour = b
                length = 1
            }
        }
        runs.add(length)
        return runs.toIntArray()
    }

    private fun decodeRuns(runs: IntArray): Barcode? {
        var start = 1
        while (start + 2 < runs.size) {
            decodeAt(runs, start)?.let { return it }
            start += 2
        }
        return null
    }

    /** Tries each format with its start guard at black run [s]. */
    private fun decodeAt(runs: IntArray, s: Int): Barcode? {
        if (variance(runs, s, GUARD) > MAX_AVG_VARIANCE) return null
        return decodeEan13(runs, s) ?: decodeEan8(runs, s) ?: decodeUpcE(runs, s)
    }

    private fun decodeEan13(runs: IntArray, s: Int): Barcode? {
        if (s + 59 > runs.size) return null
        val digits = StringBuilder(13)
        var parity = 0
        var p = s + 3
        repeat(6) {
            val (digit, even) = matchLeft(runs, p) ?: return null
            digits.append(digit)
            if (even) parity = parity or (1 shl (5 - it))
            p += 4
        }
        if (variance(runs, p, MIDDLE) > MAX_AVG_VARIANCE) return null
        p += 5
        repeat(6) {
            digits.append(matchRight(runs, p) ?: return null)
            p += 4
        }
        if (variance(runs, p, GUARD) > MAX_AVG_VARIANCE) return null
        val first = EAN13_PARITY.indexOf(parity)
        if (first < 0) return null
        val code = "$first$digits"
        if (!Gtin.isValid(code)) return null
        if (!frameOk(runs, s, p + 3, modules = 95, digitStarts = (0 until 6).map { s + 3 + it * 4 } + (0 until 6).map { s + 32 + it * 4 }, QUIET_AFTER_EAN13)) return null
        return Barcode(code, BarcodeFormat.EAN_13)
    }

    private fun decodeEan8(runs: IntArray, s: Int): Barcode? {
        if (s + 43 > runs.size) return null
        val digits = StringBuilder(8)
        var p = s + 3
        repeat(4) {
            val (digit, even) = matchLeft(runs, p) ?: return null
            if (even) return null
            digits.append(digit)
            p += 4
        }
        if (variance(runs, p, MIDDLE) > MAX_AVG_VARIANCE) return null
        p += 5
        repeat(4) {
            digits.append(matchRight(runs, p) ?: return null)
            p += 4
        }
        if (variance(runs, p, GUARD) > MAX_AVG_VARIANCE) return null
        val code = digits.toString()
        if (!Gtin.isValid(code)) return null
        if (!frameOk(runs, s, p + 3, modules = 67, digitStarts = (0 until 4).map { s + 3 + it * 4 } + (0 until 4).map { s + 24 + it * 4 }, QUIET_AFTER_SHORT)) return null
        return Barcode(code, BarcodeFormat.EAN_8)
    }

    private fun decodeUpcE(runs: IntArray, s: Int): Barcode? {
        if (s + 33 > runs.size) return null
        val digits = StringBuilder(6)
        var parity = 0
        var p = s + 3
        repeat(6) {
            val (digit, even) = matchLeft(runs, p) ?: return null
            digits.append(digit)
            if (even) parity = parity or (1 shl (5 - it))
            p += 4
        }
        if (variance(runs, p, UPCE_END) > MAX_AVG_VARIANCE) return null
        val (numberSystem, check) = when {
            UPCE_PARITY.indexOf(parity) >= 0 -> 0 to UPCE_PARITY.indexOf(parity)
            UPCE_PARITY.indexOf(parity xor 0x3F) >= 0 -> 1 to UPCE_PARITY.indexOf(parity xor 0x3F)
            else -> return null
        }
        val code = "$numberSystem$digits$check"
        if (Gtin.expandUpcE(code)?.let(Gtin::isValid) != true) return null
        // The end pattern ends with a bar: the run after it is the quiet zone.
        if (!frameOk(runs, s, p + 6, modules = 51, digitStarts = (0 until 6).map { s + 3 + it * 4 }, QUIET_AFTER_SHORT)) return null
        return Barcode(code, BarcodeFormat.UPC_E)
    }

    /**
     * Checks the code's size against its quiet zones and digits: from the symbol's width, one module; then
     * the white before it and after it ([afterRun] is the run after the last bar) must be wide enough, and no
     * digit may be far off 7 modules.
     */
    private fun frameOk(runs: IntArray, s: Int, afterRun: Int, modules: Int, digitStarts: List<Int>, quietAfter: Double): Boolean {
        var width = 0
        for (i in s until afterRun) width += runs[i]
        val module = width.toDouble() / modules
        if (runs[s - 1] < module * QUIET_BEFORE) return false
        if (afterRun < runs.size && runs[afterRun] < module * quietAfter) return false
        return digitStarts.all { d ->
            val digitWidth = runs[d] + runs[d + 1] + runs[d + 2] + runs[d + 3]
            abs(digitWidth - module * 7) <= module * 7 * DIGIT_WIDTH_TOLERANCE
        }
    }

    /** The best left-half digit at [p], and whether it is even parity. */
    private fun matchLeft(runs: IntArray, p: Int): Pair<Int, Boolean>? {
        var best = -1
        var bestEven = false
        var bestVariance = MAX_AVG_VARIANCE
        for (d in 0..9) {
            val odd = variance(runs, p, L_PATTERNS[d])
            if (odd < bestVariance) {
                best = d
                bestEven = false
                bestVariance = odd
            }
            val even = variance(runs, p, G_PATTERNS[d])
            if (even < bestVariance) {
                best = d
                bestEven = true
                bestVariance = even
            }
        }
        return if (best >= 0) best to bestEven else null
    }

    /** The best right-half digit at [p]. */
    private fun matchRight(runs: IntArray, p: Int): Int? {
        var best = -1
        var bestVariance = MAX_AVG_VARIANCE
        for (d in 0..9) {
            val v = variance(runs, p, L_PATTERNS[d])
            if (v < bestVariance) {
                best = d
                bestVariance = v
            }
        }
        return best.takeIf { it >= 0 }
    }

    /**
     * How far the runs from [p] are from [pattern], in modules on average after scaling them to the pattern's
     * total width; infinite when any one element is off by more than [MAX_ELEMENT_VARIANCE] modules.
     */
    private fun variance(runs: IntArray, p: Int, pattern: IntArray): Double {
        if (p + pattern.size > runs.size) return Double.POSITIVE_INFINITY
        var total = 0
        for (i in pattern.indices) total += runs[p + i]
        if (total == 0) return Double.POSITIVE_INFINITY
        val modules = pattern.sum()
        val unit = total.toDouble() / modules
        var sum = 0.0
        for (i in pattern.indices) {
            val off = abs(runs[p + i] - pattern[i] * unit) / unit
            if (off > MAX_ELEMENT_VARIANCE) return Double.POSITIVE_INFINITY
            sum += off
        }
        return sum / modules
    }
}

/**
 * Takes the camera's reads one frame at a time and gives a code only once it has been read [needed] times
 * within the last [window] frames, so one misread frame is never looked up.
 */
class ScanConfirmer(private val needed: Int = 2, private val window: Int = 8) {
    private val recent = ArrayDeque<String?>()

    fun offer(read: Barcode?): Barcode? {
        recent.addLast(read?.digits)
        if (recent.size > window) recent.removeFirst()
        if (read == null) return null
        return read.takeIf { recent.count { it == read.digits } >= needed }
    }

    fun reset() = recent.clear()
}
