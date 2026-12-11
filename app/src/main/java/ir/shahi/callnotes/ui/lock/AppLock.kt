package ir.shahi.callnotes.ui.lock

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * «قفل اپ»: fingerprint (or face) or the phone's own screen lock (PIN, pattern, password).
 * The app locks when it starts and when it has been in the background for a minute.
 */
object AppLock {
    private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    private const val GRACE_MILLIS = 60_000L

    /** When the app last went to the background; survives activity re-creation, not the process. */
    private var backgroundSince: Long? = null
    private var unlocked = false

    /** A prompt is on screen; the screen-lock prompt is its own activity, so ours stops meanwhile. */
    var prompting = false
        private set

    /** Whether the phone can verify the user at all (a screen lock must be set). */
    fun canUse(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    fun onBackground() {
        if (prompting) return
        backgroundSince = System.currentTimeMillis()
    }

    /** Whether the content must be hidden now. */
    fun needsUnlock(context: Context, enabled: Boolean): Boolean {
        if (!enabled || !canUse(context)) return false
        val since = backgroundSince
        if (unlocked && since != null && System.currentTimeMillis() - since >= GRACE_MILLIS) unlocked = false
        backgroundSince = null
        return !unlocked
    }

    fun markUnlocked() {
        unlocked = true
    }

    fun prompt(activity: FragmentActivity, onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    prompting = false
                    markUnlocked()
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    prompting = false
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("باز کردن CallMind")
            .setSubtitle("با اثر انگشت یا قفل صفحهٔ گوشی")
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        if (prompting) return
        prompting = runCatching { prompt.authenticate(info) }.isSuccess
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text("CallMind قفل است", style = MaterialTheme.typography.titleLarge)
            Text(
                "برای دیدن یادداشت‌ها با اثر انگشت یا قفل صفحهٔ گوشی وارد شوید.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onUnlock) { Text("باز کردن قفل") }
        }
    }
}
