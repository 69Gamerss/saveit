package app.saveit

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Takes shared links and is never seen. The main screen used to take them itself, and for that it had to be the only
 * one of its kind. Then Android closed everything above it whenever the user came back through the app's icon.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
            // The same intent as the icon sends. With another one, the icon would later open a second main screen.
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(this, MainActivity::class.java)
                .putExtra(MainActivity.LINK, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
