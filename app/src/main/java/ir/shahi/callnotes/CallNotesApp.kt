package ir.shahi.callnotes

import android.app.Application
import android.content.Context
import ir.shahi.callnotes.data.AppDatabase
import ir.shahi.callnotes.data.CallRepository
import ir.shahi.callnotes.phone.CallLogSource
import ir.shahi.callnotes.phone.ContactsSource
import ir.shahi.callnotes.settings.SettingsRepository
import ir.shahi.callnotes.telephony.AfterCallNotifier

/** Hand-wired dependencies, created once per process. */
class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.create(context)
    val settings = SettingsRepository(context)
    val repository = CallRepository(database, CallLogSource(context), ContactsSource(context))
    val notifier = AfterCallNotifier(context)
}

class CallNotesApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as CallNotesApp).container
