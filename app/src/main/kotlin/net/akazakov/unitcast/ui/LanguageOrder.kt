package net.akazakov.unitcast.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/** The [languages] on the screen, which change before [onChange] has stored them. One of them may follow the finger. */
internal class LanguageOrder(languages: List<String>, private val onChange: (List<String>) -> Unit) {
    var languages by mutableStateOf(languages)
        private set

    /** The language under the finger. */
    var moving by mutableStateOf<String?>(null)
        private set

    /** How far it is from its place in the list, in pixels. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** From the top of one row to the top of the next one. */
    var step = 1f

    private var stored = languages

    /** Changes with each touch, so that the animation after an earlier one stops. */
    private var touch = 0

    /** The list on the disk. After a change by the user it is the same one, so a row that still moves goes on. */
    fun show(stored: List<String>) {
        this.stored = stored
        languages = stored
    }

    /** Moves a [language] by the [distance]. After half the way to the next row, they change places. */
    fun drag(language: String, distance: Float) {
        touch++
        if (moving != language) {
            moving = language
            offset = 0f
        }
        val from = languages.indexOf(moving)
        val to = (from + ((offset + distance) / step).roundToInt()).coerceIn(languages.indices)
        languages = languages.moved(from, to)
        offset += distance - (to - from) * step
    }

    suspend fun drop(spec: FiniteAnimationSpec<Float>) {
        change(languages)
        val current = ++touch
        animate(offset, 0f, animationSpec = spec) { value, _ -> if (touch == current) offset = value }
        if (touch == current) moving = null
    }

    fun move(from: Int, to: Int): Boolean {
        change(languages.moved(from, to))
        return true
    }

    fun remove(language: String) = change(languages - language)

    private fun change(new: List<String>) {
        languages = new
        // A row that returns to its place changes nothing, and the list goes on following the keyboards.
        if (new != stored) {
            stored = new
            onChange(new)
        }
    }
}

private fun List<String>.moved(from: Int, to: Int): List<String> = toMutableList().apply { add(to, removeAt(from)) }
