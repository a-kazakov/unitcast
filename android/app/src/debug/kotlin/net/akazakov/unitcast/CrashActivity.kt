package net.akazakov.unitcast

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.runBlocking

/** Ends its process as a fault in the app does, with the text of the intent as the last query and in the message. */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val query = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        runBlocking { (application as UnitcastApplication).services.crashes.remember(query) }
        error("A crash for a test at $query")
    }
}
