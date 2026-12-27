package app.plumen.quick

import android.app.Activity
import android.os.Bundle

/** Where P.Lumen's own shortcuts, tiles, widgets and notifications enter the app; hands over to the main screen at once. */
class QuickActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        QuickCommand.handOver(this, intent)
        finish()
    }
}
