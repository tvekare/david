package dev.david

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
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
    private val SCHEMES = setOf("http", "https", "mailto", "tel")

    fun watch(
        scope: CoroutineScope,
        context: Context,
        directory: File,
        awake: () -> Boolean,
    ) {
        val queue = File(directory, "queue").apply { mkdirs() }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                val requests = queue.listFiles()?.sortedBy { it.name }.orEmpty()
                for (request in requests) {
                    val reply = File(queue, request.nameWithoutExtension + ".done")
                    if (!reply.exists()) reply.writeText(handle(context, request, awake()))
                    request.delete()
                }
                delay(200)
            }
        }
    }

    private fun handle(
        context: Context,
        request: File,
        awake: Boolean,
    ): String {
        val uri = runCatching { JSONObject(request.readText()).optString("uri") }.getOrNull()
        if (uri.isNullOrBlank()) return "That link was empty, so nothing was opened."
        val scheme = uri.substringBefore(':').lowercase()
        if (scheme !in SCHEMES) return "I can open web, mail and phone links, but not that one."
        // Android refuses to launch an activity from the background, and it does so silently.
        if (!awake) return "Android only allows another app to open while this one is on screen."
        return try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            "Opened it."
        } catch (e: ActivityNotFoundException) {
            "Nothing on the phone handles that link."
        }
    }
}
