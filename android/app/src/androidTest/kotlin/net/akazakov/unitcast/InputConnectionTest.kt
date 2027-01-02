package net.akazakov.unitcast

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What a keyboard does to the field through the connection that the real view gives it. */
class InputConnectionTest {
    @get:Rule
    val app = OpenedApp()

    private fun edit(change: InputConnection.() -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val view = checkNotNull(app.activity.window.decorView.findFocus()) { "Nothing has the focus" }
        checkNotNull(view.onCreateInputConnection(EditorInfo())) { "$view takes no text" }.change()
    }

    @Test
    fun aKeyboardThatDeletesHalfOfAnEmoji() {
        app.open()
        await("The keyboard is not there") { app.isKeyboardShown() }
        edit { commitText("5 km \uD83D\uDE00", 1) }
        await("The emoji is not in the field") { app.field.text == "5 km \uD83D\uDE00" }

        edit {
            deleteSurroundingText(1, 0)
            val last = checkNotNull(getTextBeforeCursor(1, 0)).single()
            assertTrue("The whole emoji is gone", last.isHighSurrogate())
        }
        app.device.waitForIdle()

        edit { deleteSurroundingText(MORE_THAN_ALL, 0) }
        await("The field is not empty") { app.field.text.isNullOrEmpty() }
        edit { commitText("123+4", 1) }
        assertEquals("127", app.find(By.text("127")).text)
    }

    private companion object {
        const val MORE_THAN_ALL = 100
    }
}
