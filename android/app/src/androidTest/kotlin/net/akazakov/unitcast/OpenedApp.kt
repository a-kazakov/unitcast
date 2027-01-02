package net.akazakov.unitcast

import android.app.Activity
import android.content.Intent
import android.os.ParcelFileDescriptor.AutoCloseInputStream
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource

private const val TIMEOUT_MILLIS = 10_000L
private const val PAUSE_MILLIS = 100L

/** The app on the screen of a real device, from [open] to the end of the test. */
class OpenedApp : ExternalResource() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device: UiDevice = UiDevice.getInstance(instrumentation)
    lateinit var activity: Activity
        private set
    val field: UiObject2 get() = find(By.clazz("android.widget.EditText"))

    fun open() {
        val start = Intent(instrumentation.targetContext, MainActivity::class.java)
        activity = instrumentation.startActivitySync(start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        device.waitForIdle()
    }

    override fun after() {
        if (!::activity.isInitialized) return
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        device.wait(Until.gone(By.pkg(activity.packageName)), TIMEOUT_MILLIS)
    }

    fun find(selector: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MILLIS)) { "$selector is not on the screen" }

    /** Types with the keys, so the field has to have the focus. */
    fun type(text: String) {
        shell("input text $text")
    }

    fun isKeyboardShown(): Boolean = "mInputShown=true" in shell("dumpsys input_method")
}

/** Waits until something [isThere], and fails with [what] is wrong if it does not come. */
fun await(what: String, isThere: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
    fun isThereNow() = try {
        isThere()
    } catch (_: StaleObjectException) {
        // The screen has changed between finding and reading.
        false
    }
    while (!isThereNow()) {
        assertTrue(what, SystemClock.uptimeMillis() < end)
        SystemClock.sleep(PAUSE_MILLIS)
    }
}

/** What the [command] prints. It has the rights of adb, but no shell reads it, so there are no quotes and no pipes. */
internal fun shell(command: String): String {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    return AutoCloseInputStream(automation.executeShellCommand(command)).reader().use { it.readText() }
}
