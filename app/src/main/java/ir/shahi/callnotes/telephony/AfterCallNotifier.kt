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
import ir.shahi.callnotes.MainActivity
import ir.shahi.callnotes.R
import ir.shahi.callnotes.data.CallEntity
import ir.shahi.callnotes.data.PersonEntity
import ir.shahi.callnotes.phone.ContactIntents
import ir.shahi.callnotes.phone.Permissions
import ir.shahi.callnotes.ui.Formats

/** The "call with X — write a note" notification. */
class AfterCallNotifier(private val context: Context) {

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AFTER_CALL, "یادداشت بعد از تماس", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "اعلانی که بعد از پایان هر تماس برای ثبت یادداشت می‌آید"
            }
        )
    }

    @SuppressLint("MissingPermission") // checked with Permissions.canNotify
    fun showAfterCall(call: CallEntity, person: PersonEntity?) {
        if (!Permissions.canNotify(context)) return
        val id = notificationId(call.id)
        val who = person?.displayName ?: Formats.phone(call.phone)
        val company = person?.company?.let { " ($it)" } ?: ""
        val detail = buildString {
            append(call.direction.persianLabel())
            if (call.durationSeconds > 0) append(" · ").append(Formats.duration(call.durationSeconds))
            append(" — یادداشت بگذارید")
        }

        val openNote = PendingIntent.getActivity(
            context, id,
            MainActivity.openNoteIntent(context, call.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getBroadcast(
            context, id,
            Intent(context, NotificationActionReceiver::class.java)
                .setAction(NotificationActionReceiver.ACTION_DISMISS)
                .putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_AFTER_CALL)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("تماس با $who$company")
            .setContentText(detail)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setWhen(call.startTime)
            .setContentIntent(openNote)
            .addAction(0, "یادداشت", openNote)
            .addAction(0, "بی‌خیال", dismiss)

        if (person?.isInContacts != true && call.phone.isNotEmpty()) {
            val addContact = PendingIntent.getActivity(
                context, id + 1,
                ContactIntents.insert(call.rawNumber ?: call.phone, person?.customName, person?.company, person?.jobTitle),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "افزودن به مخاطبین", addContact)
        }

        NotificationManagerCompat.from(context).notify(id, builder.build())
    }

    fun cancelForCall(callId: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(callId))
    }

    companion object {
        const val CHANNEL_AFTER_CALL = "after_call"

        /** Even ids for after-call notifications (odd ids are used by their "add contact" intents). */
        fun notificationId(callId: Long): Int = ((callId % 500_000_000L) * 2).toInt()
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_DISMISS) {
            val id = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
            if (id >= 0) NotificationManagerCompat.from(context).cancel(id)
        }
    }

    companion object {
        const val ACTION_DISMISS = "ir.shahi.callnotes.DISMISS"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
