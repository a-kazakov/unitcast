package net.akazakov.unitcast.parser.rules.numberword

import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import java.math.BigDecimal

/** Adds up number words from left to right, as long as they form one number. */
internal class Cardinal {
    private var finished = BigDecimal.ZERO

    /** The number below the last scale. */
    private var group: BigDecimal? = null
    private var smallestScale: BigDecimal? = null
    var last: NumberWordKind? = null
        private set

    val value: BigDecimal get() = finished + (group ?: BigDecimal.ZERO)

    /** Starts with a word such as an article that stands for one of the next word. */
    fun startWithOne() {
        group = BigDecimal.ONE
    }

    /** Takes one more word, or returns `false` if the number ends before it. */
    fun accept(word: NumberWord): Boolean {
        val isAccepted = when (word.kind) {
            NumberWordKind.Unit -> last.allowsUnit(word.value) && add(word.value)
            NumberWordKind.Ten -> (last == null || last in multiples) && add(word.value)
            NumberWordKind.Hundred, NumberWordKind.Dozen -> last != NumberWordKind.Hundred && multiply(word.value)
            NumberWordKind.Scale -> finishGroup(word.value)
            NumberWordKind.Fraction -> false
        }
        if (isAccepted) last = word.kind
        return isAccepted
    }

    private fun NumberWordKind?.allowsUnit(value: BigDecimal): Boolean = when (this) {
        null, NumberWordKind.Hundred, NumberWordKind.Scale -> true
        NumberWordKind.Ten -> value.signum() > 0 && value < BigDecimal.TEN
        else -> false
    }

    private fun add(value: BigDecimal): Boolean {
        group = (group ?: BigDecimal.ZERO) + value
        return true
    }

    private fun multiply(value: BigDecimal): Boolean {
        group = (group ?: BigDecimal.ONE) * value
        return true
    }

    /** Scales have to get smaller: a million, then a thousand. */
    private fun finishGroup(scale: BigDecimal): Boolean {
        val isSmaller = smallestScale.let { it == null || scale < it }
        if (isSmaller) {
            finished += (group ?: BigDecimal.ONE) * scale
            group = null
            smallestScale = scale
        }
        return isSmaller
    }

    private companion object {
        val multiples = setOf(NumberWordKind.Hundred, NumberWordKind.Scale)
    }
}
