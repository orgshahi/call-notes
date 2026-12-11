package ir.shahi.callnotes.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ir.shahi.callnotes.AppContainer
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CallEndDetector
import ir.shahi.callnotes.core.CatchUpPlanner
import ir.shahi.callnotes.core.CatchUpSource
import ir.shahi.callnotes.core.DetectorState
import ir.shahi.callnotes.core.LineState
import ir.shahi.callnotes.core.NotificationPolicy
import ir.shahi.callnotes.core.NotifyAction
import ir.shahi.callnotes.core.PendingCall
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.phone.Permissions
import ir.shahi.callnotes.overlay.OverlayWindows
import ir.shahi.callnotes.overlay.QuickNoteWindow
import ir.shahi.callnotes.widget.CallMindWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * The safety net. Imports every new call log row (not just the last one), then shows the
 * notifications of every call still marked pending. Each call is claimed once in the database
 * before it is notified, so the end-of-call receiver, the 15-minute worker, app open and boot can
 * all run this without a notification ever appearing twice.
 */
class CallCatchUp(private val context: Context, private val container: AppContainer) {

    private val lock = Mutex()

    /** Returns how many notifications were shown. */
    suspend fun run(source: CatchUpSource): Int = withContext(Dispatchers.IO) {
        lock.withLock { runLocked(source) }
    }

    private suspend fun runLocked(source: CatchUpSource): Int {
        val diag = container.diagnostics
        if (!Permissions.canReadCallLog(context)) {
            if (source == CatchUpSource.AFTER_CALL) diag.log(Diagnostics.ERROR, "اجازهٔ خواندن گزارش تماس داده نشده")
            return 0
        }
        if (CatchUpPlanner.shouldDefer(source, currentLineState())) {
            diag.log(Diagnostics.CATCH_UP, "${source.label()}: تماس در جریان است؛ بعد از پایانش بررسی می‌شود")
            return 0
        }
        val repo = container.repository
        repo.sync()
        CallMindWidget.refresh(context)

        val calls = repo.calls.pendingNotify()
        if (calls.isEmpty()) return 0
        val settings = container.settings.current()
        val byId = calls.associateBy { it.id }
        val persons = calls.map { it.phone }.distinct().associateWith { repo.persons.get(it) }
        val pending = calls.map { call ->
            PendingCall(
                callId = call.id,
                direction = call.direction,
                startTime = call.startTime,
                durationSeconds = call.durationSeconds,
                callbackItemId = if (call.direction == CallDirection.MISSED) repo.callbacks.openForCall(call.id)?.id else null,
                afterCallWanted = NotificationPolicy.shouldNotify(
                    direction = call.direction,
                    durationSeconds = call.durationSeconds,
                    normalizedNumber = call.phone,
                    isInContacts = persons[call.phone]?.isInContacts == true,
                    rules = settings.notifyRules,
                ),
            )
        }
        val plan = CatchUpPlanner.plan(pending, System.currentTimeMillis())
        val claimed = mutableListOf<Long>()
        val shown = CatchUpPlanner.execute(
            plan,
            claim = { id -> (repo.calls.claimNotify(id) == 1).also { if (it) claimed += id } },
            show = { item ->
                val call = byId.getValue(item.callId)
                val who = PhoneNumbers.display(call.phone)
                when (item.action) {
                    NotifyAction.AFTER_CALL -> {
                        container.notifier.showAfterCall(call, persons[call.phone])
                        if (source == CatchUpSource.AFTER_CALL && settings.floatingAfterCall && OverlayWindows.canDraw(context)) {
                            QuickNoteWindow.show(context, call, persons[call.phone])
                        }
                        diag.log(Diagnostics.NOTIFY, "اعلان یادداشت: $who (${call.direction.persianLabel()})")
                    }
                    NotifyAction.CALLBACK -> {
                        val itemId = pending.first { it.callId == item.callId }.callbackItemId!!
                        repo.callbacks.row(itemId)?.let { container.callbackNotifier.show(it) }
                        diag.log(Diagnostics.NOTIFY, "اعلان باید زنگ بزنم: $who")
                    }
                    else -> Unit
                }
            },
        )

        // Explain the calls that were recorded without a notification.
        for (item in plan) {
            if (item.callId !in claimed) continue
            val call = byId.getValue(item.callId)
            val who = PhoneNumbers.display(call.phone)
            when {
                item.action == NotifyAction.TOO_OLD -> diag.log(
                    Diagnostics.CATCH_UP,
                    "تماس $who (${call.direction.persianLabel()}) دیر پیدا شد؛ فقط ثبت شد، بدون اعلان",
                )
                item.action == NotifyAction.NONE && call.direction != CallDirection.MISSED -> diag.log(
                    Diagnostics.NOTIFY,
                    PersianDigits.toPersian("بدون اعلان یادداشت: $who (${call.durationSeconds} ثانیه؛ طبق تنظیمات)"),
                )
            }
        }
        if (source != CatchUpSource.AFTER_CALL && claimed.isNotEmpty()) {
            diag.log(
                Diagnostics.CATCH_UP,
                PersianDigits.toPersian("${source.label()}: ${claimed.size} تماس جاافتاده ثبت شد، ${shown.size} اعلان"),
            )
        }
        CallMindWidget.refresh(context)
        return shown.size
    }

