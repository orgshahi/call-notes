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
import ir.shahi.callnotes.core.EndedCall
import ir.shahi.callnotes.core.NotificationPolicy
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.CallEntity
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.phone.Permissions
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * After a call session ends: waits for Android to write the call log, imports it (which also
 * updates the «باید زنگ بزنم» list), and shows the notifications:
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
            val session = container.repository.findSession(ended)
            if (session != null) {
                process(session)
                return
            }
        }
        container.diagnostics.log(Diagnostics.CALL_END, "ردیف گزارش تماس هنوز نوشته نشده؛ دوباره تلاش می‌شود")
        CallEndWorker.enqueue(context, ended)
    }

    /** Used by the worker: one more attempt. Returns true when the session was found. */
    suspend fun tryOnce(ended: EndedCall): Boolean {
        val session = container.repository.findSession(ended) ?: return false
        process(session)
        return true
    }

    private suspend fun process(session: List<CallEntity>) {
        val settings = container.settings.current()
        for (call in session) {
            val who = PhoneNumbers.display(call.phone)
            if (call.direction == CallDirection.MISSED) {
                val item = container.repository.callbacks.openForCall(call.id)
                    ?.let { container.repository.callbacks.row(it.id) }
                if (item != null) {
                    container.callbackNotifier.show(item)
                    container.diagnostics.log(Diagnostics.NOTIFY, "اعلان باید زنگ بزنم: $who")
                }
            }
            val person = container.repository.persons.get(call.phone)
            val wanted = NotificationPolicy.shouldNotify(
                direction = call.direction,
                durationSeconds = call.durationSeconds,
                normalizedNumber = call.phone,
                isInContacts = person?.isInContacts == true,
                rules = settings.notifyRules,
            )
            if (wanted) {
                container.notifier.showAfterCall(call, person)
                container.diagnostics.log(Diagnostics.NOTIFY, "اعلان یادداشت: $who (${call.direction.persianLabel()})")
            } else if (call.direction != CallDirection.MISSED) {
                container.diagnostics.log(
                    Diagnostics.NOTIFY,
                    "بدون اعلان یادداشت: $who (${call.durationSeconds} ثانیه؛ طبق تنظیمات)",
                )
            }
        }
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
        val found = CallEndHandler(applicationContext).tryOnce(ended)
        return when {
            found -> Result.success()
            runAttemptCount < 3 -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        private const val KEY_START = "start"
        private const val KEY_END = "end"
        private const val KEY_GUESS = "guess"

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
