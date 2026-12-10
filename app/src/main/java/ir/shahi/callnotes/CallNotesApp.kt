package ir.shahi.callnotes

import android.app.Application
import android.content.Context
import ir.shahi.callnotes.data.AppDatabase
import ir.shahi.callnotes.data.CallRepository
import ir.shahi.callnotes.phone.CallLogSource
import ir.shahi.callnotes.phone.ContactsSource
import ir.shahi.callnotes.settings.SettingsRepository
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.telephony.AfterCallNotifier
import ir.shahi.callnotes.telephony.CallbackNotifier
import ir.shahi.callnotes.telephony.CallbackSummaryWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-wired dependencies, created once per process. */
class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.create(context)
    val settings = SettingsRepository(context)
    val diagnostics = Diagnostics(database)
    val repository = CallRepository(database, CallLogSource(context), ContactsSource(context), settings, diagnostics)
    val notifier = AfterCallNotifier(context)
    val callbackNotifier = CallbackNotifier(context)

    /** App-wide background work that must outlive a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        // Items closed automatically (called back / answered) lose their notification.
        repository.onCallbacksClosed = { ids -> ids.forEach(callbackNotifier::cancel) }
    }
}

class CallNotesApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        container.callbackNotifier.createChannels()
        container.scope.launch {
            // Never let a scheduling problem crash the app at start.
            runCatching {
                val s = container.settings.current()
                CallbackSummaryWorker.schedule(this@CallNotesApp, s.callbackSummaryHour, s.callbackSummaryMinute)
            }.onFailure { container.diagnostics.log(Diagnostics.ERROR, "زمان‌بندی جمع‌بندی: ${it.message}") }
        }
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as CallNotesApp).container
