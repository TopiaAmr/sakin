package app.sakin.launcher.ui.settings

import android.os.Build
import android.provider.Settings
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sakin.launcher.items.Reminders
import app.sakin.launcher.search.RecentStore
import app.sakin.launcher.settings.GemmaModel
import app.sakin.launcher.settings.ModelState
import app.sakin.launcher.settings.SakinSettings
import app.sakin.launcher.settings.SettingsKeys
import app.sakin.launcher.settings.SettingsSection
import app.sakin.launcher.settings.Sizes
import app.sakin.launcher.settings.ThemeMode
import app.sakin.launcher.ui.LocalSakinBase

/** The full-screen Settings page. [section] is where to scroll to when it opens; [onClose] is the back arrow. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(section: SettingsSection?, onClose: () -> Unit) {
    val context = LocalContext.current
    val p = settingsPalette(LocalSakinBase.current)
    val store = remember { SakinSettings.get(context) }
    val s by store.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    // Permission answers are read again when we come back from a system dialog or the phone's Settings.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(section) { if (section != null) listState.scrollToItem(section.ordinal + 1) } // +1: the title item

    CompositionLocalProvider(LocalSettingsPalette provides p) {
        Box(Modifier.fillMaxSize().background(p.background)) {
            LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp), listState,
            ) {
                stickyHeader(key = "title") {
                    // Pinned: the back arrow stays under the thumb however far the list has scrolled.
                    Row(
                        Modifier.fillMaxWidth().background(p.background).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Back", onClick = onClose),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = p.ink) }
                        Text("Settings", style = TextStyle(fontSize = 24.sp, color = p.ink), modifier = Modifier.padding(start = 8.dp).semantics { heading() })
                    }
                }
                // One item per section, in SettingsSection order, so a section's index is its ordinal + 1.
                SettingsSection.entries.forEach { sec ->
                    item(key = sec.name) {
                        Column(Modifier.fillMaxWidth()) {
                            SettingsHeading(sec.title)
                            SectionBody(sec, s, store, tick)
                        }
                    }
                }
                item(key = "end") { Spacer(Modifier.height(32.dp)) }
            }
        }
    }
}

@Composable
private fun SectionBody(sec: SettingsSection, s: app.sakin.launcher.settings.SettingsValues, store: SakinSettings, tick: Int) {
    val context = LocalContext.current
    val p = LocalSettingsPalette.current
    when (sec) {
        SettingsSection.HOME -> SettingsCard {
            SwitchRow("Show apps on Home", s.homeAppsVisible, { store.putBoolean(SettingsKeys.HOME_APPS_VISIBLE, it) },
                "The For now list and the dock apps. Double-tap empty space does the same.")
            CardDivider()
            SwitchRow("Show Quick actions", s.quickActions, { store.putBoolean(SettingsKeys.HOME_QUICK_ACTIONS, it) })
            CardDivider()
            SwitchRow("Quick actions labels", s.quickActionLabels, { store.putBoolean(SettingsKeys.HOME_QUICK_ACTION_LABELS, it) },
                "Small text under each icon.", enabled = s.quickActions)
            CardDivider()
            SwitchRow("Show Next meeting", s.nextMeeting, { store.putBoolean(SettingsKeys.HOME_NEXT_MEETING, it) })
            CardDivider()
            SwitchRow("Show Today", s.today, { store.putBoolean(SettingsKeys.HOME_TODAY, it) }, "Open Tasks due today or overdue.")
            CardDivider()
            SwitchRow("Living background", s.livingBackground, { store.putBoolean(SettingsKeys.LIVING_BG, it) },
                "Off shows your wallpaper instead of the sky.")
        }
        SettingsSection.ANIMATION -> {
            if (!s.livingBackground) Text("The living background is off, so the sky is off too.", style = SettingsText.sub(p), modifier = Modifier.padding(bottom = 8.dp, start = 4.dp))
            AnimationSettings()
        }
        SettingsSection.CAPTURE -> SettingsCard {
            SwitchRow("Reminders", s.reminders, { store.putBoolean(SettingsKeys.REMINDERS, it); Reminders.onEnabledChanged(context) },
                "Off: no alarms. Tasks keep their times; turning it on sets the alarms again.")
            CardDivider()
            val exact = remember(tick) { Reminders.canScheduleExact(context) }
            InfoRow("Exact alarms", if (exact) "Allowed" else "Allow exact alarms →", linkStyle = !exact,
                onClick = if (exact) null else ({ runCatching { context.startActivity(Reminders.exactAlarmSettingsIntent(context)) } }))
            CardDivider()
            PermissionRow(Perm.NOTIFICATIONS, tick, "Notifications")
        }
        SettingsSection.VOICE_AI -> Column {
            ModelCard()
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SwitchRow("Use GPU", s.useGpu, { store.setUseGpu(it) },
                    if (s.gpuFailed) "The GPU failed earlier, so the CPU is used. Turn on to try again." else "Faster. Falls back to the CPU if the GPU can't run the model.")
                CardDivider()
                SwitchRow("Voice capture", s.voiceCapture, { store.putBoolean(SettingsKeys.VOICE_CAPTURE, it) },
                    "Off hides the mic buttons and the Capture button's hold-to-record.")
                CardDivider()
                SwitchRow("AI categorisation for Expenses", s.aiCategorisation, { store.putBoolean(SettingsKeys.AI_CATEGORISE, it) },
                    "Off: rules and your own choices only.")
                CardDivider()
                PermissionRow(Perm.MICROPHONE, tick)
            }
        }
        SettingsSection.SEARCH -> SettingsCard {
            SwitchRow("Contacts in Search", s.contactsInSearch, { store.putBoolean(SettingsKeys.SEARCH_CONTACTS, it) },
                "Off hides contacts even if Sakin is allowed to read them.")
            CardDivider()
            PermissionRow(Perm.CONTACTS, tick)
            CardDivider()
            SwitchRow("Maps row", s.mapsInSearch, { store.putBoolean(SettingsKeys.SEARCH_MAPS, it) }, "\"Search Maps for…\" under the results.")
            CardDivider()
            InfoRow("Clear recent searches", destructive = true) {
                RecentStore.open(context).clear()
                Toast.makeText(context, "Recent searches cleared", Toast.LENGTH_SHORT).show()
            }
        }
        SettingsSection.NEXT_MEETING -> SettingsCard {
            SwitchRow("Show Next meeting", s.nextMeeting, { store.putBoolean(SettingsKeys.HOME_NEXT_MEETING, it) },
                "The same switch as under Home.")
            CardDivider()
            PermissionRow(Perm.CALENDAR, tick, "Calendar access")
        }
        SettingsSection.EXPENSES -> SettingsCard {
            SwitchRow("Expenses page", s.expensesPage, { store.putBoolean(SettingsKeys.PAGE_EXPENSES, it) },
                "Off removes the page and stops reading your SMS, including the notifications below.")
            CardDivider()
            SwitchRow("Transaction notifications", s.transactionNotifications, { store.putBoolean(SettingsKeys.TXN_NOTIFICATIONS, it) },
                "A notification to file each new bank SMS.")
        }
        SettingsSection.AI_TODAY -> SettingsCard {
            SwitchRow("AI Today page", s.aiTodayPage, { store.putBoolean(SettingsKeys.PAGE_AI_TODAY, it) },
                "Off removes the page and its feed downloads.")
        }
        SettingsSection.APPEARANCE -> SettingsCard {
            ThemeMode.entries.forEachIndexed { i, m ->
                if (i > 0) CardDivider()
                Row(
                    Modifier.fillMaxWidth().height(56.dp).selectable(selected = s.theme == m, role = Role.RadioButton) { store.setTheme(m) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(m.name.lowercase().replaceFirstChar { it.uppercase() }, style = SettingsText.title(p), modifier = Modifier.weight(1f))
                    RadioButton(selected = s.theme == m, onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = p.accent, unselectedColor = p.inkSoft))
                }
            }
        }
        SettingsSection.GESTURES -> SettingsCard {
            listOf(
                "Swipe down" to "Search",
                "Swipe up" to "All apps",
                "Double-tap empty space" to "Show or hide apps",
                "Long-press empty space" to "This menu: Settings, Animation, apps",
                "Hold the Capture button" to "Record a Voice capture",
                "Long-press Quick actions" to "Choose them",
            ).forEachIndexed { i, (a, b) ->
                if (i > 0) CardDivider()
                InfoRow(a, b)
            }
            CardDivider()
            InfoRow("Show hints again", "Brings back the one-time tips", linkStyle = true) {
                SakinSettings.get(context).resetHints()
                Toast.makeText(context, "Hints will show again", Toast.LENGTH_SHORT).show()
            }
        }
        SettingsSection.PRIVACY -> Column {
            SettingsCard {
                Perm.entries.forEachIndexed { i, perm ->
                    if (i > 0) CardDivider()
                    PermissionRow(perm, tick, alwaysOpenSettings = true)
                }
            }
            Text(
                "Nothing leaves the phone except: weather (Open-Meteo), the USD rate (open.er-api.com), AI Today feeds, the model download (Hugging Face).",
                style = SettingsText.sub(p), modifier = Modifier.padding(start = 4.dp, top = 10.dp),
            )
        }
        SettingsSection.ABOUT -> SettingsCard {
            val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
            InfoRow("Sakin", "Version $version")
            CardDivider()
            val model by GemmaModel.get(context).state.collectAsStateWithLifecycle()
            val m = model as? ModelState.Installed
            InfoRow("Gemma model", if (m != null) "${m.name} · ${Sizes.human(m.size)}" else "Not installed")
        }
    }
}
