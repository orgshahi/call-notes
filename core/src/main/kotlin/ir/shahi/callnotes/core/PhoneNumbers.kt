package ir.shahi.callnotes.core

/**
 * Normalizes phone numbers to one canonical key, so that `09121234567`,
 * `+989121234567`, `00989121234567`, `9121234567` and `۰۹۱۲ ۱۲۳ ۴۵۶۷` are the same person.
 *
 * Rules:
 * - Persian / Arabic digits become Latin; spaces, dashes, dots and brackets are dropped.
 * - `00` international prefix becomes `+`.
 * - Iranian numbers become `+98` followed by 10 digits (a stray trunk `0` after `+98` is removed).
 * - Other `+` numbers are kept as `+` and digits.
 * - Anything else (short landline numbers without area code, service codes such as `*141#`)
 *   is kept as its digits (and `*` / `#`), unchanged.
 * - Hidden / private numbers (empty, `-1`, `-2`, ...) become an empty string.
 */
object PhoneNumbers {

    const val HIDDEN = ""

    fun normalize(raw: String?): String {
        if (raw == null) return HIDDEN
        val latin = PersianDigits.toLatin(raw.trim())
        if (latin.isEmpty() || latin.startsWith("-")) return HIDDEN

        val hasPlus = latin.startsWith("+")
        val kept = latin.filter { it.isDigit() || it == '*' || it == '#' }
        if (kept.isEmpty()) return HIDDEN
        if (kept.any { it == '*' || it == '#' }) return kept

        var digits = kept
        var international = hasPlus
        if (!international && digits.startsWith("00") && digits.length > 4) {
            international = true
            digits = digits.substring(2)
        }

        if (international) {
            if (digits.startsWith("98")) {
                var national = digits.substring(2)
                if (national.startsWith("0")) national = national.substring(1)
                return "+98$national"
            }
            return "+$digits"
        }

        return when {
            digits.length == 11 && digits.startsWith("0") -> "+98" + digits.substring(1)
            digits.length == 10 && digits.startsWith("9") -> "+98$digits"
            digits.length == 12 && digits.startsWith("98") -> "+$digits"
            else -> digits
        }
    }

    /** True when [normalized] is an Iranian number in canonical form. */
    fun isIranian(normalized: String): Boolean =
        normalized.startsWith("+98") && normalized.length == 13

    /**
     * Human-friendly form for display: Iranian numbers in local form (`0912 123 4567`),
     * everything else as stored. Digits are left Latin; the UI font shows them in Persian.
     */
    fun display(normalized: String): String {
        if (normalized == HIDDEN) return ""
        if (!isIranian(normalized)) return normalized
        val local = "0" + normalized.substring(3)
        return if (local.startsWith("09")) {
            "${local.substring(0, 4)} ${local.substring(4, 7)} ${local.substring(7)}"
        } else {
            // Landline: 0 + area code (2 digits) + 8 digits.
            "${local.substring(0, 3)} ${local.substring(3, 7)} ${local.substring(7)}"
        }
    }

    /**
     * Digits to use when the user searches for a number: the canonical form for full numbers,
     * otherwise the plain digits of a partial query (with a leading 0 dropped so that `0912` also
     * matches `+98912...`). Returns null when the query contains no digits.
     */
    fun searchKey(query: String): String? {
        val latin = PersianDigits.toLatin(query)
        val digits = latin.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        val full = normalize(latin)
        if (isIranian(full)) return full.removePrefix("+")
        val explicitCountry = latin.trimStart().startsWith("+") || digits.startsWith("00")
        val partial = if (explicitCountry) {
            digits.removePrefix("00").removePrefix("98").removePrefix("0")
        } else {
            digits.removePrefix("0")
        }
        return partial.ifEmpty { digits }
    }
}
