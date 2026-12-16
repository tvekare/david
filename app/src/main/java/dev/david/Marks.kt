package dev.david

/**
 * Whether a finished run belongs in the drawer as unread. Pure, because this is the rule that kept
 * being wrong: a chat that is on screen must not be marked, and a chat with no session path can be
 * neither matched nor marked.
 */
object Marks {
    fun shouldMark(
        session: String,
        visible: String?,
    ): Boolean {
        if (session.isBlank()) return false
        if (visible.isNullOrBlank()) return true
        return session != visible
    }
}
