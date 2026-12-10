package ir.shahi.callnotes.phone

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognizerIntent
import ir.shahi.callnotes.core.PhoneNumbers

object ContactIntents {
    /**
     * Opens Android's own "new contact" form, pre-filled. Needs no WRITE_CONTACTS: the user
     * confirms and saves in the system form.
     */
    fun insert(number: String, name: String?, company: String?, jobTitle: String?): Intent {
        val normalized = PhoneNumbers.normalize(number)
        val dial = if (PhoneNumbers.isIranian(normalized)) "0" + normalized.substring(3) else number
        return Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.PHONE, dial)
            if (!name.isNullOrBlank()) putExtra(ContactsContract.Intents.Insert.NAME, name)
            if (!company.isNullOrBlank()) putExtra(ContactsContract.Intents.Insert.COMPANY, company)
            if (!jobTitle.isNullOrBlank()) putExtra(ContactsContract.Intents.Insert.JOB_TITLE, jobTitle)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun dial(number: String): Intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
}

object BatteryIntents {
    fun isIgnoringOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** The system dialog "let this app run in the background?" for this app. */
    @SuppressLint("BatteryLife") // sideloaded personal app whose core feature runs after calls
    fun requestIgnore(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))

    /** This app's page in system settings (for autostart, permissions, battery). */
    fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
}

object Dictation {
    fun intent(language: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "بگویید…")
    }

    /** True when some app can handle the speech recognition intent. */
    fun isAvailable(context: Context): Boolean =
        context.packageManager.queryIntentActivities(intent("fa-IR"), 0).isNotEmpty()
}
