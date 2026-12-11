package ir.shahi.callnotes.overlay

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Optional «نقش شناسایی تماس» (Call Screening). Android only passes calls from numbers that are
 * not in the contacts to a screening app that is not the phone app, so this is an extra, earlier
 * trigger for the caller card; the phone-state broadcast covers every call. Every call is
 * allowed through unchanged: nothing is rejected, silenced or hidden from the call log.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class CallerScreeningService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        // Answer first: the call must never wait on the app.
        respondToCall(details, CallResponse.Builder().build())
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        val number = details.handle?.schemeSpecificPart ?: return
        val app = applicationContext
        scope.launch { runCatching { CallerCard.show(app, number, incoming = true, source = "نقش شناسایی تماس") } }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

object ScreeningRole {
    /** False below Android 10, where the role does not exist. */
    fun available(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            context.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true

    fun held(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true

    fun requestIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java)?.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
        else null
}
