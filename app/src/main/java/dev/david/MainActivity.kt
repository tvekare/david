package dev.david

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class MainActivity : ComponentActivity() {
    private sealed interface Step {
        data object Permission : Step

        data object Folders : Step

        data object Loading : Step

        data class Ready(
            val chat: Chat,
        ) : Step
    }

    private sealed interface Outcome {
        data class Ready(
            val agent: Agent,
            val session: String?,
        ) : Outcome

        data class Problem(
            val text: String,
        ) : Outcome
    }

    private var agent: Agent? = null

    /** What the screen was built for; any change means a different app entirely. */
    private var bootedFor: String? = null

    private var step by mutableStateOf<Step>(Step.Loading)
    private var sessions by mutableStateOf<List<Sessions.Item>>(emptyList())
    private var skills by mutableStateOf<List<Skills.Item>>(emptyList())
    private var enterToSend by mutableStateOf(true)
    private var notifyFinished by mutableStateOf(false)
    private var selectMenu by mutableStateOf(false)
    private var savedKey by mutableStateOf<String?>(null)
    private var savedModel by mutableStateOf<String?>(null)
    private var savedMedia by mutableStateOf(MediaSelection())
    private var seedText: String? = null

    /** True while this launch came from another app's selection popover, so back returns there. */
    private var fromSelection by mutableStateOf(false)

    /** Chats visited before the current one, most recent last; back retraces them. */
    private val chatBack = mutableStateListOf<String>()

    /** Set while a back-originated switch is settling, so it does not push itself onto the stack. */
    private var retracing = false
    private var watching = false
    private var watchingLinks = false
    private var openAsk by mutableStateOf<OpenAsk?>(null)

    /** Approvals are per app and scheme, and remembered: the question is about the app, not the URI. */
    private val openApproved: MutableSet<String> by lazy {
        (prefs.getStringSet(OPEN_OK, emptySet()) ?: emptySet()).toMutableSet()
    }

    private class OpenAsk(
        val label: String,
        val key: String,
        val done: kotlinx.coroutines.CompletableDeferred<Boolean>,
    )

    private suspend fun askOpen(
        label: String,
        key: String,
    ): Boolean {
        val ask = OpenAsk(label, key, kotlinx.coroutines.CompletableDeferred())
        withContext(Dispatchers.Main) { openAsk = ask }
        val yes = ask.done.await()
        if (yes) {
            openApproved += ask.key
            prefs.edit().putStringSet(OPEN_OK, openApproved).apply()
        }
        return yes
    }

    private var openSession: String? = null

    /**
     * One runner per conversation, kept alive while it is working. Snapshot-backed, because a
     * plain map never recomposes, so a dot fed from it could not appear.
     */
    private val runners = androidx.compose.runtime.mutableStateMapOf<String, Chat>()
    private var currentKey: String? = null
    private var openingSession: String? = null
    private var pendingSwitch by mutableStateOf<String?>(null)
    private var foldersOpen by mutableStateOf(false)

    /** Chats that finished or queued work while you were looking elsewhere. */
    private var unread by mutableStateOf<Set<String>>(emptySet())

    private var folders by mutableStateOf<List<String>>(emptyList())
    private var chosen by mutableStateOf<Set<String>>(emptySet())

    private val prefs by lazy { getSharedPreferences("david", MODE_PRIVATE) }

    /** The key and model, encrypted with a keystore-backed master key. */
    private val secret by lazy { Secrets(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enterToSend = prefs.getBoolean(ENTER_TO_SEND, true)
        // One switch now: keep honouring either key from the older pair of toggles.
        notifyFinished = prefs.getBoolean(NOTIFY, prefs.getBoolean(NOTIFY_SOUND, false))
        selectMenu = prefs.getBoolean(SELECT_MENU, false)
        applySelectMenu()
        migratePlainKey()
        savedKey = secret.apiKey
        savedModel = secret.model
        savedMedia =
            MediaSelection(
                image = secret.media("image") ?: MediaSelection.DEFAULT_IMAGE,
                audio = secret.media("audio") ?: MediaSelection.DEFAULT_AUDIO,
                music = secret.media("music") ?: MediaSelection.DEFAULT_MUSIC,
                video = secret.media("video") ?: MediaSelection.DEFAULT_VIDEO,
            )
        // Selected text from the system popover, if that is how this launch started.
        seedText = intent?.getStringExtra(EXTRA_TEXT)
        // Derived from this intent every time: a plain launch must not inherit a previous
        // selection's back behaviour.
        fromSelection = seedText != null
        if (fromSelection) chatBack.clear()
        (step as? Step.Ready)?.chat?.let { applySeed(it) }
        intent?.getStringExtra(EXTRA_SESSION)?.let { session ->
            pendingSwitch = session
            Notifications.clear(this, session)
        }

        setContent {
            val dark = isSystemInDarkTheme()
            val colors =
                when {
                    Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(this)
                    Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(this)
                    dark -> darkColorScheme()
                    else -> lightColorScheme()
                }
            MaterialTheme(colorScheme = colors) {
                // Back from the folder chooser returns to the conversation instead of leaving
                // the app; there is nowhere further back to go.
                BackHandler(enabled = step is Step.Folders) {
                    currentKey?.let { key -> runners[key] }?.let { step = Step.Ready(it) }
                }
                // The splash is an overlay that fades out, not a screen that is swapped:
                // a crossfade between them showed a flash of nothing in between.
                // Keep the splash up long enough to be seen: unpacking from cache takes
                // milliseconds, and a blink reads as a glitch.
                LaunchedEffect(step) {
                }

                var splash by remember { mutableStateOf(true) }
                // Fade the outgoing transcript out, reboot, then let LaunchedEffect(step) fade in.
                LaunchedEffect(pendingSwitch) {
                    val path = pendingSwitch ?: return@LaunchedEffect
                    // Record where we came from, unless this switch IS the back step.
                    if (!retracing) {
                        val from = currentKey
                        if (from != null && from != path && from != "current" && File(from).isFile) {
                            if (chatBack.lastOrNull() != from) chatBack.add(from)
                        }
                    }
                    retracing = false

                    // A runner that is already alive is reused. Switching back to a chat
                    // that is still working must never restart its engine.
                    val alive = runners[path]
                    if (alive != null) {
                        currentKey = path
                        rememberOpen(path)
                        step = Step.Ready(alive)
                        // Idle engines are closed to save memory; reopening a chat must give it one
                        // back, or its field stays disabled for good.
                        if (!alive.usable) {
                            openSession = path
                            bootedFor = null
                            val outcome = withContext(Dispatchers.IO) { boot(Roots.read(filesDir)) }
                            if (outcome is Outcome.Ready) alive.attach(outcome.agent)
                        }
                        pendingSwitch = null
                        return@LaunchedEffect
                    }

                    val opened =
                        Chat(
                            initialAgent = null,
                            scope = lifecycleScope,
                            onSwitch = { p -> pendingSwitch = p },
                            onAttention = {
                                if (path != currentKey) {
                                    Notifications.finished(
                                        this@MainActivity,
                                        "Needs your answer",
                                        path,
                                        sound = true,
                                    )
                                }
                            },
                            onEnd = { engineGone() },
                            onSettled = { onRunnerSettled(path) },
                            onBusy = { working ->
                                if (working) {
                                    DavidService.start(this@MainActivity)
                                } else if (runners.values.none { it.busy }) {
                                    DavidService.stop(this@MainActivity)
                                }
                            },
                        )
                    opened.sessionKey = path
                    opened.show(Sessions.history(File(path)))
                    step = Step.Ready(opened)

                    runners[path] = opened
                    currentKey = path
                    rememberOpen(path)
                    enforceCap(keep = path)
                    openSession = path
                    bootedFor = null

                    val outcome = withContext(Dispatchers.IO) { boot(Roots.read(filesDir)) }
                    if (outcome is Outcome.Ready) opened.attach(outcome.agent)

                    // Cleared last: clearing it earlier restarts this effect and cancels the
                    // fade, which left the transcript at alpha 0 forever.
                    pendingSwitch = null
                }

                val startedAt = remember { SystemClock.elapsedRealtime() }
                // Any step that is not Loading has something to show: on a fresh install that is the
                // all-files request or the folder chooser, and the splash was covering both.
                LaunchedEffect(step) {
                    if (step !is Step.Loading) {
                        val elapsed = SystemClock.elapsedRealtime() - startedAt
                        delay((SPLASH_MS - elapsed).coerceAtLeast(0))
                        splash = false
                    }
                }

                // Opaque: during a fade, both layers are translucent, and whatever is behind
                // them shows through. Without this the transition blends into the window.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    when (val current = step) {
                        Step.Permission -> AskForFiles { Roots.requestAllFiles(this@MainActivity) }
                        Step.Folders ->
                            ChooseFolders(
                                folders = folders,
                                chosen = chosen,
                                onToggle = ::toggle,
                                onDone = ::save,
                                onBack = {
                                    currentKey?.let { key -> runners[key] }?.let { step = Step.Ready(it) }
                                },
                            )
                        Step.Loading -> Unit
                        is Step.Ready ->
                            App(
                                chat = current.chat,
                                sessions = sessions,
                                skills = skills,
                                root = filesDir,
                                enterToSend = enterToSend,
                                onEnterToSend = ::applyEnterToSend,
                                onSkillsChanged = ::refreshSessions,
                                onSaveKey = ::saveKey,
                                folders = folders,
                                chosenFolders = chosen,
                                foldersOpen = foldersOpen,
                                onToggleFolder = ::toggle,
                                onApplyFolders = ::applyFolders,
                                onDismissFolders = { foldersOpen = false },
                                fetchModels = { key ->
                                    withContext(Dispatchers.IO) { runCatching { Models.fetch(key) } }
                                },
                                onConfirmUndo = ::clearUndo,
                                savedKey = savedKey,
                                savedModel = savedModel,
                                savedMedia = savedMedia,
                                busySessions = runners.filterValues { it.busy }.keys,
                                unreadSessions = unread,
                                onFolders = ::editFolders,
                                notifyFinished = notifyFinished,
                                onNotifyFinished = ::applyNotifyFinished,
                                fromSelection = fromSelection,
                                // A selection launch is a detour: back leaves the app
                                // entirely rather than dropping a seeded chat into recents.
                                onLeaveChat = { finishAndRemoveTask() },
                                canGoBack = chatBack.isNotEmpty(),
                                onBack = {
                                    chatBack.removeLastOrNull()?.let { previous ->
                                        retracing = true
                                        pendingSwitch = previous
                                    }
                                },
                                selectMenu = selectMenu,
                                onSelectMenu = ::chooseSelectMenu,
                            )
                    }

                    openAsk?.let { ask ->
                        AlertDialog(
                            onDismissRequest = {
                                ask.done.complete(false)
                                openAsk = null
                            },
                            title = { Text("Open it in ${ask.label}?") },
                            text = {
                                Text(
                                    "david wants to hand a link to ${ask.label}. Allowing it means " +
                                        "this will not ask again for that app.",
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        ask.done.complete(true)
                                        openAsk = null
                                    },
                                ) { Text("Allow") }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        ask.done.complete(false)
                                        openAsk = null
                                    },
                                ) { Text("Not now") }
                            },
                        )
                    }

                    AnimatedVisibility(
                        visible = splash,
                        enter = fadeIn(tween(1)),
                        exit = fadeOut(tween(420)),
                    ) { Preparing() }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // Selected text from the system popover, if that is how this launch started.
        seedText = intent?.getStringExtra(EXTRA_TEXT)
        // Derived from this intent every time: a plain launch must not inherit a previous
        // selection's back behaviour.
        fromSelection = seedText != null
        if (fromSelection) chatBack.clear()
        (step as? Step.Ready)?.chat?.let { applySeed(it) }
        intent?.getStringExtra(EXTRA_SESSION)?.let { session ->
            pendingSwitch = session
            Notifications.clear(this, session)
        }
    }

    override fun onResume() {
        super.onResume()
        watchLinks()
        advance()
    }

    /**
     * A selection arrives as a new chat with the text already in the field. An engine that was
     * just started is not asked to reset its session: that request is what used to leave a send
     * waiting forever.
     */
    private fun applySeed(chat: Chat) {
        val text = seedText ?: return
        if (!chat.usable) {
            // An idle runner has no engine behind it, and a disabled field would swallow the
            // selection. Bring a fresh one up; the seed applies when it is ready.
            openSession = null
            currentKey = null
            bootedFor = null
            advance()
            return
        }
        seedText = null
        // A selection starts a new chat. The reset is asynchronous, but a send now waits for
        // it, so the two no longer race.
        chat.newChat()
        chat.draft = text
    }

    /** Links are handed out while the app is on screen; see Opener for why. */
    private fun watchLinks() {
        if (watchingLinks) return
        watchingLinks = true
        Opener.watch(
            lifecycleScope,
            this,
            File(filesDir, "open"),
            awake = { !isFinishing && !isDestroyed && hasWindowFocus() },
            approved = { openApproved.contains(it) },
            approve = { label, key -> askOpen(label, key) },
        )
    }

    /** Re-evaluated on every resume, so returning from Settings is enough. */
    private fun advance() {
        val roots = Roots.read(filesDir)
        val key = "${Roots.hasAllFiles()}|${roots.joinToString(":")}"
        if (key == bootedFor) return

        bootedFor = key
        agent?.close()
        agent = null

        // Come back to where you were. The remembered chat wins over "newest file": an engine
        // started without a session writes a new, empty one, and that file is newer.
        if (currentKey == null && openSession == null) {
            val remembered = prefs.getString(LAST_OPEN, null)?.takeIf { File(it).isFile }
            openSession =
                remembered
                    ?: Sessions
                        .list(filesDir)
                        .firstOrNull()
                        ?.file
                        ?.path
        }

        when {
            !Roots.hasAllFiles() -> step = Step.Permission
            roots.isEmpty() -> {
                folders = Roots.topLevel()
                chosen = emptySet()
                step = Step.Folders
            }
            else -> {
                refreshSessions()
                resumeUnfinished()
                load(roots)
            }
        }
    }

    /**
     * Forces a re-boot on the next resume rather than restarting immediately: a loop of
     * spawn-die-spawn would be worse than a single quiet retry.
     */
    private fun engineGone() {
        if (!isFinishing && !isDestroyed) bootedFor = null
    }

    private fun applyEnterToSend(send: Boolean) {
        enterToSend = send
        prefs.edit().putBoolean(ENTER_TO_SEND, send).apply()
    }

    /** Empty the undo store: snapshots are a convenience, not a record. */
    private fun clearUndo() {
        runCatching { File(filesDir, "undo").deleteRecursively() }
        android.widget.Toast
            .makeText(this, "Undo cache cleared", android.widget.Toast.LENGTH_SHORT)
            .show()
    }

    /** Move a key left by an older install out of plaintext, then delete the file. */
    private fun migratePlainKey() {
        if (secret.apiKey != null) return
        val legacy = File(filesDir, "opts.json")
        if (!legacy.isFile) return
        runCatching {
            val opts = JSONObject(legacy.readText())
            secret.apiKey = opts.optString("apiKey").ifBlank { null }
            secret.model = opts.optString("model").ifBlank { null }
        }
        legacy.delete()
    }

    /** Write the key and model, then reboot the engine so the next turn uses them. */
    private fun saveKey(
        key: String,
        model: String,
        media: MediaSelection,
    ) {
        secret.apiKey = key
        secret.model = model
        secret.setMedia("image", media.image)
        secret.setMedia("audio", media.audio)
        secret.setMedia("music", media.music)
        secret.setMedia("video", media.video)
        savedKey = key
        savedModel = model
        savedMedia = media
        agent?.close()
        agent = null
        bootedFor = null
        pendingSwitch = null
        advance()
    }

    /** The selection entry is an activity the system offers; disabling the component removes it
     * from every app's popover without reinstalling. */
    private fun applySelectMenu() {
        packageManager.setComponentEnabledSetting(
            ComponentName(this, ProcessText::class.java),
            if (selectMenu) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    private fun chooseSelectMenu(on: Boolean) {
        selectMenu = on
        prefs.edit().putBoolean(SELECT_MENU, on).apply()
        applySelectMenu()
    }

    private fun applyNotifyFinished(on: Boolean) {
        notifyFinished = on
        prefs.edit().putBoolean(NOTIFY, on).apply()
        if (on) Notifications.ensureChannels(this)
    }

    /** At most two engines thinking at once; idle ones give up their process first. */
    private fun enforceCap(keep: String) {
        // Idle runners are cheap to rebuild from their session file, so only the visible one is
        // kept warm. Without this they accumulated, one per chat you had opened.
        runners.forEach { (key, runner) ->
            if (key != keep && !runner.busy) runner.shutdown()
        }
        val busy = runners.filterValues { it.busy }
        if (busy.size <= MAX_BUSY) return
        val victims = busy.filterKeys { it != keep }.keys.toList()
        for (key in victims.take(busy.size - MAX_BUSY)) {
            runners[key]?.shutdown()
        }
    }

    /** The file pi just created for this engine, if it has appeared yet. */
    private fun newestSessionSince(started: Long): String? {
        repeat(60) {
            val file =
                File(filesDir, "sessions")
                    .listFiles { f -> f.isFile && f.lastModified() >= started - 1_000 }
                    ?.maxByOrNull { it.lastModified() }
            if (file != null) return file.path
            Thread.sleep(50)
        }
        return null
    }

    /** One place decides what a finished run means, so no chat can be built without it. */
    private fun onRunnerSettled(session: String) {
        refreshSessions()
        // A chat that never learned its session path settles without one; the file it just
        // wrote is the newest, so that is where it is.
        val key =
            session.ifBlank {
                Sessions
                    .list(filesDir)
                    .firstOrNull()
                    ?.file
                    ?.path ?: return
            }
        val visible = (step as? Step.Ready)?.chat?.sessionKey ?: currentKey
        android.util.Log.i(
            "david",
            "settled key=${key.substringAfterLast("/")} visible=${visible?.substringAfterLast("/")} mark=${Marks.shouldMark(key, visible)}",
        )
        if (!Marks.shouldMark(key, visible)) return
        unread = unread + key
        android.util.Log.i("david", "unread now ${unread.size}: $key")
        if (prefs.getBoolean(NOTIFY, false)) {
            Notifications.finished(
                this,
                Sessions.titleOf(key),
                key,
                sound = true,
            )
        }
    }

    private fun rememberOpen(path: String) {
        unread = unread - path
        Notifications.clear(this, path)
        if (path.isBlank() || path == "current") return
        prefs.edit().putString(LAST_OPEN, path).apply()
    }

    /**
     * Watch for unfinished ledgers: sweep at start, then keep looking, because a tool can
     * queue work at any point in a conversation.
     */
    private fun resumeUnfinished() {
        if (watching) return
        watching = true
        lifecycleScope.launch {
            while (true) {
                val pending = withContext(Dispatchers.IO) { Jobs.unfinished(filesDir) }
                for ((file, job) in pending) {
                    val done = Jobs.run(filesDir, file, job)
                    val left = done.remaining.size
                    (step as? Step.Ready)
                        ?.chat
                        ?.takeIf { currentKey == (job.session ?: currentKey) }
                        ?.note(
                            if (left == 0) {
                                "Picked up where the interrupted job stopped and finished it."
                            } else {
                                "Tried the interrupted job again and left $left for next time."
                            },
                        )
                    Notifications.finished(
                        this@MainActivity,
                        if (left == 0) "Finished picking up where it stopped" else "Stopped again with $left left",
                        job.session ?: job.id,
                        sound = true,
                    )
                    refreshSessions()
                }
                delay(3_000)
            }
        }
    }

    private fun refreshSessions() {
        lifecycleScope.launch {
            sessions = withContext(Dispatchers.IO) { Sessions.list(filesDir) }
            skills = withContext(Dispatchers.IO) { Skills.list(filesDir) }
        }
    }

    private fun toggle(path: String) {
        chosen = if (path in chosen) chosen - path else chosen + path
    }

    /** Reopen the chooser with what is already granted, so access can change later. */
    private fun editFolders() {
        folders = Roots.topLevel()
        chosen = Roots.read(filesDir).toSet()
        foldersOpen = true
    }

    private fun applyFolders() {
        foldersOpen = false
        save()
    }

    private fun save() {
        if (chosen.isEmpty()) return
        Roots.write(filesDir, chosen.sorted())
        // Come back to the conversation you were in, now with the new set of folders.
        openSession = currentKey
        bootedFor = null
        advance()
    }

    private fun load(roots: List<String>) {
        // Never blank the screen to re-boot: keep whatever is showing until the new
        // runner is ready, then swap.
        if (step !is Step.Ready) step = Step.Loading
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) { boot(roots) }
            step =
                when (outcome) {
                    is Outcome.Ready ->
                        Step.Ready(
                            Chat(
                                initialAgent = outcome.agent,
                                scope = lifecycleScope,
                                onEnd = { engineGone() },
                                onSettled = { onRunnerSettled(outcome.session ?: currentKey ?: "") },
                                // Only asks; the fade+reboot happens where a frame clock exists.
                                onSwitch = { path -> pendingSwitch = path },
                                onBusy = { working ->
                                    if (working) DavidService.start(this@MainActivity) else DavidService.stop(this@MainActivity)
                                },
                            ).also { next ->
                                // The chat we are leaving stays on screen, handed over for the mix.
                                (openingSession ?: outcome.session)?.let { path ->
                                    rememberOpen(path)
                                    next.sessionKey = path
                                    val turns =
                                        runCatching {
                                            Sessions.history(File(path))
                                        }.getOrElse { emptyList() }
                                    next.show(turns)
                                }
                                // Register it, so the dot and reuse work for the chat you
                                // start on too, not only for ones you switch to.
                                applySeed(next)
                                val key = outcome.session ?: currentKey ?: "current"
                                currentKey = key
                                runners[key] = next
                            },
                        )
                    is Outcome.Problem -> Step.Ready(Chat.stub(outcome.text, lifecycleScope))
                }
        }
    }

    private fun boot(roots: List<String>): Outcome {
        val root = filesDir
        val started = System.currentTimeMillis()
        Bootstrap(this, root, File(applicationInfo.nativeLibraryDir), runtimeStamp()).ensure()

        val apiKey = secret.apiKey ?: return Outcome.Problem(NO_OPTS)
        val model = secret.model ?: return Outcome.Problem(NO_OPTS)

        // A reboot must continue the chat on screen. Only an explicit New chat leaves this
        // null, and only then should the engine create a session of its own; otherwise every
        // restart started a fresh file while the transcript still showed the old one.
        val target = openSession ?: currentKey ?: prefs.getString(LAST_OPEN, null)
        val a = Agent(root, File(applicationInfo.nativeLibraryDir), apiKey, model, roots, target, savedMedia)
        a.missingRuntime()?.let { return Outcome.Problem("Runtime problem — $it") }
        a.start()
        agent = a

        // The engine writes a session file as it starts; knowing its path is what lets the
        // drawer key a runner correctly and the transcript crossfade on identity.
        val session = target ?: newestSessionSince(started)
        // One-shot: leaving it set made every later reboot reopen the old conversation.
        openingSession = target
        openSession = null
        return Outcome.Ready(a, session)
    }

    /**
     * lastUpdateTime changes on every install, versionCode only on releases. Keying on
     * both means a dev reinstall with the same versionCode still refreshes the runtime
     * instead of silently keeping stale assets.
     */
    private fun runtimeStamp(): String {
        val info = packageManager.getPackageInfo(packageName, 0)
        return "${info.longVersionCode}-${info.lastUpdateTime}"
    }

    override fun onDestroy() {
        agent?.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SESSION = "session"
        const val EXTRA_TEXT = "david_text"
        const val NO_OPTS = "Enter an API key and pick a model in Settings."
        const val SPLASH_MS = 900L
        const val MAX_BUSY = 2
        const val LAST_OPEN = "last_open"
        const val NOTIFY = "notify_finished"
        const val SELECT_MENU = "select_menu"
        const val NOTIFY_SOUND = "notify_sound"
        const val ENTER_TO_SEND = "enter_to_send"
        const val OPEN_OK = "open_approved"
    }
}
