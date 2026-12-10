package ir.shahi.callnotes.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import ir.shahi.callnotes.phone.BatteryIntents
import ir.shahi.callnotes.phone.Permissions

/**
 * Explains, in Persian, why automatic call capture needs its permissions, and asks for them.
 * Without them the app still works for manual notes.
 */
@Composable
fun CallCapturePermissionCard(onChanged: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        asked = true
        val activity = context.findActivity()
        // Denied and Android will not ask again: only the settings page can grant it now.
        blocked = result.any { (perm, granted) ->
            !granted && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
        }
        onChanged()
    }

    InfoCard(modifier) {
        Text("ثبت خودکار تماس‌ها", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "برای اینکه بعد از هر تماس اعلان «یادداشت بگذارید» بیاید، اپ این دسترسی‌ها را لازم دارد:",
            style = MaterialTheme.typography.bodyMedium,
        )
        Bullet("گزارش تماس‌ها: شماره، نوع، زمان و مدت تماس")
        Bullet("وضعیت تلفن: فهمیدن لحظهٔ پایان تماس")
        Bullet("مخاطبین: نشان دادن نام افراد")
        Bullet("اعلان‌ها: نشان دادن اعلان بعد از تماس")
        Text(
            "همهٔ اطلاعات فقط روی همین گوشی می‌ماند؛ اپ به اینترنت دسترسی ندارد. بدون این دسترسی‌ها هم می‌توانید یادداشت دستی ثبت کنید.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (blocked) {
                Button(onClick = { context.startActivity(BatteryIntents.appDetails(context)) }) {
                    Text("باز کردن تنظیمات اپ")
                }
            } else {
                Button(onClick = { launcher.launch(Permissions.callCapturePermissions()) }) {
                    Text(if (asked) "دوباره درخواست کن" else "اجازه می‌دهم")
                }
            }
        }
        if (blocked) {
            Text(
                "اندروید دیگر این پنجره را نشان نمی‌دهد. در تنظیمات اپ، بخش «مجوزها»، دسترسی‌های بالا را روشن کنید.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Guide for turning off battery optimization, so the after-call notification is not blocked. */
@Composable
fun BatteryOptimizationCard(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    InfoCard(modifier) {
        Text("اعلان بعد از تماس همیشه برسد", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "بعضی گوشی‌ها (به‌خصوص شیائومی و سامسونگ) برای صرفه‌جویی در باتری، اپ‌های بسته را متوقف می‌کنند و اعلان بعد از تماس نمی‌آید.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Bullet("دکمهٔ زیر را بزنید و «اجازه دادن» را انتخاب کنید.")
        Bullet("شیائومی: تنظیمات اپ ← «ذخیرهٔ باتری» را روی «بدون محدودیت» بگذارید و «شروع خودکار» (Autostart) را روشن کنید.")
        Bullet("سامسونگ: تنظیمات اپ ← باتری ← «بدون محدودیت»؛ و اپ را از فهرست «اپ‌های در خواب» خارج کنید.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                runCatching { context.startActivity(BatteryIntents.requestIgnore(context)) }
                    .onFailure { context.startActivity(BatteryIntents.appDetails(context)) }
            }) { Text("خاموش کردن بهینه‌سازی") }
            TextButton(onClick = { context.startActivity(BatteryIntents.appDetails(context)) }) {
                Text("تنظیمات اپ")
            }
            TextButton(onClick = onDismiss) { Text("بعداً") }
        }
    }
}

@Composable
private fun InfoCard(modifier: Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Bullet(text: String) {
    Text("•  $text", style = MaterialTheme.typography.bodyMedium)
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
