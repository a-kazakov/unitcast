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

    /** Everything before the last myriad, including it. */
    private var myriads = BigDecimal.ZERO
    private var smallestMyriad: BigDecimal? = null

    val value: BigDecimal get() = myriads + finished + (group ?: BigDecimal.ZERO)

    /** Starts with a number of digits and words, the last of which is the [multiple]. */
    fun startWith(number: BigDecimal, multiple: NumberWord) {
        when (multiple.kind) {
            NumberWordKind.Scale -> {
                finished = number
                smallestScale = multiple.value
            }

            NumberWordKind.Myriad -> {
                myriads = number
                smallestMyriad = multiple.value
            }

            else -> group = number
        }
        last = multiple.kind
    }

    /** Starts with a word such as an article that counts as one of the next word. */
    fun startWithOne() {
        group = BigDecimal.ONE
    }

    /** Takes one more word, or returns `false` if the number ends before it. */
    fun accept(word: NumberWord): Boolean {
        val isAccepted = canFollow(word) && when (word.kind) {
            NumberWordKind.Unit, NumberWordKind.Ten, NumberWordKind.Hundreds -> add(word.value)
            NumberWordKind.Hundred, NumberWordKind.Dozen -> multiply(word.value)
            NumberWordKind.Scale -> finishGroup(word.value)
            NumberWordKind.Myriad -> finishMyriad(word.value)
            NumberWordKind.Fraction -> false
        }
        if (isAccepted) last = word.kind
        return isAccepted
    }

    private fun canFollow(word: NumberWord): Boolean {
        val isBelowTen = word.value.signum() > 0 && word.value < BigDecimal.TEN
        return when (word.kind) {
            NumberWordKind.Unit -> last == null || last in multiples || (last == NumberWordKind.Ten && isBelowTen)
            NumberWordKind.Ten -> last == null || last in multiples
            NumberWordKind.Hundreds -> last == null || last in scales
            NumberWordKind.Hundred, NumberWordKind.Dozen -> last !in hundreds
            else -> true
        }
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

    /** Like [finishGroup], for everything since the last myriad. */
    private fun finishMyriad(myriad: BigDecimal): Boolean {
        val isSmaller = smallestMyriad.let { it == null || myriad < it }
        if (isSmaller) {
            val count = finished + (group ?: BigDecimal.ZERO)
            myriads += (if (last == null || last == NumberWordKind.Myriad) BigDecimal.ONE else count) * myriad
            finished = BigDecimal.ZERO
            group = null
            smallestScale = null
            smallestMyriad = myriad
        }
        return isSmaller
    }

    private companion object {
        val scales = setOf(NumberWordKind.Scale, NumberWordKind.Myriad)
        val hundreds = setOf(NumberWordKind.Hundred, NumberWordKind.Hundreds)
        val multiples = scales + hundreds
    }
}
