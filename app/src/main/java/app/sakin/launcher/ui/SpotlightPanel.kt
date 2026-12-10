package app.sakin.launcher.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.widget.Toast
import kotlinx.coroutines.Job
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import app.sakin.launcher.items.Item
import app.sakin.launcher.search.AnswerProvider
import app.sakin.launcher.search.AppsProvider
import app.sakin.launcher.search.ContactsProvider
import app.sakin.launcher.search.InboxProvider
import app.sakin.launcher.search.PlacesProvider
import app.sakin.launcher.search.Recent
import app.sakin.launcher.search.RecentStore
import app.sakin.launcher.search.SearchActions
import app.sakin.launcher.search.SearchEngine
import app.sakin.launcher.search.SearchOutput
import app.sakin.launcher.search.SearchResult
import app.sakin.launcher.search.Section
import app.sakin.launcher.search.Rate
import app.sakin.launcher.search.SettingsProvider
import app.sakin.launcher.search.SakinSettingsProvider
import app.sakin.launcher.search.SearchProvider
import app.sakin.launcher.search.SettingsTable
import app.sakin.launcher.settings.SakinSettings
import app.sakin.launcher.search.Target
import app.sakin.launcher.search.WebProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PREF_CONTACTS_DISMISSED = "search_contacts_dismissed"
private const val PREF_CONTACTS_ASKED = "search_contacts_asked"
private const val DEBOUNCE_MS = 120L

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Secondary text. inkFaint is under 4.5:1 on the dark panel, so dark uses inkSoft (checked in SpotlightContrastTest). */
private val faint @Composable get() = if (Sakin.dark) Sakin.inkSoft else Sakin.inkFaint

/**
 * The Search panel: a search bar and grouped results floating over a dimmed Home, opened by swiping down on Home.
 * Closes on Back, a swipe up, a tap on the dim area, or launching a result; closing drops the query (the panel leaves
 * the composition). Typing runs the [SearchEngine] after 120 ms, off the main thread, and a newer keystroke cancels it.
 */
