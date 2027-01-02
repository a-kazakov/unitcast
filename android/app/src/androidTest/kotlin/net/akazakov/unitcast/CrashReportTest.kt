package net.akazakov.unitcast

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val QUERY = "7 stone"
private const val READER = "Report reader"

/** Older than all files of a test, so earlier reports are kept. */
private const val MARK = "/data/local/tmp/unitcast-crash-test"

/** Finds the reports that the test has saved with the file picker, which are in shared storage. */
private const val SAVED_FILES = "find /sdcard/ -name unitcast-crash-* -newer $MARK"

/** Another process of the app has crashed, and another app gets the report. */
class CrashReportTest {
    @get:Rule
    val app = OpenedApp()
    private val crash get() = checkNotNull(crashes.crash.value)

    /** JVM tests cover the report text, with and without the query. */
    @Test
    fun theUserClosesTheListOfAppsAndThenAnotherAppReadsTheReport() {
        crash.choose(withQuery = true)
        app.open()
        openReport()
        openListOfApps()
        app.device.pressBack()
        app.awaitFocus()
        // The title of a page is visible at any scroll position.
        app.find(By.text(context.getString(R.string.crash_report)))
        assertFalse("The keyboard covers a page without a field", app.isKeyboardShown())
        app.device.pressBack()
        app.find(By.text(context.getString(R.string.settings)))
        app.device.pressBack()
        await("The keyboard does not come back") { app.field.isFocused && app.isKeyboardShown() }
        app.type("123+4")
        app.find(By.text("127"))
        assertEquals("123+4", app.field.text)

        openReport()
        openListOfApps().click()
        val report = app.find(By.textStartsWith("Crash report of")).text
        assertTrue(report, "Last query: $QUERY" in report && "A crash for a test at $QUERY" in report)
        assertTrue(report, "at net.akazakov.unitcast.CrashActivity.onCreate" in report)
    }

    @Test
    fun theUserSavesTheReportUnderAnotherName() {
        crash.choose(withQuery = false)
        app.open()
        openReport()
        shell("touch $MARK")
        try {
            app.find(By.text(context.getString(R.string.save_report))).click()
            val name = app.find(By.clazz("android.widget.EditText"))
            name.click()
            await("The keyboard does not open") { app.isKeyboardShown() }
            name.text = "unitcast-crash-edited.txt"
            app.find(By.res("android", "button1").enabled(true)).click()
            app.awaitFocus()
            app.find(By.text(context.getString(R.string.save_report)))
            await("The keyboard covers a page without a field") { !app.isKeyboardShown() }
            await("The report is not saved") { "IllegalStateException: [query]" in saved() }
            assertFalse(saved(), QUERY in saved())
        } finally {
            shell("$SAVED_FILES -delete")
            shell("rm $MARK")
        }
    }

    private fun openReport() {
        app.find(By.desc(context.getString(R.string.more_options))).click()
        app.find(By.text(context.getString(R.string.settings))).click()
        app.find(By.text(context.getString(R.string.exchange_rates)))
        app.scrollTo(context.getString(R.string.crash_report)).click()
        app.find(By.text(context.getString(R.string.share_report)))
    }

    /** The text of all saved reports. */
    private fun saved() = shell("$SAVED_FILES -exec cat {} +")

    /** Returns the other app in the list, which may have it below its first rows. */
    private fun openListOfApps(): UiObject2 {
        app.find(By.text(context.getString(R.string.share_report))).click()
        val device = app.device
        // A swipe before the list is there can close it.
        await("The list does not open") { !app.activity.hasWindowFocus() }
        device.waitForIdle()
        return app.scrollTo(READER)
    }

    companion object {
        private val context = InstrumentationRegistry.getInstrumentation().targetContext
        private val crashes = (context.applicationContext as UnitcastApplication).services.crashes

        /** Only once, because Android treats an app that crashes again and again differently. */
        @BeforeClass
        @JvmStatic
        fun crash() {
            // Older versions keep file times only to the second.
            val start = Instant.now().truncatedTo(ChronoUnit.SECONDS)
            val fault = Intent(context, CrashActivity::class.java).putExtra(Intent.EXTRA_TEXT, QUERY)
            context.startActivity(fault.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            await("The crash is not known") {
                crashes.find()
                crashes.crash.value.let { it != null && it.time >= start && it.query == QUERY }
            }
            // Some versions show a message on top of the app, and the process only ends when it is closed.
            await("The process does not end") {
                shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
                shell("pidof ${context.packageName}:crash").isBlank()
            }
        }
    }
}
