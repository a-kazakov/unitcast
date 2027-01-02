package net.akazakov.unitcast

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What only a device has: its keyboard, its Back, its clipboard and its rotation, while the model works. */
class ModelQueryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext.applicationContext as ModelApplication
    private lateinit var activity: Activity
    private lateinit var keyboardSetting: String

    private val field get() = find(By.clazz("android.widget.EditText"))
    private val asking = By.desc(app.getString(R.string.on_device_model))
    private val interpreted = By.desc(app.getString(R.string.interpreted))

    @Before
    fun open() {
        // The emulator has a keyboard of its own, and Android would hide the one on the screen.
        keyboardSetting = device.executeShellCommand("settings get secure $KEYBOARD_SETTING").trim()
        device.executeShellCommand("settings put secure $KEYBOARD_SETTING 1")
        val start = Intent(instrumentation.targetContext, MainActivity::class.java)
        activity = instrumentation.startActivitySync(start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("the keyboard") { isKeyboardShown() }
    }

    @After
    fun close() {
        device.executeShellCommand(
            if (keyboardSetting == "null") {
                "settings delete secure $KEYBOARD_SETTING"
            } else {
                "settings put secure $KEYBOARD_SETTING $keyboardSetting"
            },
        )
        device.setOrientationNatural()
        device.unfreezeRotation()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        device.wait(Until.gone(By.pkg(activity.packageName)), TIMEOUT_MILLIS)
        app.model.questions.tryReceive()
    }

    @Test
    fun backEndsTheWorkOfTheModelAndKeepsTheKeyboard() {
        val question = ask(PHRASE)
        device.pressBack()
        assertTrue(question.wasCancelled())
        assertTrue(device.wait(Until.gone(asking), TIMEOUT_MILLIS))
        assertTrue("the keyboard stays", isKeyboardShown())
        assertEquals(PHRASE, field.text)
        find(By.text(app.getString(R.string.unknown_word)))
        // The next one is for the keyboard.
        device.pressBack()
        waitFor("no keyboard") { !isKeyboardShown() }
        assertFalse(activity.isFinishing)
    }

    @Test
    fun typingEndsTheWorkOfTheModel() {
        val question = ask(PHRASE)
        device.pressKeyCode(KeyEvent.KEYCODE_7)
        assertTrue(question.wasCancelled())
        assertTrue(device.wait(Until.gone(asking), TIMEOUT_MILLIS))
        // A slow device repeats the key.
        assertTrue(field.text, field.text.startsWith(PHRASE + "7"))
        assertFalse(device.hasObject(interpreted))
    }

    @Test
    fun aPastedTextReplacesThePhrase() {
        val question = ask(PHRASE)
        instrumentation.runOnMainSync {
            val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("", "3 km in m"))
        }
        device.pressKeyCode(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        device.pressKeyCode(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        find(By.textContains("3,000"))
        assertTrue(question.wasCancelled())
        assertEquals("3 km in m", field.text)
        assertFalse(device.hasObject(asking))
        assertFalse(device.hasObject(interpreted))
    }

    @Test
    fun aTurnOfTheScreenAsksNothingNewAndTheFormulaIsInTheHistory() {
        val question = ask(PHRASE)
        device.setOrientationLeft()
        device.waitForIdle()
        find(asking)
        device.setOrientationNatural()
        device.waitForIdle()
        find(asking)
        assertNull("one Enter is one question", app.model.questions.tryReceive().getOrNull())
        question.answer.complete("5 km → m")
        find(interpreted)
        find(By.textContains("5,000"))

        find(By.desc(app.getString(R.string.clear))).click()
        assertTrue(device.wait(Until.gone(interpreted), TIMEOUT_MILLIS))
        find(By.desc(app.getString(R.string.more_options))).click()
        find(By.text(app.getString(R.string.history))).click()
        find(By.textContains("5 km")).click()
        find(By.textContains("5,000"))
        assertEquals("5 km → m", field.text)
        assertFalse("the engine alone answers", device.hasObject(interpreted))
        assertNull(app.model.questions.tryReceive().getOrNull())
    }

    /** Types the [phrase] and presses Enter. */
    private fun ask(phrase: String): PendingModel.Question {
        field.text = phrase
        device.waitForIdle()
        device.pressEnter()
        val question = runBlocking { withTimeout(TIMEOUT_MILLIS) { app.model.questions.receive() } }
        assertEquals(phrase, question.phrase)
        find(asking)
        assertTrue(isKeyboardShown())
        return question
    }

    private fun PendingModel.Question.wasCancelled() =
        runBlocking { withTimeout(TIMEOUT_MILLIS) { isCancelled.await() } }

    private fun find(selector: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MILLIS)) { "$selector is not on the screen" }

    private fun isKeyboardShown() = "mInputShown=true" in device.executeShellCommand("dumpsys input_method")

    private fun waitFor(what: String, isTrue: () -> Boolean) {
        val end = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (!isTrue()) {
            check(System.currentTimeMillis() < end) { "There is no end to waiting for $what" }
            device.waitForIdle()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
        const val KEYBOARD_SETTING = "show_ime_with_hard_keyboard"

        /** No engine reads it. */
        const val PHRASE = "xyzzy runs 5 km"
    }
}
