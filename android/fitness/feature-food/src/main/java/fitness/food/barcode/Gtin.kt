package fitness.food.barcode

/** The barcode kinds on food packs. */
enum class BarcodeFormat { EAN_13, EAN_8, UPC_E }

/** A decoded or typed barcode. [digits] includes the check digit; UPC-A is read as EAN-13 with a leading 0. */
data class Barcode(val digits: String, val format: BarcodeFormat) {
    /**
     * The codes to try on Open Food Facts, in order. It files most products under 13 digits, but some under
     * the 12-digit UPC-A or the code as printed.
     */
    val lookupCodes: List<String>
        get() = when (format) {
            BarcodeFormat.EAN_13 -> listOfNotNull(digits, digits.takeIf { it.startsWith('0') }?.drop(1))
            // A typed 8-digit code can read as UPC-E too; Open Food Facts answers "not found" for the wrong one.
            BarcodeFormat.EAN_8 -> listOf(digits) + Gtin.expandUpcE(digits)?.takeIf(Gtin::isValid)?.let { listOf("0$it", it) }.orEmpty()
            BarcodeFormat.UPC_E -> Gtin.expandUpcE(digits)?.let { upcA -> listOf("0$upcA", upcA, digits) } ?: listOf(digits)
        }
}

/** GTIN check digits and UPC-E expansion. Pure Kotlin. */
object Gtin {
    /** The check digit for [body], the code without its last digit: weights 3 and 1 from the right. */
    fun checkDigit(body: String): Int {
        var sum = 0
        for (i in body.indices) {
            val d = body[body.length - 1 - i] - '0'
            sum += if (i % 2 == 0) d * 3 else d
        }
        return (10 - sum % 10) % 10
    }

    /** True for 8, 12, 13 or 14 digits whose last digit is the right check digit. */
    fun isValid(code: String): Boolean =
        code.length in setOf(8, 12, 13, 14) && code.all { it in '0'..'9' } && checkDigit(code.dropLast(1)) == code.last() - '0'

    /**
     * UPC-E (8 digits: number system 0 or 1, six digits, check digit) written out as the 12-digit UPC-A it
     * stands for, or null when it is not a UPC-E code.
     */
    fun expandUpcE(upcE: String): String? {
        if (upcE.length != 8 || upcE.any { it !in '0'..'9' } || upcE[0] !in "01") return null
        val ns = upcE[0]
        val d = upcE.substring(1, 7)
        val check = upcE[7]
        val body = when (d[5]) {
            '0', '1', '2' -> "$ns${d[0]}${d[1]}${d[5]}0000${d[2]}${d[3]}${d[4]}"
            '3' -> "$ns${d[0]}${d[1]}${d[2]}00000${d[3]}${d[4]}"
            '4' -> "$ns${d[0]}${d[1]}${d[2]}${d[3]}00000${d[4]}"
            else -> "$ns${d[0]}${d[1]}${d[2]}${d[3]}${d[4]}0000${d[5]}"
        }
        return body + check
    }

    /**
     * A code the user typed, or null when it cannot be one: 13 digits are EAN-13, 12 are UPC-A (read as
     * EAN-13), 8 are EAN-8, or UPC-E when only that reading has a valid check digit. Spaces are ignored.
     */
    fun parseTyped(text: String): Barcode? {
        val digits = text.filterNot { it.isWhitespace() || it == '-' }
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
        return when (digits.length) {
            13 -> Barcode(digits, BarcodeFormat.EAN_13).takeIf { isValid(digits) }
            12 -> Barcode("0$digits", BarcodeFormat.EAN_13).takeIf { isValid(digits) }
            8 -> when {
                isValid(digits) -> Barcode(digits, BarcodeFormat.EAN_8)
                expandUpcE(digits)?.let(::isValid) == true -> Barcode(digits, BarcodeFormat.UPC_E)
                else -> null
            }
            else -> null
        }
    }
}