@Composable
fun SpotlightPanel(
    apps: List<AppEntry>,
    /** The drawer's frequent apps, most likely first. */
    frequent: List<AppEntry>,
    /** The Claude app, if installed. */
    claude: AppEntry?,
    items: List<Item>,
    repo: AppRepository,
    onClose: () -> Unit,
    /** Open the Inbox page with this Item's editor. */
    onOpenInbox: (Long) -> Unit,
    /** Open Sakin's own Settings page ("Sakin settings" result). */
    onOpenSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val recentStore = remember { RecentStore.open(context) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val appsNow by rememberUpdatedState(apps)
    val frequentNow by rememberUpdatedState(frequent)
    val claudeNow by rememberUpdatedState(claude)
    val itemsNow by rememberUpdatedState(items)
    val inboxNow by rememberUpdatedState(onOpenInbox)

    val actions = remember { SearchActions(context, repo, { claudeNow }, { inboxNow(it) }) }
    val contacts = remember { ContactsProvider.get(context) } // one for the whole app: its cache outlives the panel
    val engine = remember {
        SearchEngine(
            listOf(
                AnswerProvider { Rate(prefs.getFloat("usd_rate", 54f).toDouble(), prefs.getString("usd_rate_day", null)) }, // what Expenses keeps
                AppsProvider(context, { appsNow }, { frequentNow }),
                contacts,
                InboxProvider { itemsNow },
                SettingsProvider(),
                SakinSettingsProvider(),
                *(if (SakinSettings.get(context).value.mapsInSearch) arrayOf(PlacesProvider { actions.mapsInstalled() }) else emptyArray<SearchProvider>()),
                WebProvider { claudeNow != null },
            )
        )
    }

    var query by remember { mutableStateOf("") }
    var output by remember { mutableStateOf<SearchOutput?>(null) }
    var outputFor by remember { mutableStateOf("") }
    // Bumped when something other than the text changes what the results should be (permission, dismissed row).
    var refresh by remember { mutableIntStateOf(0) }
    var recents by remember { mutableStateOf(recentStore.load()) }
    // Contact names and Inbox text are looked up now, never stored; a contact or Item that is gone is hidden.
    val shownRecents by produceState<List<Pair<Recent, String>>>(emptyList(), recents, items, refresh) {
        val names = HashMap<String, String?>()
        for (r in recents) if (r.kind == "contact") names[r.key] = contacts.nameOf(r.key)
        value = recents.mapNotNull { r ->
            RecentStore.label(r, { id -> items.firstOrNull { it.id == id } }, { names[it] })?.let { r to it }
        }
    }
    val whatsapp by produceState(false) { value = withContext(Dispatchers.IO) { actions.whatsappPackage() != null } }

    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show(); contacts.warm() }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ } // back from the permission dialog or app settings
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onClose() }   // leaving Home closes Search and drops the query
    BackHandler(onBack = onClose)

    // Debounced; the next keystroke cancels this block, and that cancels every provider with it.
    LaunchedEffect(query, refresh) {
        if (query.isBlank()) { output = null; return@LaunchedEffect }
        delay(DEBOUNCE_MS)
        val result = engine.search(query)
        output = result; outputFor = query
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh++
        scope.launch { contacts.warm() }
    }
    fun requestContacts() {
        val asked = prefs.getBoolean(PREF_CONTACTS_ASKED, false)
        val canAsk = context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) ?: true
        if (asked && !canAsk) {
            // Denied with "don't ask again": only the app's settings page can grant it now.
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        } else {
            prefs.edit().putBoolean(PREF_CONTACTS_ASKED, true).apply()
            permission.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    /** Runs [launch]; when it worked, remember [recent] and close. When it did not, say so and stay open. */
    fun finish(recent: Recent?, name: String, launch: () -> Boolean) {
        if (launch()) {
            recent?.let(recentStore::add)
            onClose()
        } else Toast.makeText(context, "Couldn't open $name", Toast.LENGTH_SHORT).show()
    }

    // What is worth remembering: no Ask Claude prompts, and contacts / Inbox Items only as ids.
    fun recentOf(t: Target): Recent? = when (t) {
        is Target.App -> Recent("app", t.app.component.flattenToShortString(), t.app.label)
        is Target.Shortcut -> Recent("app", t.app.component.flattenToShortString(), t.app.label)
        is Target.Contact -> Recent("contact", RecentStore.contactKey(t.id, t.lookupKey), "")
        is Target.Inbox -> Recent("inbox", t.itemId.toString(), "")
        is Target.Setting -> Recent("setting", t.entry.id, t.entry.title)
        is Target.Maps -> Recent("query", t.query, t.query)
        is Target.Web -> Recent("query", t.query, t.query)
        is Target.Claude, is Target.Answer, Target.GrantContacts, Target.SakinSettings -> null
    }

    fun open(r: SearchResult) {
        if (r.target is Target.GrantContacts) requestContacts()
        else if (r.target is Target.SakinSettings) finish(null, r.title) { onOpenSettings(); true }
        else finish(recentOf(r.target), r.title) { actions.open(r.target) }
    }

    fun openRecent(r: Recent, name: String) {
        when (r.kind) {
            "query" -> query = r.key
            "app" -> appsNow.firstOrNull { it.component.flattenToShortString() == r.key }
                ?.let { app -> finish(r, name) { repo.launch(app) } }
            "setting" -> SettingsTable.byId(r.key)?.let { e -> finish(r, name) { actions.open(Target.Setting(e)) } }
            "contact" -> RecentStore.parseContact(r.key)?.let { (id, lookup) -> finish(r, name) { actions.openContactCard(id, lookup) } }
            "inbox" -> r.key.toLongOrNull()?.let { id -> finish(r, name) { actions.open(Target.Inbox(id)) } }
        }
    }

    val ui = remember(whatsapp) {
        PanelUi(repo, whatsapp)
    }
    // Handlers are rebuilt every composition so they see current state; the stable wrapper keeps rows from recomposing.
    val latest = rememberUpdatedState(
        RowActions(
            open = ::open,
            call = { c, n -> finish(recentOf(c), c.name) { actions.call(n) } },
            message = { c, n -> finish(recentOf(c), c.name) { actions.message(n) } },
            whatsapp = { c, n -> finish(recentOf(c), "WhatsApp") { actions.whatsapp(n) } },
            directions = { m -> finish(recentOf(m), "Maps") { actions.directions(m.query) } },
            dismissContactsAsk = { prefs.edit().putBoolean(PREF_CONTACTS_DISMISSED, true).apply(); refresh++ },
        )
    )
    val rowActions = remember {
        RowActions(
            open = { latest.value.open(it) },
            call = { c, n -> latest.value.call(c, n) },
            message = { c, n -> latest.value.message(c, n) },
            whatsapp = { c, n -> latest.value.whatsapp(c, n) },
            directions = { latest.value.directions(it) },
            dismissContactsAsk = { latest.value.dismissContactsAsk() },
        )
    }

    // Enter: one launch at a time (a second Go while the first is still running is ignored).
    var goJob by remember { mutableStateOf<Job?>(null) }
    fun go() {
        if (goJob?.isActive == true || query.isBlank()) return
        val typed = query
        goJob = scope.launch {
            // Before the debounce has run, search for exactly what is typed, then open its best result.
            val o = output.takeIf { outputFor == typed } ?: engine.search(typed)
            o.go?.let(::open)
        }
    }

    // A swipe up that the list cannot use (nothing to scroll) closes the panel too: 64 dp of it in one drag.
    val closeDistance = with(LocalDensity.current) { 64.dp.toPx() }
    val closeOnSwipeUp = remember(closeDistance) {
        object : NestedScrollConnection {
            var up = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && !listState.canScrollBackward && !listState.canScrollForward) {
                    up += -available.y
                    if (up > closeDistance) { up = 0f; onClose() }
                } else if (available.y >= 0) up = 0f
                return Offset.Zero
            }
            // Each drag ends in a fling: start the next one from zero.
            override suspend fun onPreFling(available: Velocity): Velocity { up = 0f; return Velocity.Zero }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity { up = 0f; return Velocity.Zero }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // The dim area: a tap or a swipe up closes.
        Box(
            // Home's content fades out under Search (MainActivity), so this only tints the moving sky: dark, or the light page colour.
            Modifier.fillMaxSize().background(if (LocalSakinBase.current.dark) androidx.compose.ui.graphics.Color(0x8C05080B) else androidx.compose.ui.graphics.Color(0xD9F6F3EE))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .pointerInput(Unit) { swipeUpToClose(onClose) }
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(horizontal = 16.dp).nestedScroll(closeOnSwipeUp)
        ) {
            Spacer(Modifier.height(12.dp))
            SearchBar(query, { query = it }, focus, onGo = ::go, onClose = onClose)
            Spacer(Modifier.height(12.dp))
            // Only as tall as its rows (up to the room above the keyboard), so a tap below it reaches the dim area.
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val out = output
                if (query.isBlank()) {
                    suggestions(
                        frequent = frequent.take(4), recents = shownRecents, apps = apps, ui = ui,
                        onApp = { app -> finish(Recent("app", app.component.flattenToShortString(), app.label), app.label) { repo.launch(app) } },
                        onRecent = { r, name -> openRecent(r, name) },
                        onClear = { recentStore.clear(); recents = emptyList() },
                    )
                } else if (out != null) {
                    out.top?.let { top ->
                        item(key = "h-top") { SectionLabel("TOP HIT") }
                        item(key = "top") { Card { key(top.key) { ResultRow(top, big = true, ui = ui, actions = rowActions) } } }
                    }
                    for (section in out.sections) {
                        item(key = "h-${section.section}") { SectionLabel(section.section.label.uppercase()) }
                        item(key = "s-${section.section}") {
                            Card {
                                section.results.forEachIndexed { i, r ->
                                    key(r.key) { // rows keep their state (photos are not decoded again) when results change
                                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Sakin.glassStroke))
                                        ResultRow(r, big = false, ui = ui, actions = rowActions)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun PointerInputScope.swipeUpToClose(onClose: () -> Unit) {
    var total = 0f
    val distance = 56.dp.toPx()
    detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = { if (total < -distance) onClose() }) { _, dy -> total += dy }
}

private class PanelUi(val repo: AppRepository, val whatsapp: Boolean)

private class RowActions(
    val open: (SearchResult) -> Unit,
    val call: (Target.Contact, String) -> Unit,
    val message: (Target.Contact, String) -> Unit,
    val whatsapp: (Target.Contact, String) -> Unit,
    val directions: (Target.Maps) -> Unit,
    val dismissContactsAsk: () -> Unit,
)

// ------------------------------------------------------------------------------------------ bar and cards

@Composable
private fun SearchBar(
    query: String, onChange: (String) -> Unit, focus: FocusRequester, onGo: () -> Unit, onClose: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Sakin.sheetCard).border(1.dp, Sakin.glassStroke, shape)
            .pointerInput(Unit) { swipeUpToClose(onClose) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = faint)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search · ابحث", style = Type.body.copy(color = faint))
            BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = Type.body, cursorBrush = SolidColor(if (Sakin.dark) Sakin.ink else Sakin.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onGo = { onGo() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search" }
            )
        }
        // The icon is 20 dp; the touch target around it is 48 dp.
        if (query.isNotEmpty()) Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onChange("") },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Close, "Clear search", tint = Sakin.inkSoft, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = Type.label.copy(color = faint), modifier = Modifier.padding(start = 8.dp, top = 6.dp).semantics { heading() })
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Sakin.sheetCard).border(1.dp, Sakin.glassStroke, shape)) { content() }
}

