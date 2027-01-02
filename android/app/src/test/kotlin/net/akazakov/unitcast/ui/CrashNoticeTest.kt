package net.akazakov.unitcast.ui

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
import android.app.ApplicationExitInfo
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.work.testing.WorkManagerTestInitHelper
import net.akazakov.unitcast.MainActivity
import net.akazakov.unitcast.UnitcastApplication
import net.akazakov.unitcast.data.startReportsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.File

private const val PID = 4321
private const val WAIT_MILLIS = 20_000L

/** The notice in the real activity, after a crash that Android knows about. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-mdpi")
class CrashNoticeTest {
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
            .apply { writeText("0.1.54 (55)\n7 stone") }.setLastModified(System.currentTimeMillis() - 1_000)
        // The application looked for a crash before this one was there.
        app.services.crashes.find()
    }

    private fun opened(check: (ActivityScenario<MainActivity>) -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntil(WAIT_MILLIS) { isShown() }
            check(it)
        }

    private fun isShown() = rule.onAllNodes(hasTestTag(Tags.CRASH)).fetchSemanticsNodes().isNotEmpty()

    /** The text that another activity got, or that is in the file which the user has chosen. */
    private fun chosenFile(scenario: ActivityScenario<MainActivity>, file: File) = scenario.onActivity { activity ->
        val request = shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.action)
        assertTrue(request.intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty().startsWith("unitcast-crash-20"))
        val result = Intent().setData(Uri.fromFile(file))
        shadowOf(activity).receiveResult(request.intent, android.app.Activity.RESULT_OK, result)
    }

    @Test
    fun `the notice leaves the field alone and is not there while the user types`() = opened {
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        rule.onNodeWithTag(Tags.FIELD).performTextInput("8 oz")
        rule.waitForIdle()
        assertFalse(isShown())
        rule.onNodeWithTag(Tags.FIELD).performTextReplacement("")
        rule.waitForIdle()
        assertTrue(isShown())
        rule.onNodeWithContentDescription("Dismiss").performClick()
        rule.waitUntil(WAIT_MILLIS) { !isShown() }
    }

    @Test
    fun `the query stays out of the report after the user has typed`() = opened {
        rule.onNodeWithText("7 stone", substring = true).assertIsOn().performClick()
        rule.onNodeWithTag(Tags.FIELD).performTextInput("8 oz")
        rule.waitForIdle()
        assertFalse(isShown())
        rule.onNodeWithTag(Tags.FIELD).performTextReplacement("")
        rule.onNodeWithText("7 stone", substring = true).assertIsOff()
    }

    @Test
    fun `the user saves the report without the query`() = opened { scenario ->
        val file = app.cacheDir.resolve("chosen.txt")
        rule.onNodeWithText("7 stone", substring = true).performClick()
        rule.onNodeWithText("Save report").performClick()
        rule.waitForIdle()
        chosenFile(scenario, file)
        rule.waitUntil(WAIT_MILLIS) { !isShown() }
        assertTrue("Reason: exception" in file.readText())
        assertFalse("7 stone" in file.readText())
    }

    @Test
    fun `the user shares the report, and the notice stays`() = opened {
        rule.onNodeWithContentDescription("Share report").performClick()
        var chooser: Intent? = null
        rule.waitUntil(WAIT_MILLIS) {
            rule.waitForIdle()
            chooser = chooser ?: shadowOf(app).nextStartedActivity
            chooser?.action == Intent.ACTION_CHOOSER
        }
        val send = checkNotNull(chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        val uri = checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        val text = checkNotNull(app.contentResolver.openInputStream(uri)).use { it.reader().readText() }
        assertTrue(text, "Last query: 7 stone" in text && "App: 0.1.54 (55)" in text)
        assertTrue(isShown())
    }
}
