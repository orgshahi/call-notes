package ir.shahi.callnotes.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import ir.shahi.callnotes.core.CallLogRow
import ir.shahi.callnotes.core.PhoneNumbers

object Permissions {
    fun has(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun canReadCallLog(context: Context) = has(context, Manifest.permission.READ_CALL_LOG)
    fun canReadContacts(context: Context) = has(context, Manifest.permission.READ_CONTACTS)
    fun canReadPhoneState(context: Context) = has(context, Manifest.permission.READ_PHONE_STATE)

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || has(context, Manifest.permission.POST_NOTIFICATIONS)

    /** What automatic call capture needs. Notifications are requested together with them. */
    fun callCapturePermissions(): Array<String> = buildList {
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    fun hasCallCapture(context: Context): Boolean =
        canReadCallLog(context) && canReadPhoneState(context) && canReadContacts(context) && canNotify(context)
}

/** Reads the phone's call log. Every function returns empty results without permission. */
class CallLogSource(private val context: Context) {

    private val projection = arrayOf(
        CallLog.Calls._ID,
        CallLog.Calls.NUMBER,
        CallLog.Calls.TYPE,
        CallLog.Calls.DATE,
        CallLog.Calls.DURATION,
    )

    /** Rows with `_ID` greater than [afterId], oldest first. */
    fun rowsAfter(afterId: Long): List<CallLogRow> =
        query("${CallLog.Calls._ID} > ?", arrayOf(afterId.toString()), "${CallLog.Calls._ID} ASC")

    /** Rows that started at or after [sinceMillis], newest first. */
    fun rowsSince(sinceMillis: Long): List<CallLogRow> =
        query("${CallLog.Calls.DATE} >= ?", arrayOf(sinceMillis.toString()), "${CallLog.Calls.DATE} DESC")

    private fun query(selection: String, args: Array<String>, order: String): List<CallLogRow> {
        if (!Permissions.canReadCallLog(context)) return emptyList()
        val rows = mutableListOf<CallLogRow>()
        runCatching {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, projection, selection, args, order)?.use { c ->
                val iId = c.getColumnIndexOrThrow(CallLog.Calls._ID)
                val iNum = c.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val iType = c.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                val iDate = c.getColumnIndexOrThrow(CallLog.Calls.DATE)
                val iDur = c.getColumnIndexOrThrow(CallLog.Calls.DURATION)
                while (c.moveToNext()) {
                    rows += CallLogRow(
                        id = c.getLong(iId),
                        rawNumber = c.getString(iNum),
                        type = c.getInt(iType),
                        date = c.getLong(iDate),
                        durationSeconds = c.getLong(iDur),
                    )
                }
            }
        }
        return rows
    }
}

/** Reads names from the phone's contacts. Returns nothing without permission. */
class ContactsSource(private val context: Context) {

    /**
     * Every contact phone number (normalized) mapped to its display name, in one query.
     * Null when the app may not read contacts (so cached names are kept, not cleared).
     */
    fun allNames(): Map<String, String>? {
        if (!Permissions.canReadContacts(context)) return null
        val map = HashMap<String, String>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val number = PhoneNumbers.normalize(c.getString(0))
                    val name = c.getString(1)
                    if (number.isNotEmpty() && !name.isNullOrBlank()) map.putIfAbsent(number, name)
                }
            }
        }
        return map
    }
}
