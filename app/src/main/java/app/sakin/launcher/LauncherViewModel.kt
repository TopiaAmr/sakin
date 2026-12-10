package app.sakin.launcher

import android.app.Application
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import app.sakin.launcher.apps.UsageRanker
import app.sakin.launcher.expenses.Direction
import app.sakin.launcher.settings.SakinSettings
import app.sakin.launcher.expenses.ManualEntry
import app.sakin.launcher.expenses.Status
import app.sakin.launcher.ui.EditorResult
import app.sakin.launcher.expenses.ExpenseRepository
import app.sakin.launcher.expenses.ExpenseSnapshot
import app.sakin.launcher.expenses.Txn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeState(
    val apps: List<AppEntry> = emptyList(),
    val smart: List<AppEntry> = emptyList(),
    val dock: List<AppEntry> = emptyList(),
    val claude: AppEntry? = null,
    val usageGranted: Boolean = true,
)

data class ExpenseState(
    val usdRate: Double = 0.0,
    val loading: Boolean = false,
    val smsGranted: Boolean = false,
    val snapshot: ExpenseSnapshot = ExpenseSnapshot(emptyList(), emptyList()),
    val modelInstalled: Boolean = false,
    val aiRunning: Boolean = false,
    val aiDone: Int = 0,
    val aiTotal: Int = 0,
) {
    val pendingAi: Int
        get() = snapshot.unparsed.size + snapshot.merchantsForAi
}

class LauncherViewModel(app: Application) : AndroidViewModel(app) {

    val appRepo = AppRepository(app)
    private val ranker = UsageRanker(app)
    val expenses = ExpenseRepository(app)

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    private val _exp = MutableStateFlow(ExpenseState())
    val exp: StateFlow<ExpenseState> = _exp.asStateFlow()

    /** Emitted when Home is pressed while the launcher is already in front. */
    private val _goHome = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val goHome = _goHome.asSharedFlow()

