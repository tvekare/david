package dev.david

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Handing a link to another app, the one way out of this one.
 *
 * Tools run in node, which cannot build an Intent, so a tool writes a request file and the app
 * answers it. The scheme list is short on purpose: a skill can describe an app's link, but it
 * cannot turn an arbitrary URI into an intent.
 */
object Opener {
    /** Always fine: they go to a handler the system already chose for everyone. */
    private val SCHEMES = setOf("http", "https", "mailto", "tel")

    fun watch(
        scope: CoroutineScope,
        context: Context,
        directory: File,
        awake: () -> Boolean,
        approved: (String) -> Boolean,
        approve: suspend (String, String) -> Boolean,
    ) {
        val queue = File(directory, "queue").apply { mkdirs() }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                val requests = queue.listFiles()?.sortedBy { it.name }.orEmpty()
                for (request in requests) {
                    val reply = File(queue, request.nameWithoutExtension + ".done")
                    if (!reply.exists()) {
                        reply.writeText(handle(context, request, awake(), approved, approve))
                    }
                    request.delete()
                }
                delay(200)
            }
        }
    }

    private suspend fun handle(
        context: Context,
        request: File,
        awake: Boolean,
        approved: (String) -> Boolean,
        approve: suspend (String, String) -> Boolean,
    ): String {
        val ask =
            runCatching { JSONObject(request.readText()) }.getOrNull()
                ?: return "That request could not be read."
        // An empty query means "list everything", so presence of the key is what matters.
        if (ask.has("find")) return apps(context, ask.optString("find"))
        if (ask.has("check")) return resolve(context, ask.optString("check"), ask.optString("package"))
        val uri = ask.optString("uri")
        val packageName = ask.optString("package").takeIf { it.isNotBlank() }
        if (uri.isNullOrBlank()) return "That link was empty, so nothing was opened."
        val scheme = uri.substringBefore(':').lowercase()
        // Android refuses to launch an activity from the background, and it does so silently.
        if (!awake) return "Android only allows another app to open while this one is on screen."
        if (scheme !in SCHEMES) {
            val app = packageName ?: return "Name the app for that link, so it goes to the right place."
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(app)
            val label =
                context.packageManager
                    .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo
                    ?.packageName
                    ?.let { pkg ->
                        runCatching {
                            context.packageManager
                                .getApplicationLabel(
                                    context.packageManager.getApplicationInfo(pkg, 0),
                                ).toString()
                        }.getOrDefault(pkg)
                    }
                    ?: return "That app is not installed, or it does not accept that link."
            val key = "$app|$scheme"
            if (!approved(key) && !approve(label, key)) return "Not opened."
        }
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        packageName?.let { intent.setPackage(it) }
        return try {
            context.startActivity(intent)
            "Opened it."
        } catch (e: ActivityNotFoundException) {
            if (packageName != null) {
                "That app is not installed, or it does not accept that link."
            } else {
                "Nothing on the phone handles that link."
            }
        }
    }

    /**
     * Answers whether a link has a home without leaving this app, so candidate shapes can be
     * tried before one of them throws the user into another app.
     */
    private fun resolve(
        context: Context,
        uri: String,
        packageName: String,
    ): String {
        if (uri.isBlank()) return "That link was empty."
        val scheme = uri.substringBefore(':').lowercase()
        // App-specific shapes are only meaningful together with their app.
        if (scheme !in SCHEMES && packageName.isBlank()) {
            return "Name the app for that link, so the test means something."
        }
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        packageName.takeIf { it.isNotBlank() }?.let { intent.setPackage(it) }
        val pm = context.packageManager
        val match =
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?: return "Nothing on the phone handles that link."
        val label =
            runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(match.activityInfo.packageName, 0)).toString()
            }.getOrDefault(match.activityInfo.packageName)
        return "Yes: $label handles it."
    }

    /**
     * Which apps are on the phone, so the model stops inventing them and stops announcing that
     * there is no browser. Only apps with a launcher entry are listed: those are the ones a
     * person means by "my music app", and the rest is none of a chat client's business.
     */
    private fun apps(
        context: Context,
        query: String,
    ): String {
        val pm = context.packageManager
        val launcher =
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found =
            pm
                .queryIntentActivities(launcher, PackageManager.MATCH_ALL)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .map { info -> pm.getApplicationLabel(info).toString() to info.packageName }
                .filter { (label, packageName) ->
                    query.isBlank() ||
                        label.contains(query, ignoreCase = true) ||
                        packageName.contains(query, ignoreCase = true)
                }.sortedBy { it.first.lowercase() }
        if (found.isEmpty()) return "No installed app matches \"$query\"."
        return found.joinToString("\n") { (label, packageName) -> "$label ($packageName)" }
    }
}
