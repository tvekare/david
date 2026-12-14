package dev.david

import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import org.json.JSONArray
import java.io.File

/**
 * Which folders the agent may touch. This is the gate's entire configuration — the
 * extension reads the same list from DAVID_ROOTS.
 */
object Roots {
    private const val FILE = "roots.json"

    fun read(root: File): List<String> =
        runCatching {
            val array = JSONArray(File(root, FILE).readText())
            (0 until array.length()).map { array.getString(it) }
        }.getOrElse { emptyList() }

    fun write(
        root: File,
        paths: List<String>,
    ) {
        File(root, FILE).writeText(JSONArray(paths).toString())
    }

    fun hasAllFiles(): Boolean = Environment.isExternalStorageManager()

    /** Opens the one settings page that can grant it. Nothing we can grant ourselves. */
    fun requestAllFiles(activity: ComponentActivity) {
        val intent =
            android.content.Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", activity.packageName, null),
            )
        runCatching { activity.startActivity(intent) }
    }

    /**
     * Top-level folders the user recognises. "Android" and dot-folders are hidden: the
     * first is app bookkeeping, the second is noise.
     */
    fun topLevel(): List<String> {
        val base = Environment.getExternalStorageDirectory() ?: return emptyList()
        return base
            .listFiles()
            .orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }
            .sortedBy { it.name.lowercase() }
            .map { it.absolutePath }
    }

    fun nameOf(path: String): String = path.substringAfterLast('/').ifBlank { path }
}
