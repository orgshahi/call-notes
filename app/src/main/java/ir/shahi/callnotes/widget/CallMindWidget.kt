package ir.shahi.callnotes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import ir.shahi.callnotes.MainActivity
import ir.shahi.callnotes.R
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.Jalali
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.RangeKind
import ir.shahi.callnotes.core.ReportRange
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Home-screen widget: today's (and overdue) follow-ups, «باید زنگ بزنم», and this week's calls
 * without a note. With the app lock on, it shows counts only, never names or note text.
 */
class CallMindWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                update(context)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Redraws every placed widget. Safe to call often and from anywhere. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            scope.launch { runCatching { update(app) } }
        }

        private suspend fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CallMindWidget::class.java))
            if (ids.isEmpty()) return
            val views = build(context)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private suspend fun build(context: Context): RemoteViews {
            val c = context.appContainer
            val settings = c.settings.current()
            val private = settings.lockEnabled
            val today = LocalDate.now(ZoneId.systemDefault()).toEpochDay()
            val followUps = c.repository.notes.openFollowUpsUntil(today)
            val callbacks = c.repository.callbacks.open()
            val weekStart = ReportRange.thisWeek(today).fromDay
            val since = LocalDate.ofEpochDay(weekStart).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val withoutNotes = c.repository.calls.countWithoutNotesSince(since)

            val v = RemoteViews(context.packageName, R.layout.widget_callmind)
            val j = Jalali.fromEpochDay(today)
            v.setTextViewText(R.id.widget_date, PersianDigits.toPersian("${j.day} ${Jalali.MONTH_NAMES[j.month - 1]}"))

            val overdue = followUps.count { it.followUpDate < today }
            v.setTextViewText(
                R.id.followups_title,
                PersianDigits.toPersian(
                    "پیگیری‌های امروز: ${followUps.size - overdue}" + if (overdue > 0) " · عقب‌افتاده: $overdue" else ""
                ),
            )
            lines(v, "followups", if (private) emptyList() else followUps.map {
                "• " + (it.displayName ?: Formats.phone(it.phone)) + " — " + it.text.lineSequence().firstOrNull().orEmpty().ifBlank { "پیگیری" }
            }, followUps.isEmpty() && !private, "موردی نیست")

            v.setTextViewText(R.id.callbacks_title, PersianDigits.toPersian("باید زنگ بزنم: ${callbacks.size}"))
            lines(v, "callbacks", if (private) emptyList() else callbacks.map {
                val count = if (it.missedCount > 1) PersianDigits.toPersian(" (${it.missedCount} بار)") else ""
                "• " + (it.displayName ?: Formats.phone(it.phone)) + count
            }, callbacks.isEmpty() && !private, "موردی نیست")

            v.setTextViewText(R.id.nonotes, PersianDigits.toPersian("تماس‌های بدون یادداشت این هفته: $withoutNotes"))

            v.setOnClickPendingIntent(R.id.widget_root, activity(context, 0, Intent(context, MainActivity::class.java)))
            v.setOnClickPendingIntent(R.id.followups_section, activity(context, 1, MainActivity.followUpsIntent(context)))
            v.setOnClickPendingIntent(R.id.callbacks_section, activity(context, 2, MainActivity.openCallbacksIntent(context)))
            v.setOnClickPendingIntent(R.id.nonotes, activity(context, 3, MainActivity.reportIntent(context, RangeKind.THIS_WEEK.name)))
            return v
        }

        private fun lines(v: RemoteViews, prefix: String, items: List<String>, showEmpty: Boolean, empty: String) {
            val ids = when (prefix) {
                "followups" -> intArrayOf(R.id.followups_line1, R.id.followups_line2, R.id.followups_line3)
                else -> intArrayOf(R.id.callbacks_line1, R.id.callbacks_line2, R.id.callbacks_line3)
            }
            val shown = when {
                items.isEmpty() && showEmpty -> listOf(empty)
                items.size > ids.size -> items.take(ids.size - 1) + PersianDigits.toPersian("و ${items.size - ids.size + 1} مورد دیگر…")
                else -> items
            }
            ids.forEachIndexed { i, id ->
                val text = shown.getOrNull(i)
                v.setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
                if (text != null) v.setTextViewText(id, text)
            }
        }

        private fun activity(context: Context, code: Int, intent: Intent): PendingIntent =
            PendingIntent.getActivity(
                context, 9_000 + code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}
