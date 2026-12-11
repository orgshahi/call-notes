package ir.shahi.callnotes.telephony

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
import ir.shahi.callnotes.MainActivity
import ir.shahi.callnotes.R
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.DailyTime
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.ReportFormatter
import ir.shahi.callnotes.core.ReportRange
import ir.shahi.callnotes.core.WeeklyTime
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.data.FollowUpRow
import ir.shahi.callnotes.phone.Permissions
import ir.shahi.callnotes.phone.TaskManager
import ir.shahi.callnotes.settings.ReminderTarget
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.widget.CallMindWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Follow-up reminders («یادآوری پیگیری») and the weekly report notification. */
class FollowUpNotifier(private val context: Context) {

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_FOLLOW_UP, "یادآوری پیگیری", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "پیگیری‌هایی که موعدشان امروز است"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WEEKLY, "گزارش هفته", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "خلاصهٔ تماس‌ها و یادداشت‌های هفته"
            }
        )
    }

    /** One notification per follow-up; with many, one summary instead. */
    @SuppressLint("MissingPermission")
    fun showDue(rows: List<FollowUpRow>, overdue: Int, withTaskManager: Boolean) {
        if (!Permissions.canNotify(context) || rows.isEmpty()) return
        if (rows.size > MAX_SINGLE) {
            showSummary(rows, overdue)
            return
        }
        rows.forEach { show(it, withTaskManager) }
    }

    @SuppressLint("MissingPermission")
    fun show(row: FollowUpRow, withTaskManager: Boolean) {
        if (!Permissions.canNotify(context)) return
        val id = notificationId(row.id)
        val who = row.displayName ?: Formats.phone(row.phone)
        val company = row.company?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        val open = PendingIntent.getActivity(
            context, id, MainActivity.editNoteIntent(context, row.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val done = PendingIntent.getBroadcast(
            context, id + 1,
            Intent(context, FollowUpActionReceiver::class.java)
                .setAction(FollowUpActionReceiver.ACTION_DONE)
                .putExtra(FollowUpActionReceiver.EXTRA_ID, row.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_FOLLOW_UP)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("پیگیری: $who$company")
            .setContentText(row.text.ifBlank { "پیگیری امروز" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(row.text.ifBlank { "پیگیری امروز" }))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "انجام شد", done)
        if (withTaskManager) {
            val send = PendingIntent.getActivity(
                context, id + 2, TaskManager.intent(context, row.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "ارسال به Task Manager", send)
        }
        NotificationManagerCompat.from(context).notify(id, builder.build())
    }

    @SuppressLint("MissingPermission")
    private fun showSummary(rows: List<FollowUpRow>, overdue: Int) {
        val title = PersianDigits.toPersian("${rows.size} پیگیری برای امروز")
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        rows.take(7).forEach { style.addLine((it.displayName ?: Formats.phone(it.phone)) + " — " + it.text.lineSequence().first()) }
        if (overdue > 0) style.setSummaryText(PersianDigits.toPersian("و $overdue پیگیری عقب‌افتاده"))
        val open = PendingIntent.getActivity(
            context, SUMMARY_ID, MainActivity.followUpsIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        NotificationManagerCompat.from(context).notify(
            SUMMARY_ID,
            NotificationCompat.Builder(context, CHANNEL_FOLLOW_UP)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setContentTitle(title)
                .setContentText(rows.take(3).joinToString("، ") { it.displayName ?: Formats.phone(it.phone) })
                .setStyle(style)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun showWeekly(summary: String) {
        if (!Permissions.canNotify(context)) return
        val open = PendingIntent.getActivity(
            context, WEEKLY_ID, MainActivity.reportIntent(context, "THIS_WEEK"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        NotificationManagerCompat.from(context).notify(
            WEEKLY_ID,
            NotificationCompat.Builder(context, CHANNEL_WEEKLY)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setContentTitle("گزارش هفته")
                .setContentText(summary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancel(noteId: Long) = NotificationManagerCompat.from(context).cancel(notificationId(noteId))

    companion object {
        const val CHANNEL_FOLLOW_UP = "follow_ups"
        const val CHANNEL_WEEKLY = "weekly_report"
        private const val MAX_SINGLE = 3
        private const val SUMMARY_ID = 1_999_999_998
        private const val WEEKLY_ID = 1_999_999_997

        /** Own id range: 1.5e9 + 4×id (after-call and call-back ids stay below). */
        fun notificationId(noteId: Long): Int = 1_500_000_000 + ((noteId % 100_000_000L) * 4).toInt() % 450_000_000
    }
}

/** «انجام شد» on a follow-up notification. */
class FollowUpActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DONE) return
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val c = context.appContainer
        c.followUpNotifier.cancel(id)
        val pending = goAsync()
        scope.launch {
            try {
                c.repository.notes.setFollowUpDone(id, true, System.currentTimeMillis())
                CallMindWidget.refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DONE = "ir.shahi.callnotes.FOLLOW_UP_DONE"
        const val EXTRA_ID = "id"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Daily, at the time chosen in settings (default 9:00): today's follow-ups. */
class FollowUpReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.appContainer
        val s = c.settings.current()
        runReminder(applicationContext)
        schedule(applicationContext, s.reminderHour, s.reminderMinute, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "follow-up-reminder"

        /** Shows today's reminders once per day (whichever run gets there first). */
        suspend fun runReminder(context: Context) {
            val c = context.appContainer
            val s = c.settings.current()
            val today = LocalDate.now().toEpochDay()
            if (!c.settings.claimFollowUpReminderDay(today)) return
            CallMindWidget.refresh(context)
            if (s.reminderTarget == ReminderTarget.TASK_MANAGER_ONLY) return
            val due = c.repository.notes.openFollowUpsUntil(today)
            val todays = due.filter { it.followUpDate == today }
            val overdue = due.size - todays.size
            if (todays.isEmpty()) return
            c.followUpNotifier.showDue(todays, overdue, withTaskManager = s.reminderTarget == ReminderTarget.BOTH)
            c.diagnostics.log(Diagnostics.NOTIFY, PersianDigits.toPersian("یادآوری پیگیری: ${todays.size} مورد امروز"))
        }

        fun schedule(context: Context, hour: Int, minute: Int, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            val now = System.currentTimeMillis()
            val delay = DailyTime.nextRun(now, hour, minute, ZoneId.systemDefault()) - now
            val request = OneTimeWorkRequestBuilder<FollowUpReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
        }

        /** After a restart or a missed run: if today's reminder time has passed, remind now. */
        suspend fun catchUpIfMissed(context: Context) {
            val s = context.appContainer.settings.current()
            val now = java.time.LocalTime.now()
            val due = now.hour > s.reminderHour || (now.hour == s.reminderHour && now.minute >= s.reminderMinute)
            if (due && s.lastFollowUpReminderDay < LocalDate.now().toEpochDay()) runReminder(context)
        }
    }
}

/** «گزارش هفته» at the day and time chosen in settings (default Thursday 20:00). */
class WeeklyReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.appContainer
        val s = c.settings.current()
        if (s.weeklyReportEnabled) {
            val report = c.reports.report(ReportRange.thisWeek(LocalDate.now().toEpochDay()))
            c.followUpNotifier.showWeekly(ReportFormatter.summaryLine(report))
            c.diagnostics.log(Diagnostics.NOTIFY, "گزارش هفته: " + ReportFormatter.summaryLine(report))
        }
        schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "weekly-report"

        suspend fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            val s = context.appContainer.settings.current()
            val wm = WorkManager.getInstance(context)
            if (!s.weeklyReportEnabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val now = System.currentTimeMillis()
            val delay = WeeklyTime.nextRun(now, s.weeklyReportDay, s.weeklyReportHour, s.weeklyReportMinute, ZoneId.systemDefault()) - now
            wm.enqueueUniqueWork(
                WORK_NAME, policy,
                OneTimeWorkRequestBuilder<WeeklyReportWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build(),
            )
        }
    }
}
