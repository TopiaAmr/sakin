package app.sakin.launcher

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import app.sakin.launcher.search.SwipeGesture
import app.sakin.launcher.search.DirectionLock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sakin.launcher.ui.AppDrawer
import app.sakin.launcher.ui.ExpensesScreen
import app.sakin.launcher.items.ItemsViewModel
import app.sakin.launcher.items.Reminders
import app.sakin.launcher.ui.HomeScreen
import app.sakin.launcher.ui.InboxScreen
import app.sakin.launcher.ui.SakinTheme
import app.sakin.launcher.ui.SpotlightPanel
import app.sakin.launcher.ui.SystemBarIcons
import app.sakin.launcher.settings.GemmaModel
import app.sakin.launcher.settings.ModelState
import app.sakin.launcher.settings.Page
import app.sakin.launcher.settings.Pages
import app.sakin.launcher.settings.SakinSettings
import app.sakin.launcher.settings.SettingsKeys
import app.sakin.launcher.settings.SettingsSection
import app.sakin.launcher.ui.LocalSakinBase
import app.sakin.launcher.ui.settings.SettingsScreen
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vm: LauncherViewModel by viewModels()
    private val itemsVm: ItemsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SakinTheme { LauncherRoot(vm) } }
        handleTestSms(intent)
        // A recreated activity gets the original intent again; only a fresh start may honour it.
        if (savedInstanceState == null) { openInboxIfAsked(intent); openSettingsIfAsked(intent) }
        GemmaModel.get(this).let { model -> lifecycleScope.launch { model.refresh() } }
    }

    /** Opens Settings if an intent asked for it (a "Download the model" link, the download notification). */
    private fun openSettingsIfAsked(intent: Intent?) {
        if (intent?.hasExtra(EXTRA_OPEN_SETTINGS) != true) return
        val section = SettingsSection.parse(intent.getStringExtra(EXTRA_OPEN_SETTINGS))
        intent.removeExtra(EXTRA_OPEN_SETTINGS)
        vm.requestSettings(section)
    }

    /** Scrolls to the Inbox if a reminder notification asked for it, and uses the request up. */
    private fun openInboxIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_INBOX, false) != true) return
        intent.removeExtra(EXTRA_OPEN_INBOX)
        itemsVm.requestInbox()
    }

    /** Developer hook: `am start -n app.sakin.launcher/.MainActivity --es test_sender X --es test_body Y`
     *  runs a sample SMS through the same path as a real one (debug builds only). */
    private fun handleTestSms(intent: Intent?) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        if (intent?.hasExtra("bg_min") == true || intent?.hasExtra("bg_sky") == true || intent?.hasExtra("bg_live") == true) {
            // Developer hook: preview the background, e.g. `--ei bg_min 1080 --es bg_sky RAIN --ef bg_dust 300`.
            val p = app.sakin.launcher.ambient.AmbientPreview
            if (intent.hasExtra("bg_live")) { p.minute.value = null; p.ambient.value = null; return }
            if (intent.hasExtra("bg_min")) p.minute.value = intent.getIntExtra("bg_min", 720)
            p.ambient.value = app.sakin.launcher.ambient.Ambient(
                sky = app.sakin.launcher.ambient.Sky.valueOf(intent.getStringExtra("bg_sky") ?: "CLEAR"),
                cloudCover = intent.getFloatExtra("bg_cloud", 0.3f),
                windKmh = intent.getFloatExtra("bg_wind", 12f),
                dust = intent.getFloatExtra("bg_dust", 0f),
            )
            return
        }
        if (intent?.hasExtra("bench_voice") == true) {
            // Developer hook: run WAV clips through the Voice capture pipeline; logs under tag SakinVoice.
            // `--es wav en.wav` (or an absolute path); no wav = every clip in .../files/voice_test/.
            app.sakin.launcher.voice.VoiceDebug.run(this, intent.getStringExtra("wav"))
            return
        }
        if (intent?.hasExtra("bench_gemma") == true) {
            // Developer hook: time 10 category prompts on CPU or GPU (`--ez force_cpu true`).
            getSharedPreferences("settings", MODE_PRIVATE).edit()
                .putBoolean("gpu_failed", intent.getBooleanExtra("force_cpu", false)).commit()
            lifecycleScope.launch {
                val g = app.sakin.launcher.expenses.GemmaEngine(this@MainActivity)
                val merchants = listOf("Uber Trip", "Carrefour Maadi", "Vodafone Egypt", "Netflix.com", "El Ezaby Pharmacy",
                    "Costa Coffee", "Amazon Eg", "Spotify P1", "Cairo Opera House", "Geidea Pizza Place")
                var t0 = System.currentTimeMillis()
                g.categorize(merchants[0], "")
                android.util.Log.i("SakinBench", "first call incl. load on ${g.backendName}: ${System.currentTimeMillis() - t0} ms")
                t0 = System.currentTimeMillis()
                val out = merchants.drop(1).map { it to g.categorize(it, "").let { r -> "${r.category}/${r.confidence}" } }
                android.util.Log.i("SakinBench", "${g.backendName}: ${(System.currentTimeMillis() - t0) / 9} ms per merchant; $out")
                g.close()
            }
            return
        }
        val sender = intent?.getStringExtra("test_sender") ?: return
        val body = intent.getStringExtra("test_body") ?: return
        val sms = app.sakin.launcher.expenses.Sms(0, sender, body, System.currentTimeMillis())
        val repo = app.sakin.launcher.expenses.ExpenseRepository(this)
        when (val r = app.sakin.launcher.expenses.SmsParser.parse(sms)) {
            is app.sakin.launcher.expenses.SmsParser.ParseOutcome.Parsed ->
                app.sakin.launcher.expenses.TxnNotifier.notifyParsed(this, r.txn, repo.categorizer.categorize(r.txn))
            is app.sakin.launcher.expenses.SmsParser.ParseOutcome.Unparsed ->
                app.sakin.launcher.expenses.TxnNotifier.notifyUnparsed(this, sms)
            else -> Unit
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
        Reminders.resyncIfExactChanged(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) vm.homePressed()
        handleTestSms(intent)
        // A reminder notification was tapped.
        openInboxIfAsked(intent)
        openSettingsIfAsked(intent)
    }

    companion object {
        /** String extra: a [SettingsSection] name; opens Settings scrolled to it. */
        const val EXTRA_OPEN_SETTINGS = "open_settings"

        /** An intent that brings Home to the front with Settings open at [section]. */
        fun settingsIntent(context: android.content.Context, section: SettingsSection? = null) =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_OPEN_SETTINGS, (section ?: SettingsSection.HOME).name)

        /** Boolean extra: scroll to the Inbox page (used by reminder notifications). */
        const val EXTRA_OPEN_INBOX = "open_inbox"
    }
}

