package ir.shahi.callnotes.data

/**
 * Troubleshooting log shown on the «عیب‌یابی» screen: line states, call waiting, call ends,
 * notifications and call-back list changes. Keeps only the newest [KEEP] entries.
 */
class Diagnostics(private val db: AppDatabase) {

    suspend fun log(kind: String, message: String, time: Long = System.currentTimeMillis()) {
        // Suspending DAO calls pick their own thread; no dispatcher switch, so this is also safe
        // inside a Room transaction.
        runCatching {
            db.diagnostics().insert(DiagnosticEntity(time = time, kind = kind, message = message))
            db.diagnostics().trim(KEEP)
        }
    }

    fun recent(limit: Int = KEEP) = db.diagnostics().observeRecent(limit)

    suspend fun clear() = db.diagnostics().clear()

    companion object {
        const val KEEP = 500

        const val LINE = "LINE"
        const val WAITING_RING = "WAITING_RING"
        const val WAITING_STOP = "WAITING_STOP"
        const val CALL_END = "CALL_END"
        const val NOTIFY = "NOTIFY"
        const val CALLBACK = "CALLBACK"
        const val CATCH_UP = "CATCH_UP"
        const val BACKUP = "BACKUP"
        const val ERROR = "ERROR"
        const val TASK_MANAGER = "TASK_MANAGER"

        fun label(kind: String): String = when (kind) {
            LINE -> "وضعیت خط"
            WAITING_RING -> "پشت‌خطی"
            WAITING_STOP -> "پشت‌خطی"
            CALL_END -> "پایان تماس"
            NOTIFY -> "اعلان"
            CALLBACK -> "باید زنگ بزنم"
            CATCH_UP -> "شبکهٔ اطمینان"
            BACKUP -> "پشتیبان"
            ERROR -> "خطا"
            TASK_MANAGER -> "Task Manager"
            else -> kind
        }
    }
}
