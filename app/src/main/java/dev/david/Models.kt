package dev.david

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The model list comes from whoever holds the key, not from a table shipped with the app.
 * OpenRouter is the only provider we can enumerate this way today.
 */
object Models {

    data class Item(
        val id: String,
        val name: String,
    )

    fun fetch(apiKey: String): List<Item> {
        val connection =
            (URL("https://openrouter.ai/api/v1/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $apiKey")
                connectTimeout = 15_000
                readTimeout = 20_000
            }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("The provider said ${connection.responseCode}.")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
            return (0 until data.length()).mapNotNull { i ->
                val model = data.optJSONObject(i) ?: return@mapNotNull null
                val id = model.optString("id")
                if (id.isBlank()) return@mapNotNull null
                Item(id, model.optString("name").ifBlank { id })
            }
        } finally {
            connection.disconnect()
        }
    }
}
