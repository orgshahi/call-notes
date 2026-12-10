package ir.shahi.callnotes.core

/** Conversion between Latin, Persian (۰-۹) and Arabic-Indic (٠-٩) digits. */
object PersianDigits {
    private const val PERSIAN = "۰۱۲۳۴۵۶۷۸۹"
    private const val ARABIC = "٠١٢٣٤٥٦٧٨٩"

    /** Replaces every Persian or Arabic-Indic digit with its Latin equivalent. */
    fun toLatin(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            val p = PERSIAN.indexOf(c)
            val a = ARABIC.indexOf(c)
            sb.append(
                when {
                    p >= 0 -> '0' + p
                    a >= 0 -> '0' + a
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    /** Replaces every Latin or Arabic-Indic digit with its Persian equivalent. */
    fun toPersian(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            val a = ARABIC.indexOf(c)
            sb.append(
                when {
                    c in '0'..'9' -> PERSIAN[c - '0']
                    a >= 0 -> PERSIAN[a]
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    fun toPersian(number: Int): String = toPersian(number.toString())
    fun toPersian(number: Long): String = toPersian(number.toString())
}
