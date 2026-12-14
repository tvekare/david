package dev.david

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : ComponentActivity() {
    private var agent: Agent? = null

    private sealed interface Outcome {
        data class Ready(
            val agent: Agent,
        ) : Outcome

        data class Problem(
            val text: String,
        ) : Outcome
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        var preparing by mutableStateOf(true)
        var chat by mutableStateOf<Chat?>(null)

        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) { boot() }
            preparing = false
            chat =
                when (outcome) {
                    is Outcome.Ready -> Chat(outcome.agent, lifecycleScope)
                    is Outcome.Problem -> Chat.stub(outcome.text, lifecycleScope)
                }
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
                val c = chat
                if (c == null) Preparing() else ChatScreen(c)
            }
        }
    }

    /** Runs off the main thread: unpacking 57 MB of assets would otherwise ANR. */
    private fun boot(): Outcome {
        val root = filesDir
        Bootstrap(this, root, runtimeStamp()).ensure()

        val optsFile = File(root, "opts.json")
        if (!optsFile.isFile) return Outcome.Problem(NO_OPTS)

        val opts = JSONObject(optsFile.readText())
        val apiKey = opts.optString("apiKey")
        val model = opts.optString("model")
        if (apiKey.isBlank() || model.isBlank()) return Outcome.Problem(NO_OPTS)

        val a = Agent(root, File(applicationInfo.nativeLibraryDir), apiKey, model, roots(root))
        a.missingRuntime()?.let { return Outcome.Problem("Runtime problem — $it") }
        a.start()
        agent = a
        return Outcome.Ready(a)
    }

    /**
     * Granted folders, persisted so the gate sees the same list every launch. Until the
     * picker exists this is written by hand: ["/storage/emulated/0/Pictures"].
     */
    private fun roots(root: File): List<String> =
        runCatching {
            val array = JSONArray(File(root, "roots.json").readText())
            (0 until array.length()).map { array.getString(it) }
        }.getOrElse { emptyList() }

    /**
     * lastUpdateTime changes on every install, versionCode only on releases. Keying on
     * both means a dev reinstall with the same versionCode still refreshes the runtime
     * instead of silently keeping stale assets.
     */
    private fun runtimeStamp(): String {
        val info = packageManager.getPackageInfo(packageName, 0)

        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return "$code-${info.lastUpdateTime}"
    }

    override fun onDestroy() {
        agent?.close()
        super.onDestroy()
    }

    private companion object {
        const val NO_OPTS = "Set apiKey and model in opts.json, then reopen."
    }
}
