package app.moneta.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Hands an app shortcut over to [MainActivity]. The launcher starts a shortcut with `FLAG_ACTIVITY_CLEAR_TASK`: aimed at
 * [MainActivity] itself, it would destroy an open form before the form could ask about what was typed.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(intent).setClass(this, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }
}
