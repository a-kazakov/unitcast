package net.akazakov.unitcast.ui

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.akazakov.unitcast.data.CrashReports
import org.junit.Assert.assertEquals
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
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

private const val LEFT_MILLIS = 2_000L

/** The page is open when the report gets too old. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CrashReportExpiryTest {
    @get:Rule
    val rule = createComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val now = Instant.now()
    private var requests = mutableListOf<Int>()
    private var closed = 0

    /** Opens no other app. The test gives the answer of the user. */
    private val picker = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            requests += requestCode
        }
    }

    @Before
    fun openPage() {
        val exit = ApplicationExitInfoBuilder.newBuilder().setPid(1).setReason(ApplicationExitInfo.REASON_CRASH)
            .setImportance(IMPORTANCE_FOREGROUND)
            .setTimestamp((now - Duration.ofDays(1)).toEpochMilli() + LEFT_MILLIS)
        shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit.build())
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        val reports = CrashReports(app, CoroutineScope(Dispatchers.Unconfined), clock).apply { find() }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = picker
        }
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                CrashReportScreen(reports, onBack = { closed++ })
            }
        }
        rule.waitForIdle()
        assertEquals(0, closed)
    }

    private fun passTheDay() {
        rule.mainClock.advanceTimeBy(LEFT_MILLIS + 100)
        rule.waitForIdle()
    }

    @Test
    fun `the page closes`() {
        passTheDay()
        assertEquals(1, closed)
    }

    @Test
    fun `a file that the user is choosing still gets the report`() {
        val file = app.cacheDir.resolve("chosen.txt")
        rule.onNodeWithText("Save report").performClick()
        passTheDay()
        assertEquals(0, closed)
        rule.runOnIdle {
            picker.dispatchResult(requests.single(), Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        }
        rule.waitForIdle()
        assertTrue("Reason: exception" in file.readText())
        assertEquals(1, closed)
    }
}
