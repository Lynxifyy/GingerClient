package com.ginger.client.ui.shell

import android.content.Context
import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ginger.client.core.ClientBridge
import com.ginger.client.core.Engine
import com.ginger.client.core.LaunchEvent
import com.ginger.client.core.LaunchOptions
import com.ginger.client.core.LuauExec
import com.ginger.client.core.RealClientBridge
import com.ginger.client.data.Experience
import com.ginger.client.data.ExperienceStore
import com.ginger.client.data.LuauModule
import com.ginger.client.data.RobloxAccount
import com.ginger.client.data.RobloxAccountStore
import com.ginger.client.data.RobloxApi
import com.ginger.client.data.RobloxCookieStore
import com.ginger.client.data.ModuleStore
import com.ginger.client.data.ProfileMeta
import com.ginger.client.data.ProfileMetas
import com.ginger.client.data.Settings
import com.ginger.client.data.SettingsRepository
import com.ginger.client.diag.Diag
import com.ginger.client.studio.StudioState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Tab(val label: String) {
    Launch("Launch"),
    Mods("Luau mods"),
    Studio("Studio"),
    Account("Account"),
    Logs("Logs"),
    Settings("Settings"),
    /** Full-bleed embedded Roblox. Not in the rail; opened by a successful embedded launch. */
    Game("Game"),
}

sealed interface LaunchState {
    data object Idle : LaunchState
    data object Running : LaunchState
    data object Launched : LaunchState
    data object Failed : LaunchState
}

class AppState(context: Context) {
    val settingsRepo = SettingsRepository(context)
    val moduleStore = ModuleStore(context)
    val experienceStore = ExperienceStore(context)
    val accountStore = RobloxAccountStore(context)
    val cookieStore = RobloxCookieStore(context)
    val engine = Engine()
    /** Document runtime behind play mode: server Scripts plus a replicated client. */
    val studioDoc = StudioState(context)
    var gameVmStatus by mutableStateOf("not attached")
    val host = com.ginger.client.host.RobloxHost(context)
    val bridge: ClientBridge = RealClientBridge(context, engine, settingsRepo, moduleStore, host)
    val appContext: Context = context.applicationContext