// Pager pages, left to right: Expenses | Inbox | Home | AI Today (Expenses and AI Today can be switched off in Settings,
// so indices come from the page list, see Pages.visible). Home is the start page.

@Composable
private fun LauncherRoot(vm: LauncherViewModel) {
    val home by vm.home.collectAsStateWithLifecycle()
    val exp by vm.exp.collectAsStateWithLifecycle()
    val itemsVm: ItemsViewModel = viewModel()
    val items by itemsVm.items.collectAsStateWithLifecycle()
    val undo by itemsVm.undo.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = remember { SakinSettings.get(context) }
    val s by settings.state.collectAsStateWithLifecycle()
    val pages = remember(s.expensesPage, s.aiTodayPage) { Pages.visible(s.expensesPage, s.aiTodayPage) }
    val pageHome = pages.indexOf(Page.HOME)
    val pageInbox = pages.indexOf(Page.INBOX)
    val pageExpenses = pages.indexOf(Page.EXPENSES) // -1 when off
    val pagesNow by rememberUpdatedState(pages)
    val pager = rememberPagerState(initialPage = pageHome) { pages.size }
    // A page was switched on or off (Settings is open over Home): stay on the same page, whose index may have moved.
    // Only when the list really changed: after process death the pager restores its own page and must be left alone.
    var lastPages by remember { mutableStateOf(pages) }
    LaunchedEffect(pages) {
        if (pages != lastPages) {
            pager.scrollToPage(Pages.retarget(lastPages, pages, pager.currentPage))
            lastPages = pages
        }
    }
    // Settings: open over everything; [settingsSection] is where it scrolls to.
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsSection by remember { mutableStateOf<SettingsSection?>(null) }

    var drawerOpen by remember { mutableStateOf(false) }
    // The Search panel (swipe down on Home), and the Item it asks the Inbox to open.
    var searchOpen by remember { mutableStateOf(false) }
    var openItemId by remember { mutableStateOf<Long?>(null) }
    // Quick action "Add expense": set until the Expenses page has opened its add form.
    var openAddExpense by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) {
        vm.openSettings.collect { sec -> settingsSection = sec; settingsOpen = true; drawerOpen = false; searchOpen = false }
    }

    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshExpenses()
    }

    LaunchedEffect(Unit) {
        vm.goHome.collect {
            drawerOpen = false
            searchOpen = false
            focus.clearFocus()
            settingsOpen = false
            pager.animateScrollToPage(pagesNow.indexOf(Page.HOME))
        }
    }
    LaunchedEffect(Unit) {
        itemsVm.showInbox.collect {
            drawerOpen = false
            searchOpen = false
            pager.animateScrollToPage(pagesNow.indexOf(Page.INBOX))
        }
    }
    // The Expenses page came back, or the model arrived: read the SMS / model state again.
    val modelState by remember { GemmaModel.get(context).state }.collectAsStateWithLifecycle()
    LaunchedEffect(s.expensesPage, modelState is ModelState.Installed) { vm.refreshExpenses() }
    // Status and navigation bar icons: dark only where the screen behind them is a light page (light theme, any page but
    // Home, or the app drawer); Home sits on the dark star sky in both themes.
    // The drawer flips the icons halfway through its slide-in (300 ms), not the moment drawerOpen changes.
    val drawerProgress = animateFloatAsState(if (drawerOpen) 1f else 0f, tween(300), label = "drawer")
    val drawerCovering by remember { derivedStateOf { drawerProgress.value > 0.5f } }
    val dark = LocalSakinBase.current.dark // the palette in force (Light / Dark / Appearance override), not the phone's setting
    SystemBarIcons(darkIcons = !dark && (settingsOpen || drawerCovering || pager.currentPage != pageHome))
    val scope = rememberCoroutineScope()
    BackHandler(enabled = drawerOpen || pager.currentPage != pageHome) {
        if (drawerOpen) drawerOpen = false else scope.launch { pager.animateScrollToPage(pageHome) }
    }
    BackHandler(enabled = settingsOpen) { settingsOpen = false } // registered last, so it wins
    LaunchedEffect(drawerOpen, searchOpen) { if (!drawerOpen && !searchOpen) focus.clearFocus() }

    // Living background: on by default; long-press the clock to switch to the system wallpaper.
    val livingBg = s.livingBackground // live: the Settings switch, the clock's long-press and anything else write the same pref
    val ambientSource = remember { app.sakin.launcher.ambient.AmbientSource(context) }
    var ambient by remember { mutableStateOf(ambientSource.cached()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(livingBg) {
        if (livingBg) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { ambient = ambientSource.refresh(); kotlinx.coroutines.delay(10 * 60_000L) }
        }
    }
    // Keeps moving across page swipes (pausing during one made it stall, then jump); pauses under the app drawer.
    // In the light theme the other pages are opaque, so it also rests while the pager has settled on one of them; any drag
    // resumes it at once, and it is clock-driven, so it picks up where the clock is rather than where it stopped.
    val coveredByPage = !dark && pager.settledPage != pageHome && !pager.isScrollInProgress
    if (livingBg) app.sakin.launcher.ambient.LivingBackground(ambient, animate = !drawerOpen && !coveredByPage && !settingsOpen)
    // Search keeps the sky moving behind it, Spotlight-style: Home's own content fades out instead, so nothing shows through.
    val homeAlpha = animateFloatAsState(if (searchOpen) 0f else 1f, tween(180), label = "homeUnderSearch")

    Box(
        Modifier.fillMaxSize().background(
            // Gentle scrim so text stays readable on any wallpaper.
            Brush.verticalGradient(listOf(Color(0x99000000), Color(0x33000000), Color(0x22000000), Color(0xAA000000)))
        )
    ) {
        // Direction lock (Home only): a parent of the pager sees every drag first (Initial pass) and decides once whether
        // it is vertical (Search / drawer: the moves are consumed so the pager never starts) or horizontal (left alone).
        // The pager itself is a little less eager horizontally: touch slop x 1.5 for it and its pages.
        val baseConfig = LocalViewConfiguration.current
        val pagerConfig = remember(baseConfig) {
            object : ViewConfiguration by baseConfig { override val touchSlop: Float get() = baseConfig.touchSlop * 1.5f }
        }
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            val slop = viewConfiguration.touchSlop
            val longPress = viewConfiguration.longPressTimeoutMillis
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // Read through the current list: this block outlives recompositions, and Home's index moves when a page is switched off.
                if (!Pages.isHome(pagesNow, pager.currentPage) || pager.isScrollInProgress) return@awaitEachGesture
                val velocity = VelocityTracker()
                velocity.addPosition(down.uptimeMillis, down.position)
                var lock = DirectionLock.Lock.UNDECIDED
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1) break // a second finger: not ours
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    velocity.addPosition(change.uptimeMillis, change.position)
                    val d = change.position - down.position
                    if (lock == DirectionLock.Lock.UNDECIDED) {
                        lock = DirectionLock.decide(lock, d.x, d.y, slop)
                        // Held still past long-press time before moving: a long-press drag (clock, text selection), not a swipe.
                        if (lock != DirectionLock.Lock.UNDECIDED && change.uptimeMillis - down.uptimeMillis >= longPress) break
                    }
                    if (lock == DirectionLock.Lock.HORIZONTAL) break // the pager's
                    if (lock == DirectionLock.Lock.VERTICAL) {
                        if (change.pressed) change.consume()
                        else {
                            val v = velocity.calculateVelocity()
                            when (SwipeGesture.classifyLocked(d.y, v.y, density)) {
                                SwipeGesture.Result.UP -> drawerOpen = true
                                SwipeGesture.Result.DOWN -> searchOpen = true
                                SwipeGesture.Result.NONE -> Unit
                            }
                            break
                        }
                    } else if (!change.pressed) break // a tap
                }
            }
        }) {
        CompositionLocalProvider(LocalViewConfiguration provides pagerConfig) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = homeAlpha.value }, beyondViewportPageCount = 1) { index ->
            when (pages.getOrNull(index)) {
                Page.EXPENSES -> ExpensesScreen(
                    state = exp,
                    onGrantSms = {
                        smsPermission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS,
                            Manifest.permission.POST_NOTIFICATIONS))
                    },
                    onRunAi = vm::runAi,
                    onOpenSettings = { settingsSection = SettingsSection.VOICE_AI; settingsOpen = true },
                    onEdit = vm::saveEdit,
                    onAdd = vm::addManual,
                    // Only once the pager has settled on Expenses.
                    openAdd = openAddExpense && pager.currentPage == pageExpenses && !pager.isScrollInProgress,
                    onOpenAddHandled = { openAddExpense = false },
                )
                Page.INBOX -> InboxScreen(
                    items = items,
                    onSetDone = itemsVm::setDone,
                    onDelete = itemsVm::delete,
                    undo = undo,
                    onUndo = itemsVm::undoDelete,
                    onEdit = itemsVm::edit,
                    openItemId = openItemId,
                    onOpenItemHandled = { openItemId = null },
                )
                Page.FEED -> app.sakin.launcher.ui.FeedScreen(visible = pages.getOrNull(pager.currentPage) == Page.FEED)
                else -> HomeScreen(
                    state = home, repo = vm.appRepo,
                    items = items,
                    onCompleteTask = { itemsVm.setDone(it, true) },
                    onOpenInbox = { scope.launch { pager.animateScrollToPage(pageInbox) } },
                    onSaveItem = itemsVm::save,
                    homeVisible = pager.currentPage == pageHome,
                    onAddExpense = {
                        val target = pagesNow.indexOf(Page.EXPENSES)
                        if (target >= 0) {
                            openAddExpense = true
                            scope.launch {
                                // One-shot: if the scroll is interrupted or lands elsewhere, the request is dropped.
                                try { pager.animateScrollToPage(target) }
                                finally { if (pager.currentPage != target) openAddExpense = false }
                            }
                        }
                    },
                    onToggleBackground = { settings.putBoolean(SettingsKeys.LIVING_BG, !livingBg) },
                    onOpenSettings = { sec -> settingsSection = sec; settingsOpen = true },
                )
            }
        }
        }
        }

        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
        ) {
            AppDrawer(
                apps = home.apps,
                frequent = home.smart,
                repo = vm.appRepo,
                onClose = { drawerOpen = false },
            )
        }

        AnimatedVisibility(
            visible = searchOpen,
            enter = fadeIn(tween(160)) + slideInVertically(tween(220)) { -it / 12 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 12 },
        ) {
            SpotlightPanel(
                apps = home.apps,
                frequent = home.smart,
                claude = home.claude,
                items = items,
                repo = vm.appRepo,
                onClose = { searchOpen = false },
                onOpenInbox = { id ->
                    searchOpen = false
                    // Open the editor once the page has arrived, so the dialog does not appear over Home.
                    scope.launch { pager.animateScrollToPage(pageInbox); openItemId = id }
                },
                onOpenSettings = { settingsSection = null; settingsOpen = true },
            )
        }

        AnimatedVisibility(
            visible = settingsOpen,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 12 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 12 },
        ) {
            SettingsScreen(section = settingsSection, onClose = { settingsOpen = false })
        }
    }
}

