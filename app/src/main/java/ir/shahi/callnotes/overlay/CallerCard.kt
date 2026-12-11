package ir.shahi.callnotes.overlay

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ir.shahi.callnotes.MainActivity
import ir.shahi.callnotes.R
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.phone.Permissions
import ir.shahi.callnotes.ui.Formats

/** What the app knows about a number, for the card shown while it rings or dials. */
data class CallerInfo(
    val phone: String,
    val incoming: Boolean,
    val name: String?,
    val jobTitle: String?,
    val company: String?,
    val lastNote: String?,
    val lastNoteAt: Long?,
    val followUpText: String?,
    val followUpDay: Long?,
    val openCallbacks: Int,
    val calls: Int,
) {
    val title: String get() = name ?: Formats.phone(phone)

    val work: String
        get() = listOfNotNull(jobTitle?.takeIf { it.isNotBlank() }, company?.takeIf { it.isNotBlank() }).joinToString("، ")

    val heading: String get() = if (incoming) "تماس ورودی" else "تماس خروجی"
}

/**
 * «شناسایی تماس»: while a call rings (incoming, also waiting calls) or dials (outgoing), shows
 * what the app knows about the number: name or saved identity, company, last note and open
 * follow-up. A floating card when «نمایش روی برنامه‌های دیگر» is allowed, otherwise a
 * high-priority notification. Never touches the call itself.
 */
object CallerCard {
    private const val CHANNEL = "caller_card"
    private const val NOTIFICATION_ID = 1_999_999_991
    private const val DEDUPE_MILLIS = 60_000L

    private var lastPhone: String? = null
    private var lastAt = 0L

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "کارت تماس", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "هنگام زنگ خوردن یا شماره‌گیری: آخرین یادداشت و پیگیری باز این شخص"
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    /** [raw] is the number as Android gave it. [source] is only for the troubleshooting log. */
    suspend fun show(context: Context, raw: String?, incoming: Boolean, source: String) {
        val c = context.appContainer
        if (!c.settings.current().callerCardEnabled) return
        val phone = PhoneNumbers.normalize(raw.orEmpty())
        if (phone.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (phone == lastPhone && now - lastAt < DEDUPE_MILLIS) return
            lastPhone = phone
            lastAt = now
        }
        val info = lookup(context, phone, incoming)
        val who = PhoneNumbers.display(phone)
        if (info == null) {
            c.diagnostics.log(Diagnostics.NOTIFY, "کارت تماس: از $who چیزی ثبت نشده؛ کارتی نشان داده نشد ($source)")
            return
        }
        if (OverlayWindows.canDraw(context)) {
            OverlayWindows.show(context, OverlayWindows.Slot.CALLER_CARD, focusable = false) { controls ->
                CardContent(info, controls, onOpen = {
                    controls.close()
                    runCatching { context.startActivity(MainActivity.personIntent(context, phone)) }
                })
            }
            c.diagnostics.log(Diagnostics.NOTIFY, "کارت تماس (پنجرهٔ شناور): $who ($source)")
        } else {
            notify(context, info)
            c.diagnostics.log(Diagnostics.NOTIFY, "کارت تماس (اعلان): $who ($source)")
        }
    }

    /** The call ended: the card goes away. */
    fun dismiss(context: Context) {
        OverlayWindows.remove(context, OverlayWindows.Slot.CALLER_CARD)
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        synchronized(this) { lastPhone = null }
    }

    /** Null when the app has nothing of its own about the number (no card, to avoid noise). */
    private suspend fun lookup(context: Context, phone: String, incoming: Boolean): CallerInfo? {
        val repo = context.appContainer.repository
        val person = repo.persons.get(phone)
        val lastNote = repo.notes.lastFor(phone)
        val followUp = repo.notes.openFollowUpFor(phone)
        val callback = repo.callbacks.openFor(phone)
        val known = lastNote != null || followUp != null || callback != null ||
            !person?.customName.isNullOrBlank() || !person?.company.isNullOrBlank() || !person?.jobTitle.isNullOrBlank()
        if (!known) return null
        return CallerInfo(
            phone = phone,
            incoming = incoming,
            name = person?.displayName,
            jobTitle = person?.jobTitle,
            company = person?.company,
            lastNote = lastNote?.text?.takeIf { it.isNotBlank() },
            lastNoteAt = lastNote?.createdAt,
            // Same note as the last one: show its text once, with the follow-up date only.
            followUpText = followUp?.text?.takeIf { followUp.id != lastNote?.id },
            followUpDay = followUp?.followUpDate,
            openCallbacks = callback?.missedCount ?: 0,
            calls = repo.calls.countFor(phone),
        )
    }

    private fun details(info: CallerInfo): List<String> = buildList {
        info.lastNote?.let { text ->
            val at = info.lastNoteAt?.let { " (" + Formats.dateTime(it, ir.shahi.callnotes.settings.CalendarKind.SHAMSI) + ")" }.orEmpty()
            add("آخرین یادداشت$at: " + text.lineSequence().first().take(140))
        }
        info.followUpDay?.let { day ->
            val date = Formats.dayHeader(day, ir.shahi.callnotes.settings.CalendarKind.SHAMSI)
            val text = info.followUpText?.lineSequence()?.firstOrNull()?.take(100)
            add(if (text == null) "پیگیری باز: $date" else "پیگیری باز ($date): " + text.ifBlank { "پیگیری" })
        }
        if (info.openCallbacks > 0) add(PersianDigits.toPersian("در «باید زنگ بزنم»: ${info.openCallbacks} تماس بی‌پاسخ"))
    }

    @SuppressLint("MissingPermission")
    private fun notify(context: Context, info: CallerInfo) {
        if (!Permissions.canNotify(context)) return
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID, MainActivity.personIntent(context, info.phone),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val lines = details(info)
        val title = info.heading + ": " + info.title + info.work.takeIf { it.isNotEmpty() }?.let { " — $it" }.orEmpty()
        NotificationManagerCompat.from(context).notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setContentTitle(title)
                .setContentText(lines.firstOrNull() ?: "یادداشتی ثبت نشده")
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n").ifEmpty { "یادداشتی ثبت نشده" }))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(5 * 60_000L)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    @Composable
    private fun CardContent(info: CallerInfo, controls: OverlayControls, onOpen: () -> Unit) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> controls.dragBy(dy) } }
                .clickable(onClick = onOpen),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "CallMind · " + info.heading + PersianDigits.toPersian(if (info.calls > 0) " · ${info.calls} تماس قبلی" else ""),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(info.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (info.work.isNotEmpty()) Text(info.work, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    details(info).forEach { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                IconButton(onClick = controls.close) { Icon(Icons.Filled.Close, contentDescription = "بستن") }
            }
        }
    }
}
