package dev.david

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * The "david" entry in Android's text selection menu.
 *
 * It is a doorway, not a screen: the system starts it with the selected text, it hands that to
 * the chat and finishes before anything visible happens.
 */
class ProcessText : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        if (text.isNotBlank()) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }
}