    init {
        // Diagnostics first: everything after this is captured, including a crash.
        // The host status is built on demand instead: scanning the mapped image
        // does not belong on the startup path.
        Diag.install(appContext)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val choreographer = Choreographer.getInstance()
    private var reportingFrames = false
    private var lastFrameNanos = 0L
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!reportingFrames) return
            val deltaMs = if (lastFrameNanos == 0L) 0.0 else (frameTimeNanos - lastFrameNanos) / 1_000_000.0
            lastFrameNanos = frameTimeNanos
            if (deltaMs > 0.0) engine.reportGameFrame(deltaMs, engine.stats.value.thermal)
            choreographer.postFrameCallback(this)
        }
    }

    // Navigation with real back/forward history.
    private val history = mutableStateListOf(Tab.Launch)
    private var pos by mutableIntStateOf(0)
    val tab: Tab get() = history[pos]
    val canBack: Boolean get() = pos > 0
    val canForward: Boolean get() = pos < history.lastIndex
    fun go(t: Tab) {
        if (t == tab) return
        while (history.size > pos + 1) history.removeAt(history.lastIndex)
        history.add(t); pos++
    }
    fun back() { if (canBack) pos-- }
    fun forward() { if (canForward) pos++ }
    var infoOpen by mutableStateOf(false)

    // Experience library for the Launch grid.
    var experiences by mutableStateOf(experienceStore.all())
        private set
    var selectedPlace by mutableStateOf<Long?>(experiences.firstOrNull()?.placeId)
    var experienceQuery by mutableStateOf("")
    var addExperienceError by mutableStateOf<String?>(null)

    // Live Roblox search. The local library remains the offline fallback.
    var searchResults by mutableStateOf<List<Experience>>(emptyList())
        private set
    var searchLoading by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var searchNext by mutableStateOf<String?>(null)
        private set
    private var searchJob: Job? = null

    // The public profile linked to this device. Roblox's own login stays inside Roblox.
    var account by mutableStateOf(accountStore.load())
        private set
    var accountLoading by mutableStateOf(false)
        private set
    var accountError by mutableStateOf<String?>(null)
        private set
    var signInOpen by mutableStateOf(false)
        private set
    var inprocReport by mutableStateOf<String?>(null)

    fun addExperience(input: String) {
        val id = ExperienceStore.parsePlaceId(input)
        if (id == null) { addExperienceError = "Paste a place id or a roblox.com/games link."; return }
        addExperienceError = null
        if (experiences.any { it.placeId == id }) { selectedPlace = id; return }
        experiences = listOf(Experience(id, "Place $id")) + experiences
        selectedPlace = id
        experienceStore.save(experiences)
        scope.launch {
            RobloxApi.lookup(id)?.let { found ->
                experiences = experiences.map { if (it.placeId == id) found.copy(lastPlayed = it.lastPlayed) else it }
                experienceStore.save(experiences)
            }
        }
    }

    /** Debounced by the caller. Empty query clears results and shows the local library. */
    fun searchExperiences(query: String, append: Boolean = false) {
        if (query.isBlank()) {
            searchJob?.cancel(); searchResults = emptyList(); searchNext = null; searchError = null; searchLoading = false
            return
        }
        searchJob?.cancel()
        searchJob = scope.launch {
            searchLoading = true
            searchError = null
            val page = withContext(Dispatchers.IO) { RobloxApi.search(query, if (append) searchNext.orEmpty() else "") }
            if (page == null) {
                searchError = "Roblox search is unavailable right now. Your library still works."
                searchLoading = false
                return@launch
            }
            searchResults = if (append) searchResults + page.items else page.items
            searchNext = page.nextPageToken
            if (searchResults.isEmpty()) searchError = "No experiences matched \"$query\"."
            searchLoading = false
        }
    }

    fun loadMoreSearch() {
        val q = experienceQuery
        if (q.isNotBlank() && searchNext != null) searchExperiences(q, append = true)
    }

    /** Search results can arrive without a place id; resolve it before launch. */
    fun selectExperience(e: Experience) {
        if (e.placeId != 0L) {
            selectedPlace = e.placeId
            if (experiences.none { it.placeId == e.placeId }) {
                experiences = listOf(e) + experiences
                experienceStore.save(experiences)
            }
            return
        }
        scope.launch {
            val p = withContext(Dispatchers.IO) { RobloxApi.placeId(e.universeId) }
            if (p != null) {
                selectedPlace = p
                val resolved = e.copy(placeId = p)
                if (experiences.none { it.placeId == p }) {
                    experiences = listOf(resolved) + experiences
                    experienceStore.save(experiences)
                }
            } else {
                addExperienceError = "Could not resolve that experience's place id."
            }
        }
    }

    /** Open Ginger's secure Roblox sign-in WebView. */
    fun openSignIn() { signInOpen = true; accountError = null }

    fun closeSignIn() { signInOpen = false }

    /**
     * Validate a `.ROBLOSECURITY` session and replace the public-only cache with the
     * authenticated account: real description, favorites, social links and counters.
     */
    fun signInWithCookie(rawCookie: String) {
        val cookie = RobloxApi.cleanCookie(rawCookie)
        if (cookie.isBlank()) { accountError = "Roblox did not return a session."; return }
        accountLoading = true
        accountError = null
        scope.launch {
            // Only a failed authenticated/ call proves the session is dead. A profile lookup
            // that fails on a flaky network used to be reported as a rejected cookie and
            // deleted it, signing the user out for a dropped connection.
            val live = withContext(Dispatchers.IO) { RobloxApi.authenticated(cookie) != null }
            if (!live) {
                accountError = "Roblox rejected that session. Sign in again."
                cookieStore.clear()
                accountLoading = false
                return@launch
            }
            cookieStore.save(cookie)
            val profile = withContext(Dispatchers.IO) { RobloxApi.account(cookie) }
            if (profile == null) {
                accountError = "Signed in, but the profile could not be loaded. Check the connection and refresh."
            } else {
                account = profile
                accountStore.save(profile)
                accountError = null
                signInOpen = false
            }
            accountLoading = false
        }
    }

    fun refreshAccount() {
        val cookie = cookieStore.load() ?: return
        signInWithCookie(cookie)
    }

    fun probeInProcess() {
        inprocReport = "Probing Roblox package, native libraries, and dex..."
        scope.launch {
            inprocReport = withContext(Dispatchers.IO) { com.ginger.client.host.inproc.RobloxInProcessHost.probe(appContext) }
        }
    }

    fun unlinkAccount() {
        account = null
        accountError = null
        cookieStore.clear()
        accountStore.clear()
    }

    fun removeExperience(placeId: Long) {
        experiences = experiences.filter { it.placeId != placeId }
        if (selectedPlace == placeId) selectedPlace = experiences.firstOrNull()?.placeId
        experienceStore.save(experiences)
    }

    // Studio editor buffer, shared by the Studio tab and the Luau side panel.
    var studioTarget by mutableStateOf<LuauModule?>(null)
    var studioDraft by mutableStateOf("ginger.log(1, 'hello from studio')\nprint(ginger.stats())")
    var studioOutputTab by mutableIntStateOf(0)
    var launchState by mutableStateOf<LaunchState>(LaunchState.Idle)
    var launchProgress by mutableFloatStateOf(0f)
    var launchStep by mutableStateOf("")
    var lastError by mutableStateOf<String?>(null)
    val launchLog = mutableStateListOf<LaunchLogLine>()
    private var lastLogText: String? = null

    fun appendLaunchLog(text: String, pct: Float, error: Boolean = false) {
        if (text == lastLogText && !error) return
        lastLogText = text
        val at = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        launchLog += LaunchLogLine(at, text, pct.coerceIn(0f, 1f), error)
        if (launchLog.size > 200) launchLog.removeAt(0)
    }

    var modules by mutableStateOf<List<LuauModule>>(emptyList())
        private set
    var enabledIds by mutableStateOf<Set<String>>(emptySet())
        private set

    var editing by mutableStateOf<LuauModule?>(null)
    var consoleOpen by mutableStateOf(false)

    init {
        refreshModules()
        if (cookieStore.load() != null) refreshAccount()
    }

    fun refreshModules() {
        modules = moduleStore.all()
        if (enabledIds.isEmpty()) {
            enabledIds = modules.filter { it.defaultEnabled }.map { it.id }.toSet()
        }
    }

    val settings: Settings get() = settingsRepo.settings.value

    fun updateSettings(transform: (Settings) -> Settings) {
        settingsRepo.update(transform)
        applyToEngine(settingsRepo.settings.value)
    }

    private fun applyToEngine(s: Settings) {
        if (!engine.isRunning) return
        engine.setTargetFps(s.effectiveCap)
        engine.setSetting("resolution_scale", s.resolutionScale.toDouble())
        engine.setSetting("quality_tier", s.qualityTier.toDouble())
        engine.setSetting("thermal_guard", if (s.thermalGuard) 1.0 else 0.0)
        engine.setSetting("shaders", if (s.shaders) 1.0 else 0.0)
        engine.setSetting("adaptive_scale", if (s.adaptive) 1.0 else 0.0)
        engine.setSetting("unlock_fps", if (s.fpsUnlock) 1.0 else 0.0)
    }

    fun toggleModule(id: String, on: Boolean) {
        enabledIds = if (on) enabledIds + id else enabledIds - id
        engine.setModule(id, on)
    }

    fun saveModule(module: LuauModule) {
        moduleStore.save(module)
        refreshModules()
        if (engine.isRunning) {
            engine.loadModule(moduleStore.manifestJson(module), module.source)
            engine.setModule(module.id, module.id in enabledIds)
        }
    }

    fun deleteModule(id: String) {
        moduleStore.delete(id)
        enabledIds = enabledIds - id
        if (engine.isRunning) engine.unloadModule(id)
        refreshModules()
    }

    fun runSnippet(source: String) {
        engine.runScript("studio", source)
    }

    // Play mode output, kept apart from the engine log so [server] and [client]
    // lines stay readable next to the client VM's output.
    var studioPlayLog by mutableStateOf("")
        private set
    var studioPlaying by mutableStateOf(false)
        private set
    private var playJob: Job? = null

    private fun appendPlayLog(lines: List<String>) {
        if (lines.isEmpty()) return
        val merged = (studioPlayLog.lines() + lines).filter { it.isNotEmpty() }
        studioPlayLog = merged.takeLast(200).joinToString("\n")
    }

    /** Run a snippet as a server Script in its own world. */
    fun runOnServer(source: String) {
        scope.launch { appendPlayLog(studioDoc.runOnServer(source)) }
    }

    /** Start play: server Scripts run, the client gets a replica and its LocalScripts. */
    fun playStudio() {
        if (playJob?.isActive == true) return
        studioPlaying = true
        playJob = scope.launch {
            appendPlayLog(studioDoc.play())
            while (studioPlaying) {
                appendPlayLog(studioDoc.tick(16L, false))
                delay(16)
            }
            appendPlayLog(studioDoc.stopPlay())
            studioPlaying = false
        }
    }

    fun stopStudio() {
        studioPlaying = false
    }

    /** Queue a chunk for the game's own Luau VM (see core/LuauExec). */
    fun runInGame(source: String) {
        LuauExec.execute(source)
        gameVmStatus = LuauExec.status()
    }

    /** Probe librosblox.so for the Luau anchors this build exposes. */
    fun attachGameVm() {
        gameVmStatus = "scanning..."
        scope.launch {
            val report = LuauExec.scan(appContext)
            gameVmStatus = if (report.startsWith("ok")) LuauExec.attach(appContext) else report
        }
    }

    fun launch() {
        if (launchState is LaunchState.Running) return
        launchState = LaunchState.Running
        launchProgress = 0f
        launchStep = "Preparing"
        lastError = null
        launchLog.clear()
        lastLogText = null
        appendLaunchLog("Preparing launch", 0f)
        val s = settingsRepo.settings.value
        val options = LaunchOptions(
            profileId = s.profileId,
            fpsUnlock = s.fpsUnlock,
            luauMods = s.luauMods,
            modMenu = s.modMenu,
            shaders = s.shaders,
            quality = s.quality,
            fpsCap = s.effectiveCap,
            resolutionScale = s.resolutionScale,
            placeId = selectedPlace,
            launchMode = s.launchMode,
        )
        scope.launch {
            // A launch that never reports back (missing activity, dead binder) left the
            // button disabled with no way out. The watchdog only reports; a slow embedded
            // boot that finishes later still flips the state to Launched.
            val guard = launch {
                delay(LAUNCH_WATCHDOG_MS)
                if (launchState is LaunchState.Running) {
                    val reason = "Launch did not finish within ${LAUNCH_WATCHDOG_MS / 1000} seconds."
                    lastError = reason
                    launchState = LaunchState.Failed
                    appendLaunchLog(reason, launchProgress, error = true)
                }
            }
            val ok = runCatching {
                bridge.launch(options) { event ->
                when (event) {
                    is LaunchEvent.Progress -> {
                        launchStep = event.step
                        launchProgress = event.pct
                        appendLaunchLog(event.step, event.pct)
                    }
                    is LaunchEvent.Failed -> {
                        lastError = event.reason
                        launchState = LaunchState.Failed
                        appendLaunchLog(event.reason, launchProgress, error = true)
                    }
                    LaunchEvent.Launched -> {
                        launchState = LaunchState.Launched
                        appendLaunchLog("Roblox launched", 1f)
                        if (host.isActive) go(Tab.Game)
                        selectedPlace?.let { id ->
                            experiences = experiences.map { if (it.placeId == id) it.copy(lastPlayed = System.currentTimeMillis()) else it }
                            experienceStore.save(experiences)
                        }
                    }
                }
                }
            }.getOrElse { t ->
                val reason = "Launch failed: ${t.message ?: t.javaClass.simpleName}"
                lastError = reason
                appendLaunchLog(reason, launchProgress, error = true)
                false
            }
            guard.cancel()
            if (!ok && launchState is LaunchState.Running) {
                if (lastError == null) lastError = "Launch did not start."
                launchState = LaunchState.Failed
            }
        }
    }

    fun addProfile(name: String, color: String = "ember", icon: String = "account", note: String = "") {
        val n = name.trim().replace(",", "").take(24)
        if (n.isEmpty() || n in settings.profileList) return
        updateSettings { st ->
            val meta = ProfileMetas.parse(st.profileMeta) + (n to ProfileMeta(n, color, icon, note))
            st.copy(profiles = (st.profileList + n).joinToString(","), profileId = n, profileMeta = ProfileMetas.encode(meta))
        }
    }

    fun removeProfile(name: String) {
        if (settings.profileList.size <= 1) return
        updateSettings { st ->
            val left = st.profileList - name
            val meta = ProfileMetas.parse(st.profileMeta) - name
            st.copy(
                profiles = left.joinToString(","),
                profileId = if (st.profileId == name) left.first() else st.profileId,
                profileMeta = ProfileMetas.encode(meta),
            )
        }
    }

    /** Rename and restyle one profile. The active profile follows the rename. */
    fun updateProfile(oldName: String, newName: String, color: String, icon: String, note: String): Boolean {
        val n = newName.trim().replace(",", "").take(24)
        if (n.isEmpty()) return false
        if (n != oldName && n in settings.profileList) return false
        updateSettings { st ->
            val names = st.profileList.map { if (it == oldName) n else it }
            val meta = ProfileMetas.parse(st.profileMeta).toMutableMap()
            meta.remove(oldName)
            meta[n] = ProfileMeta(n, color, icon, note)
            st.copy(
                profiles = names.joinToString(","),
                profileId = if (st.profileId == oldName) n else st.profileId,
                profileMeta = ProfileMetas.encode(meta),
            )
        }
        return true
    }

    fun duplicateProfile(name: String) {
        val base = "${name} copy"
        var candidate = base
        var i = 2
        while (candidate in settings.profileList) { candidate = "$base $i"; i++ }
        val meta = settings.profile(name)
        addProfile(candidate, meta.color, meta.icon, meta.note)
    }

    /** Stop the embedded Roblox session (or just clear state for an external launch). */
    fun stopGame() {
        host.stop()
        resetLaunch()
        if (tab == Tab.Game) go(Tab.Launch)
    }

    fun resetLaunch() {
        launchState = LaunchState.Idle
        launchProgress = 0f
        launchStep = ""
        launchLog.clear()
        lastLogText = null
    }

    fun setFrameReporting(enabled: Boolean) {
        if (enabled == reportingFrames) return
        reportingFrames = enabled
        lastFrameNanos = 0L
        if (enabled) choreographer.postFrameCallback(frameCallback)
    }

    fun shutdown() {
        setFrameReporting(false)
        bridge.stop()
        host.shutdown()
    }

    private companion object {
        /** Longer than a cold embedded boot on a low-end phone, short enough to fail visibly. */
        const val LAUNCH_WATCHDOG_MS = 180_000L
    }
}


data class LaunchLogLine(
    val at: String,
    val text: String,
    val pct: Float,
    val error: Boolean = false,
)
