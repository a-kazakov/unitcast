package net.akazakov.unitcast.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.akazakov.unitcast.model.Interpreter

/**
 * What one Enter may ask the model. It lives apart from the calculation, which starts anew when the screen turns or new
 * rates arrive: that neither ends the work of the model nor asks it again. Only for the main thread.
 */
internal class ModelQuestion(
    private val scope: CoroutineScope,
    private val interpreter: Interpreter,
    /** Gets the phrase and its formula, or `null` if there is none. */
    private val onAnswer: (String, String?) -> Unit,
) {
    private var phrase: String? = null
    private var work: Job? = null

    /** The user has pressed Enter after the [text]. A second Enter changes nothing while the model works. */
    fun allow(text: String) {
        if (phrase == text) return
        drop()
        phrase = text
    }

    fun isAllowed(text: String) = phrase == text

    /** Asks once, however often the calculation finds that it does not understand the phrase. */
    fun ask() {
        val asked = phrase ?: return
        if (work != null) return
        work = scope.launch {
            val formula = interpreter.formulaOf(asked)
            phrase = null
            work = null
            onAnswer(asked, formula)
        }
    }

    /** Ends the work, or the permission for it. */
    fun drop() {
        phrase = null
        work?.cancel()
        work = null
    }
}
