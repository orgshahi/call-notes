package ir.shahi.callnotes.telephony

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CatchUpSource
import ir.shahi.callnotes.core.EndedCall
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.phone.Permissions
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * After a call session ends: waits until Android has written the call's row, then runs the
 * safety net, which imports every new call log row (the session's main call, its waiting calls,
 * and any earlier call that was missed) and shows each pending notification exactly once:
 * - answered / outgoing calls: «یادداشت بگذارید», per the notification settings;
 * - unanswered calls and unanswered waiting calls on the list: «باید زنگ بزنم».
 */
class CallEndHandler(private val context: Context) {

    private val container = context.appContainer

    /** Called from the receiver (a few seconds of budget). Falls back to WorkManager if the log is late. */
    suspend fun handle(ended: EndedCall) {
        if (!Permissions.canReadCallLog(context)) {
            container.diagnostics.log(Diagnostics.ERROR, "اجازهٔ خواندن گزارش تماس داده نشده")
            return
        }
        for (wait in RECEIVER_WAITS) {
            delay(wait)
            if (container.repository.sessionWritten(ended)) {
                container.catchUp.run(CatchUpSource.AFTER_CALL)
                return
            }
        }
        container.diagnostics.log(Diagnostics.CALL_END, "ردیف گزارش تماس هنوز نوشته نشده؛ دوباره تلاش می‌شود")
        CallEndWorker.enqueue(context, ended)
    }

    /**
     * Used by the worker: one more attempt. Returns true when the session was found. On the
     * [last] attempt the safety net runs anyway, so whatever was written is not left waiting.
     */
    suspend fun tryOnce(ended: EndedCall, last: Boolean): Boolean {
        val found = container.repository.sessionWritten(ended)
        if (found || last) container.catchUp.run(CatchUpSource.AFTER_CALL)
        return found
    }

    companion object {
        /** Total under 9 s, inside the receiver's time budget. */
        private val RECEIVER_WAITS = longArrayOf(1_200, 2_000, 2_500, 3_000)
    }
}

/** Fallback when the call log row was not written while the receiver was alive. */
class CallEndWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ended = EndedCall(
            startedAt = inputData.getLong(KEY_START, 0),
            endedAt = inputData.getLong(KEY_END, 0),
            guess = runCatching { CallDirection.valueOf(inputData.getString(KEY_GUESS) ?: "") }
                .getOrDefault(CallDirection.INCOMING),
        )
        val last = runAttemptCount >= MAX_RETRIES
        val found = CallEndHandler(applicationContext).tryOnce(ended, last)
        return if (found || last) Result.success() else Result.retry()
    }

    companion object {
        private const val KEY_START = "start"
        private const val KEY_END = "end"
        private const val KEY_GUESS = "guess"
        private const val MAX_RETRIES = 3

        fun enqueue(context: Context, ended: EndedCall) {
            val request = OneTimeWorkRequestBuilder<CallEndWorker>()
                .setInitialDelay(5, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
                .setInputData(
                    workDataOf(
                        KEY_START to ended.startedAt,
                        KEY_END to ended.endedAt,
                        KEY_GUESS to ended.guess.name,
                    )
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("call-end-${ended.startedAt}", ExistingWorkPolicy.KEEP, request)
        }
    }
}