    /** Line state as the receiver last saw it; a state left over from long ago counts as idle. */
    private fun currentLineState(): LineState {
        val s = DetectorStore(context).load()
        val started = s.callStartedAt ?: return s.last
        return if (System.currentTimeMillis() - started > CallEndDetector.STALE_AFTER_MILLIS) LineState.IDLE else s.last
    }
}

internal fun CatchUpSource.label(): String = when (this) {
    CatchUpSource.AFTER_CALL -> "پایان تماس"
    CatchUpSource.PERIODIC -> "بررسی ۱۵ دقیقه‌ای"
    CatchUpSource.APP_OPEN -> "باز شدن اپ"
    CatchUpSource.BOOT -> "روشن شدن گوشی"
    CatchUpSource.UPDATE -> "به‌روزرسانی اپ"
    CatchUpSource.SUMMARY -> "جمع‌بندی روزانه"
}

/** Runs the safety net: every 15 minutes, and once after boot or an app update. */
class CatchUpWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val source = runCatching { CatchUpSource.valueOf(inputData.getString(KEY_SOURCE) ?: "") }
            .getOrDefault(CatchUpSource.PERIODIC)
        val container = applicationContext.appContainer
        runCatching { container.catchUp.run(source) }
            .onFailure { container.diagnostics.log(Diagnostics.ERROR, "${source.label()}: ${it.message}") }
        return Result.success()
    }

    companion object {
        private const val KEY_SOURCE = "source"
        private const val PERIODIC_NAME = "catch-up-periodic"

        /** Every 15 minutes (the shortest period Android allows). KEEP: never reset the timer. */
        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<CatchUpWorker>(15, TimeUnit.MINUTES)
                .setInputData(workDataOf(KEY_SOURCE to CatchUpSource.PERIODIC.name))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun runOnce(context: Context, source: CatchUpSource) {
            val request = OneTimeWorkRequestBuilder<CatchUpWorker>()
                .setInputData(workDataOf(KEY_SOURCE to source.name))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("catch-up-${source.name}", ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** After the phone restarts (or the app is updated): finds calls made meanwhile. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val source = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> CatchUpSource.BOOT
            Intent.ACTION_MY_PACKAGE_REPLACED -> CatchUpSource.UPDATE
            else -> return
        }
        // A call cannot survive a restart: forget any half-finished line state.
        if (source == CatchUpSource.BOOT) DetectorStore(context).save(DetectorState())
        CatchUpWorker.schedulePeriodic(context)
        CatchUpWorker.runOnce(context, source)
    }
}
