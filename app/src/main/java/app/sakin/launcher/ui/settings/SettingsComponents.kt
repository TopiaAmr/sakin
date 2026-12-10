package app.sakin.launcher.ui.settings

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sakin.launcher.ui.SakinDark

val LocalSettingsPalette = staticCompositionLocalOf { settingsPalette(SakinDark) }

/** Text styles of the Settings page. Never below 14 sp. */
object SettingsText {
    fun title(p: SettingsPalette) = TextStyle(fontSize = 16.sp, color = p.ink)
    fun sub(p: SettingsPalette) = TextStyle(fontSize = 14.sp, color = p.inkSoft)
    fun value(p: SettingsPalette) = TextStyle(fontSize = 14.sp, color = p.inkSoft)
    fun link(p: SettingsPalette) = TextStyle(fontSize = 14.sp, color = p.accent, fontWeight = FontWeight.Medium)
    fun heading(p: SettingsPalette) = TextStyle(fontSize = 14.sp, color = p.accent, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
}

/** A section title. */
@Composable
fun SettingsHeading(text: String) {
    val p = LocalSettingsPalette.current
    Text(
        text.uppercase(), style = SettingsText.heading(p),
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 28.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** The grouped card, like the Inbox's: rounded glass with a thin border; rows inside are separated by [CardDivider]. */
@Composable
fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSettingsPalette.current
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.cardStroke, shape), content = content)
}

@Composable
fun CardDivider() {
    val p = LocalSettingsPalette.current
    Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(p.cardStroke))
}

/** A row with a [Switch]; the whole row is the toggle. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, enabled: Boolean = true) {
    val p = LocalSettingsPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).alpha(if (enabled) 1f else 0.5f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = SettingsText.title(p))
            if (subtitle != null) Text(subtitle, style = SettingsText.sub(p))
        }
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.switchThumbOn, checkedTrackColor = p.switchTrackOn, checkedBorderColor = p.switchTrackOn,
                uncheckedThumbColor = p.switchThumbOff, uncheckedTrackColor = Color.Transparent, uncheckedBorderColor = p.switchOutlineOff,
                disabledCheckedThumbColor = p.switchThumbOn, disabledCheckedTrackColor = p.switchTrackOn, disabledCheckedBorderColor = p.switchTrackOn,
                disabledUncheckedThumbColor = p.switchThumbOff, disabledUncheckedTrackColor = Color.Transparent,
                disabledUncheckedBorderColor = p.switchOutlineOff,
            ),
        )
    }
}

/** A row that shows a title with a status or a hint under it; tapping it runs [onClick] (when given). */
@Composable
fun InfoRow(
    title: String, subtitle: String? = null, trailing: String? = null, linkStyle: Boolean = false,
    destructive: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val p = LocalSettingsPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = if (trailing != null) 12.dp else 0.dp)) {
            Text(title, style = SettingsText.title(p).copy(color = if (destructive) p.destructive else p.ink))
            if (subtitle != null) Text(subtitle, style = if (linkStyle) SettingsText.link(p) else SettingsText.sub(p))
        }
        if (trailing != null) Text(trailing, style = SettingsText.value(p))
    }
}

/** A filled button for the card's main action. At least 48 dp tall. */
@Composable
fun PrimaryButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSettingsPalette.current
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(p.primaryFill)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = TextStyle(fontSize = 16.sp, color = p.onPrimary, fontWeight = FontWeight.Medium)) }
}

/** An outlined button for the secondary action next to a [PrimaryButton]. */
@Composable
fun SecondaryButton(label: String, modifier: Modifier = Modifier, destructive: Boolean = false, onClick: () -> Unit) {
    val p = LocalSettingsPalette.current
    val color = if (destructive) p.destructive else p.ink
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, color, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = TextStyle(fontSize = 16.sp, color = color, fontWeight = FontWeight.Medium)) }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Opens Sakin's page in the phone's own Settings (where every permission can be changed). */
fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** The permissions the Privacy list and the feature rows report on. */
enum class Perm(val label: String, val permission: String?) {
    SMS("SMS (Expenses)", Manifest.permission.READ_SMS),
    CONTACTS("Contacts (Search)", Manifest.permission.READ_CONTACTS),
    CALENDAR("Calendar (Next meeting)", Manifest.permission.READ_CALENDAR),
    MICROPHONE("Microphone (Voice capture)", Manifest.permission.RECORD_AUDIO),
    // Before Android 13 there is no runtime permission: only whether the app's notifications are switched on.
    NOTIFICATIONS("Notifications", if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null);

    fun granted(context: Context): Boolean =
        if (this == NOTIFICATIONS) context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        else context.checkSelfPermission(permission!!) == PackageManager.PERMISSION_GRANTED
}

/**
 * A permission row: "Allowed" or "Not allowed". Tapping when not allowed asks for it (the system dialog); if Android will
 * not show the dialog any more, or [alwaysOpenSettings] is set (the Privacy list), it opens Sakin's page in the phone's
 * Settings. [tick] changes when the screen comes back, so the answer is read again.
 */
@Composable
fun PermissionRow(perm: Perm, tick: Int, title: String = perm.label, alwaysOpenSettings: Boolean = false) {
    val context = LocalContext.current
    var granted by remember(tick) { mutableStateOf(perm.granted(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        // Denied and Android won't ask again: only the phone's own Settings can allow it now.
        if (!ok && context.findActivity()?.shouldShowRequestPermissionRationale(perm.permission ?: "") == false) openAppSettings(context)
    }
    InfoRow(
        title = title,
        subtitle = when {
            alwaysOpenSettings -> "Tap to change it in the phone's settings"
            granted -> "Allowed"
            else -> "Not allowed. Tap to allow →"
        },
        linkStyle = !granted && !alwaysOpenSettings,
        trailing = if (alwaysOpenSettings) (if (granted) "Granted" else "Denied") else null,
        onClick = {
            when {
                alwaysOpenSettings || granted -> openAppSettings(context)
                perm.permission == null -> runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                else -> launcher.launch(perm.permission)
            }
        },
    )
}
