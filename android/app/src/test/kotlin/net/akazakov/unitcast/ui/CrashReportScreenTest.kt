package net.akazakov.unitcast.ui

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
import android.app.ApplicationExitInfo
import android.content.Intent
import android.net.Uri
import android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
import android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.work.testing.WorkManagerTestInitHelper
import net.akazakov.unitcast.MainActivity
import net.akazakov.unitcast.R
import net.akazakov.unitcast.UnitcastApplication
import net.akazakov.unitcast.data.startReportsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder
import org.robolectric.shadows.ShadowToast
import java.io.File

private const val PID = 4321
private const val QUERY = "7 stone"
private const val WAIT_MILLIS = 20_000L

/** The report in the real activity, after a crash that Android knows about. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-mdpi")
class CrashReportScreenTest {
    @get:Rule
    val rule = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as UnitcastApplication

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        startReportsProvider(app)
        val exit = ApplicationExitInfoBuilder.newBuilder().setPid(PID).setReason(ApplicationExitInfo.REASON_CRASH)
            .setImportance(IMPORTANCE_FOREGROUND).setTimestamp(System.currentTimeMillis())
        shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit.build())
        app.noBackupFilesDir.resolve("crashes").apply { mkdirs() }.resolve("$PID.query")
            .apply { writeText("0.1.54 (55)\n$QUERY") }.setLastModified(System.currentTimeMillis() - 1_000)
        // The application looked for a crash before this one was there.
        app.services.crashes.find()
    }

    private fun opened(check: (ActivityScenario<MainActivity>) -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use {
            openReport()
            check(it)
        }

    private fun openReport() {
        rule.openPage(R.string.settings)
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText("Crash report").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Crash report").performScrollTo().performClick()
        rule.onNodeWithTag(Tags.CRASH_SCREEN).assertExists()
        rule.waitUntil(WAIT_MILLIS) {
            rule.onAllNodes(hasText(QUERY, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun goBack() {
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
    }

    /** The text that another activity got, or that is in the file which the user has chosen. */
    private fun chosenFile(scenario: ActivityScenario<MainActivity>, file: File) = scenario.onActivity { activity ->
        val request = shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.action)
        assertTrue(request.intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty().startsWith("unitcast-crash-20"))
        val result = Intent().setData(Uri.fromFile(file))
        shadowOf(activity).receiveResult(request.intent, android.app.Activity.RESULT_OK, result)
    }

    @Test
    fun `the main screen says nothing about the crash, and back leads there`() = opened {
        goBack()
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
        goBack()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        rule.onAllNodes(hasText("crash", substring = true, ignoreCase = true)).assertCountEquals(0)
    }

    @Test
    fun `Android opens the keyboard with the window only where there is a field`() = opened { scenario ->
        fun state(): Int {
            var mode = 0
            scenario.onActivity { mode = it.window.attributes.softInputMode }
            assertNotEquals("The window has to keep its size rule", 0, mode and SOFT_INPUT_MASK_ADJUST)
            return mode and SOFT_INPUT_MASK_STATE
        }
        assertEquals(SOFT_INPUT_STATE_ALWAYS_HIDDEN, state())
        goBack()
        assertEquals(SOFT_INPUT_STATE_ALWAYS_HIDDEN, state())
        goBack()
        assertEquals(SOFT_INPUT_STATE_ALWAYS_VISIBLE, state())
    }

    @Test
    fun `the query stays out of the report after the user has left the page`() = opened {
        rule.onNodeWithText(QUERY, substring = true).assertIsOn().performClick()
        goBack()
        goBack()
        openReport()
        rule.onNodeWithText(QUERY, substring = true).assertIsOff()
    }

    @Test
    fun `the user saves the report without the query`() = opened { scenario ->
        val file = app.cacheDir.resolve("chosen.txt")
        rule.onNodeWithText(QUERY, substring = true).performClick()
        rule.onNodeWithText("Save report").performClick()
        rule.waitForIdle()
        chosenFile(scenario, file)
        rule.waitUntil(WAIT_MILLIS) { file.exists() && "Reason: exception" in file.readText() }
        assertFalse(QUERY in file.readText())
        // The report can be taken again.
        rule.onNodeWithText("Save report").assertExists()
    }

    @Test
    fun `a message says that the report could not be saved`() = opened { scenario ->
        rule.onNodeWithText("Save report").performClick()
        rule.waitForIdle()
        chosenFile(scenario, app.cacheDir.resolve("missing/chosen.txt"))
        rule.waitUntil(WAIT_MILLIS) {
            rule.waitForIdle()
            ShadowToast.getTextOfLatestToast() == app.getString(R.string.report_not_saved)
        }
    }

    @Test
    fun `the user shares the report, and can do it again`() = opened {
        rule.onNodeWithText("Share report").performClick()
        var chooser: Intent? = null
        rule.waitUntil(WAIT_MILLIS) {
            rule.waitForIdle()
            chooser = chooser ?: shadowOf(app).nextStartedActivity
            chooser?.action == Intent.ACTION_CHOOSER
        }
        val send = checkNotNull(chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        val uri = checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        val text = checkNotNull(app.contentResolver.openInputStream(uri)).use { it.reader().readText() }
        assertTrue(text, "Last query: $QUERY" in text && "App: 0.1.54 (55)" in text)
        goBack()
        rule.onNodeWithText("Crash report").assertExists()
    }
}