// ------------------------------------------------------------------------------------------ empty query

private fun androidx.compose.foundation.lazy.LazyListScope.suggestions(
    frequent: List<AppEntry>,
    recents: List<Pair<Recent, String>>,
    apps: List<AppEntry>,
    ui: PanelUi,
    onApp: (AppEntry) -> Unit,
    onRecent: (Recent, String) -> Unit,
    onClear: () -> Unit,
) {
    if (frequent.isNotEmpty()) {
        item(key = "h-sugg") { SectionLabel("SUGGESTIONS") }
        item(key = "sugg") {
            Card {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    frequent.forEach { app ->
                        Column(
                            Modifier.width(72.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onApp(app) }.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AppIcon(app, ui.repo, 48.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(app.label, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    if (recents.isNotEmpty()) {
        item(key = "h-recent") {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("RECENT", style = Type.label.copy(color = faint), modifier = Modifier.weight(1f).semantics { heading() })
                Text(
                    "Clear", style = Type.small.copy(color = Sakin.accent),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClear)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
        item(key = "recent") {
            Card {
                recents.forEachIndexed { i, (r, label) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Sakin.glassStroke))
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { onRecent(r, label) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val app = if (r.kind == "app") apps.firstOrNull { it.component.flattenToShortString() == r.key } else null
                        if (app != null) AppIcon(app, ui.repo, 32.dp)
                        else Bubble(when (r.kind) {
                            "setting" -> Icons.Rounded.Settings
                            "contact" -> Icons.Rounded.Person
                            "inbox" -> Icons.Rounded.Inbox
                            else -> Icons.Rounded.Search
                        }, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (frequent.isEmpty() && recents.isEmpty()) item(key = "hint") {
        Text(
            "Search apps, contacts, Notes and Tasks, settings, maps and the web.\nTry 12 × 8, 100 usd or 5 km.",
            style = Type.small.copy(color = faint), modifier = Modifier.padding(8.dp)
        )
    }
}

// ------------------------------------------------------------------------------------------ rows

@Composable
private fun ResultRow(r: SearchResult, big: Boolean, ui: PanelUi, actions: RowActions) {
    val t = r.target
    val answer = t is Target.Answer
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (big) 76.dp else 56.dp)
            .clickable(role = Role.Button) { actions.open(r) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Leading(t, r.title, ui, if (big) 52.dp else 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val titleStyle: TextStyle = when {
                answer && big -> Type.big.copy(fontSize = 34.sp)
                big -> Type.appRow
                t is Target.GrantContacts -> Type.small.copy(color = Sakin.accent)
                else -> Type.body
            }
            Text(r.title, style = titleStyle, maxLines = if (t is Target.GrantContacts) 3 else if (big) 2 else 2, overflow = TextOverflow.Ellipsis)
            r.subtitle?.let { Text(it, style = Type.small.copy(color = faint), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        when (t) {
            is Target.Contact -> t.number?.let { n ->
                Spacer(Modifier.width(6.dp))
                RoundButton(Icons.Rounded.Call, "Call ${t.name}") { actions.call(t, n) }
                RoundButton(Icons.Rounded.Message, "Message ${t.name}") { actions.message(t, n) }
                if (ui.whatsapp) RoundButton(Icons.Rounded.Chat, "WhatsApp ${t.name}") { actions.whatsapp(t, n) }
            }
            is Target.Maps -> if (t.canNavigate) RoundButton(Icons.Rounded.Directions, "Directions to ${t.query}") { actions.directions(t) }
            is Target.Answer -> Icon(Icons.Rounded.ContentCopy, "Copy", tint = Sakin.inkSoft, modifier = Modifier.size(20.dp))
            Target.GrantContacts -> RoundButton(Icons.Rounded.Close, "Don't ask again", onClick = actions.dismissContactsAsk)
            else -> Unit
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    // 48 dp to touch, a 40 dp circle to look at.
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Sakin.control), contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = Sakin.ink, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Leading(t: Target, title: String, ui: PanelUi, size: androidx.compose.ui.unit.Dp) {
    when (t) {
        is Target.App -> AppIcon(t.app, ui.repo, size)
        is Target.Shortcut -> AppIcon(t.app, ui.repo, size)
        is Target.Contact -> Avatar(t.photoUri, t.name, size)
        is Target.Answer -> Bubble(Icons.Rounded.Calculate, size)
        is Target.Maps -> Bubble(Icons.Rounded.Place, size)
        is Target.Inbox -> Bubble(Icons.Rounded.Inbox, size)
        is Target.Setting -> Bubble(Icons.Rounded.Settings, size)
        is Target.Web -> Bubble(Icons.Rounded.Public, size)
        is Target.Claude -> Box(Modifier.size(size).clip(CircleShape).background(Sakin.control), contentAlignment = Alignment.Center) { ClaudeSpark() }
        Target.GrantContacts -> Bubble(Icons.Rounded.Person, size)
        Target.SakinSettings -> Bubble(Icons.Rounded.Settings, size)
    }
}

@Composable
private fun Bubble(icon: ImageVector, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Sakin.control), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Sakin.ink, modifier = Modifier.size(size * 0.5f))
    }
}

/** The contact's photo, loaded off the main thread; their first letter until it arrives (or if there is none). */
@Composable
private fun Avatar(photoUri: String?, name: String, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(null, photoUri) {
        value = if (photoUri == null) null else withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(size).clip(CircleShape).background(Sakin.control), contentAlignment = Alignment.Center) {
        val bmp = photo
        if (bmp != null) Image(bmp, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", style = Type.body.copy(color = Sakin.ink))
    }
}