    private val packageCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String?, u: UserHandle?) = refreshApps()
        override fun onPackageAdded(p: String?, u: UserHandle?) = refreshApps()
        override fun onPackageChanged(p: String?, u: UserHandle?) = refreshApps()
        override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = refreshApps()
        override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = refreshApps()
    }

    init {
        app.getSystemService(LauncherApps::class.java).registerCallback(packageCallback)
        refreshApps()
        refreshExpenses()
    }

    fun onResume() {
        refreshSmart()
        // Choices made from the notification pop-up land in the store while we're paused.
        if (!_exp.value.aiRunning && !loadInFlight) viewModelScope.launch {
            // Going Home happens constantly; only re-read the inbox when a new SMS or an edit arrived.
            if (expenses.signature() != lastSignature) refreshExpenses()
        }
    }

    private var lastSignature: String? = null
    private var loadInFlight = false

    /** Emitted to open Settings (null = at the top); MainActivity's UI collects it. */
    // A channel, not a replaying flow: a request is used once, and a recreated Activity must not reopen Settings.
    private val _openSettings = kotlinx.coroutines.channels.Channel<app.sakin.launcher.settings.SettingsSection?>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    val openSettings = _openSettings.receiveAsFlow()
    fun requestSettings(section: app.sakin.launcher.settings.SettingsSection?) { _openSettings.trySend(section) }

    fun homePressed() { _goHome.tryEmit(Unit) }

    fun refreshApps() {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) { appRepo.loadApps() }
            _home.update { it.copy(apps = apps) }
            refreshSmart()
        }
    }

    private fun refreshSmart() {
        viewModelScope.launch {
            val apps = _home.value.apps
            if (apps.isEmpty()) return@launch
            val byPkg = apps.associateBy { it.packageName }
            val ranked = withContext(Dispatchers.Default) {
                ranker.rank(byPkg.keys, exclude = utilityPackages)
            }
            val dock = dockPreference.mapNotNull { group -> group.firstNotNullOfOrNull { byPkg[it] } }.take(4)
            val claude = claudePackages
                .mapNotNull { byPkg[it] }
                .maxByOrNull { e -> ranked.indexOf(e.packageName).let { if (it < 0) -1 else 1000 - it } }
            val hidden = dock.map { it.packageName }.toSet() + claudePackages
            val smart = ranked.filter { it !in hidden }.mapNotNull { byPkg[it] }.take(6)
                .ifEmpty { apps.filter { it.packageName !in hidden }.take(6) }
            _home.update {
                it.copy(smart = smart, dock = dock, claude = claude, usageGranted = ranker.hasPermission())
            }
        }
    }

    fun refreshExpenses() {
        // Settings > Expenses > Expenses page off: the SMS inbox is not read at all.
        if (!SakinSettings.get(getApplication()).value.expensesPage) { _exp.update { it.copy(loading = false) }; return }
        loadInFlight = true
        viewModelScope.launch {
            _exp.update {
                it.copy(loading = true, smsGranted = expenses.hasSmsPermission(), modelInstalled = expenses.gemma.isAvailable())
            }
            val rate = expenses.refreshUsdRate()
            val sig = expenses.signature()
            val snap = expenses.load()
            lastSignature = sig
            loadInFlight = false
            _exp.update { it.copy(loading = false, snapshot = snap, usdRate = rate) }
        }
    }

    fun runAi() {
        if (_exp.value.aiRunning || !expenses.gemma.isAvailable()) return
        if (!SakinSettings.get(getApplication()).value.aiCategorisation) return
        viewModelScope.launch {
            _exp.update { it.copy(aiRunning = true, aiDone = 0, aiTotal = it.pendingAi) }
            runCatching {
                expenses.runAi(_exp.value.snapshot) { done, total ->
                    _exp.update { it.copy(aiDone = done, aiTotal = total) }
                }
            }
            // The model holds ~1–2 GB; a launcher must stay light, so release it until next time.
            expenses.gemma.close()
            _exp.update { it.copy(aiRunning = false) }
            refreshExpenses()
        }
    }

    fun saveEdit(txn: Txn, r: EditorResult) {
        viewModelScope.launch {
            expenses.saveChoice(txn, r.status, r.category, r.applyToMerchant, r.amount)
            if (txn.manualId > 0 && r.status != Status.EXCLUDED) {
                expenses.addManual(
                    ManualEntry(txn.manualId, r.timestamp, r.amount,
                        if (r.status == Status.INCOME) Direction.IN else Direction.OUT, r.category, r.note)
                )
            }
            refreshExpenses()
        }
    }

    fun addManual(r: EditorResult) {
        if (r.status == Status.EXCLUDED) return
        viewModelScope.launch {
            expenses.addManual(
                ManualEntry(0, r.timestamp, r.amount,
                    if (r.status == Status.INCOME) Direction.IN else Direction.OUT, r.category, r.note)
            )
            refreshExpenses()
        }
    }

    override fun onCleared() {
        getApplication<Application>().getSystemService(LauncherApps::class.java).unregisterCallback(packageCallback)
        expenses.gemma.close()
    }

    companion object {
        val claudePackages = listOf("com.anthropic.aibo", "com.anthropic.claude")
        private val dockPreference = listOf(
            listOf("com.google.android.dialer"),
            listOf("com.whatsapp.w4b", "com.whatsapp"),
            listOf("com.google.android.apps.maps"),
            listOf("com.google.android.GoogleCamera"),
        )
        /** Apps that are opened by the system rather than by choice; never "smart" suggestions. */
        private val utilityPackages = setOf(
            "com.google.android.apps.nexuslauncher", "com.android.settings", "com.android.intentresolver",
            "com.google.android.gms", "android", "com.google.android.permissioncontroller",
            "com.google.android.packageinstaller", "com.android.systemui", "dev.bluehouse.enablevolte",
            "moe.shizuku.privileged.api", "com.truecaller",
        )
    }
}
