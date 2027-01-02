package net.akazakov.unitcast

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val QUERY = "7 stone"
private const val READER = "Report reader"

/** Each takes 5 ms. */
private const val SWIPE_STEPS = 40

/** Another process of the app has crashed, and another app gets the report. */
class CrashReportTest {
    @get:Rule
    val app = OpenedApp()
    private val crash get() = checkNotNull(crashes.crash.value)

    @Before
    fun open() {
        crash.choose(withQuery = true)
        app.open()
    }

    @Test
    fun anotherAppReadsTheReport() {
        val report = shared()
        assertTrue(report, "Last query: $QUERY" in report && "A crash for a test at $QUERY" in report)
        assertTrue(report, "at net.akazakov.unitcast.CrashActivity.onCreate" in report)
    }

    @Test
    fun anotherAppReadsTheReportWithoutTheQuery() {
        app.find(By.textContains(QUERY)).click()
        await("The tick is still there") { !crash.withQuery.value }
        val report = shared()
        assertTrue(report, "IllegalStateException: [query]" in report)
        assertFalse(report, QUERY in report)
    }

    @Test
    fun theUserLeavesTheListOfAppsAndTypesOn() {
        openListOfApps()
        app.device.pressBack()
        await("The keyboard does not come back") { app.field.isFocused && app.isKeyboardShown() }
        app.type("123+4")
        app.find(By.text("127"))
        assertEquals("123+4", app.field.text)
    }

    /** Returns the other app in the list, which may have it below its first rows. */
    private fun openListOfApps(): UiObject2 {
        app.find(By.desc(context.getString(R.string.share_report))).click()
        val device = app.device
        await("The list does not open") { !device.hasObject(By.clazz("android.widget.EditText")) }
        await("$READER is not in the list") {
            device.hasObject(By.text(READER)).also { isThere ->
                val x = device.displayWidth / 2
                val height = device.displayHeight
                if (!isThere) device.swipe(x, height * 4 / 5, x, height / 3, SWIPE_STEPS)
            }
        }
        device.waitForIdle()
        return app.find(By.text(READER))
    }

    /** What the other app shows after the user has chosen it. */
    private fun shared(): String {
        openListOfApps().click()
        return app.find(By.textStartsWith("Crash report of")).text
    }

    companion object {
        private val context = InstrumentationRegistry.getInstrumentation().targetContext
        private val crashes = (context.applicationContext as UnitcastApplication).services.crashes

        /** Only once, because Android treats an app that crashes again and again in another way. */
        @BeforeClass
        @JvmStatic
        fun crash() {
            // Older versions keep the times of files only in seconds.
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

        @AfterClass
        @JvmStatic
        fun dismiss() {
            crashes.crash.value?.let(crashes::dismiss)
        }
    }
}
