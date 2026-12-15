package dev.david

/**
 * Which model each kind of media uses. OpenRouter needs an explicit model per request, so these
 * are choices rather than something the provider infers. The defaults are the ones verified here.
 */
data class MediaSelection(
    val image: String = DEFAULT_IMAGE,
    val audio: String = DEFAULT_AUDIO,
    val music: String = DEFAULT_MUSIC,
    val video: String = DEFAULT_VIDEO,
) {
    companion object {
        const val DEFAULT_IMAGE = "google/gemini-3.1-flash-image"
        const val DEFAULT_AUDIO = "elevenlabs/eleven-v3"
        const val DEFAULT_MUSIC = "google/lyria-3-clip-preview"
        const val DEFAULT_VIDEO = "google/veo-3.1-fast"
    }
}
