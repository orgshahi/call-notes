package ir.shahi.callnotes.telephony

import ir.shahi.callnotes.phone.TaskManager
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ir.shahi.callnotes.MainActivity
import ir.shahi.callnotes.R
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CallbackKind
import ir.shahi.callnotes.core.CatchUpSource
import ir.shahi.callnotes.core.DailyTime
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.CallbackRow
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.phone.ContactIntents
import ir.shahi.callnotes.phone.Permissions
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Notifications of the «باید زنگ بزنم» list: one per number, plus the daily summary. */
class CallbackNotifier(private val context: Context) {

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CALLBACK, "باید زنگ بزنم", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "تماس‌های بی‌پاسخ و پشت‌خطی‌هایی که جواب داده نشدند"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SUMMARY, "جمع‌بندی باید زنگ بزنم", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "یادآوری روزانهٔ موارد باز"
            }
        )
    }

    @SuppressLint("MissingPermission") // checked with Permissions.canNotify
    fun show(item: CallbackRow) {
        if (!Permissions.canNotify(context)) return
        val id = notificationId(item.id)
        val who = item.displayName ?: Formats.phone(item.phone)
        val company = item.company?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        val text = describe(item)

        val dial = PendingIntent.getActivity(
            context, id, ContactIntents.dial(dialNumber(item.phone)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            context, id + 1, MainActivity.openCallbacksIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLBACK)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("باید زنگ بزنم: $who$company")
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(item.lastMissedAt)
            .setShowWhen(true)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "الان زنگ بزن", dial)
            .addAction(0, "یک ساعت دیگر", action(CallbackActionReceiver.ACTION_SNOOZE, item.id, id + 2))
            .addAction(0, "انجام شد", action(CallbackActionReceiver.ACTION_DONE, item.id, id + 3))
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    @SuppressLint("MissingPermission")
    fun showSummary(items: List<CallbackRow>, unsentTaskManager: Int = 0) {
        if (!Permissions.canNotify(context) || (items.isEmpty() && unsentTaskManager <= 0)) return
        val tmLine = if (unsentTaskManager > 0) {
            PersianDigits.toPersian("$unsentTaskManager پیگیری هنوز به Task Manager نرفته")
        } else null
        val title = if (items.isNotEmpty()) PersianDigits.toPersian("باید زنگ بزنم: ${items.size} مورد") else tmLine!!
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        items.take(7).forEach { style.addLine((it.displayName ?: Formats.phone(it.phone)) + " — " + describe(it)) }
        if (items.size > 7) style.addLine(PersianDigits.toPersian("و ${items.size - 7} مورد دیگر"))
        if (tmLine != null && items.isNotEmpty()) style.addLine(tmLine)
        val open = PendingIntent.getActivity(
            context, SUMMARY_ID,
            if (items.isNotEmpty()) MainActivity.openCallbacksIntent(context) else MainActivity.openHomeIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (items.isNotEmpty()) {
            items.take(3).joinToString("، ") { it.displayName ?: Formats.phone(it.phone) }
        } else "برای ارسال، در صفحهٔ اصلی «ارسال جدیدها» را بزنید"
        val notification = NotificationCompat.Builder(context, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(SUMMARY_ID, notification)
    }

    fun cancel(callbackId: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(callbackId))
    }

    private fun action(action: String, callbackId: Long, requestCode: Int): PendingIntent = PendingIntent.getBroadcast(
        context, requestCode,
        Intent(context, CallbackActionReceiver::class.java)
            .setAction(action)
            .putExtra(CallbackActionReceiver.EXTRA_ID, callbackId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL_CALLBACK = "callbacks"
        const val CHANNEL_SUMMARY = "callback_summary"
        private const val SUMMARY_ID = 1_999_999_999

        /** Separate id range from after-call notifications (those stay below 1 000 000 000). */
        fun notificationId(callbackId: Long): Int = 1_000_000_000 + ((callbackId % 100_000_000L) * 4).toInt()

        /** `۳ تماس بی‌پاسخ · آخرین: امروز، ساعت ۱۴:۳۰` */
        fun describe(item: CallbackRow): String {
            val kind = when (item.kind) {
                CallbackKind.MISSED -> "تماس بی‌پاسخ"
                CallbackKind.WAITING -> "پشت‌خطی جواب داده نشد"
            }
            val count = if (item.missedCount > 1) PersianDigits.toPersian("${item.missedCount} بار · ") else ""
            val time = Formats.dateTime(item.lastMissedAt, ir.shahi.callnotes.settings.CalendarKind.SHAMSI)
            return "$count$kind · $time"
        }

        /** Iranian numbers are dialed in local form (0912…); others as stored. */
        fun dialNumber(normalized: String): String =
            if (PhoneNumbers.isIranian(normalized)) "0" + normalized.substring(3) else normalized
    }
}

/** «یک ساعت دیگر» and «انجام شد» on a call-back notification. */
class CallbackActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1)
        if (id <= 0) return
        val container = context.appContainer
        container.callbackNotifier.cancel(id)
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_DONE -> container.repository.markCallbackDone(id)
                    ACTION_SNOOZE -> {
                        val until = System.currentTimeMillis() + SNOOZE_MILLIS
                        container.repository.snoozeCallback(id, until)
                        CallbackSnoozeWorker.enqueue(context, id, SNOOZE_MILLIS)
                        container.diagnostics.log(Diagnostics.CALLBACK, "یادآوری یک ساعت دیگر (مورد $id)")
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE = "ir.shahi.callnotes.CALLBACK_SNOOZE"
        const val ACTION_DONE = "ir.shahi.callnotes.CALLBACK_DONE"
        const val EXTRA_ID = "callback_id"
        const val SNOOZE_MILLIS = 60L * 60 * 1000
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Shows a snoozed call-back notification again, if the item is still open. */
class CallbackSnoozeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1)
        val container = applicationContext.appContainer
        val item = container.repository.callbacks.get(id)
        if (item != null && item.status == ir.shahi.callnotes.data.CallbackStatus.OPEN) {
            container.repository.callbacks.update(item.copy(snoozedUntil = null))
            container.repository.callbacks.row(id)?.let { container.callbackNotifier.show(it) }
        }
        return Result.success()
    }

    companion object {
        private const val KEY_ID = "id"

        fun enqueue(context: Context, id: Long, delayMillis: Long) {
            val request = OneTimeWorkRequestBuilder<CallbackSnoozeWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_ID to id))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("callback-snooze-$id", ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Daily summary of open call-back items at the time chosen in settings (default 18:00). */
class CallbackSummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        runCatching { container.catchUp.run(CatchUpSource.SUMMARY) }
        val open = container.repository.callbacks.open()
        val unsent = runCatching { TaskManager.unsentCount(container.repository.notes) }.getOrDefault(0)
        if (open.isNotEmpty() || unsent > 0) {
            container.callbackNotifier.showSummary(open, unsent)
            container.diagnostics.log(
                Diagnostics.NOTIFY,
                PersianDigits.toPersian("جمع‌بندی: باید زنگ بزنم ${open.size} مورد، Task Manager $unsent پیگیری"),
            )
        }
        val s = container.settings.current()
        // Chained after this run: REPLACE from inside the worker would cancel the running work.
        schedule(applicationContext, s.callbackSummaryHour, s.callbackSummaryMinute, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "callback-summary"

        /** (Re)schedules the next summary. Called on app start, after each run and when the time changes. */
        fun schedule(
            context: Context,
            hour: Int,
            minute: Int,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE,
        ) {
            val now = System.currentTimeMillis()
            val delay = DailyTime.nextRun(now, hour, minute, ZoneId.systemDefault()) - now
            val request = OneTimeWorkRequestBuilder<CallbackSummaryWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
        }
    }
}
