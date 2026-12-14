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
import androidx.lifecycle.lifecycleScope
import org.json.JSONObject
import java.io.File

class MainActivity : ComponentActivity() {

    private var agent: Agent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val opts = runCatching { JSONObject(File(filesDir, "opts.json").readText()) }.getOrNull()
        val apiKey = opts?.optString("apiKey").orEmpty()
        val model = opts?.optString("model").orEmpty()

        val chat: Chat = when {
            apiKey.isEmpty() || model.isEmpty() ->
                Chat.stub("Set apiKey and model in opts.json, then reopen.", lifecycleScope)

            else -> {
                val a = Agent(filesDir, apiKey, model)
                agent = a
                val missing = a.missingRuntime()
                if (missing != null) {
                    Chat.stub("Runtime not found — $missing", lifecycleScope)
                } else {
                    a.start()
                    Chat(a, lifecycleScope)
                }
            }
        }

        setContent {
            val dark = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(this)
                Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(this)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) {
                ChatScreen(chat)
            }
        }
    }

    override fun onDestroy() {
        agent?.close()
        super.onDestroy()
    }
}
