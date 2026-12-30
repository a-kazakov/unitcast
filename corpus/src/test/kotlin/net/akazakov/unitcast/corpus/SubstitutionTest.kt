package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.key
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * A phrase that works for one kind of quantity works for every other one: no rule may be about a price, a distance or a
 * duration only. Each phrase is compared with a formula that needs no rule but the arithmetic one.
 */
class SubstitutionTest {
    /** Two units of one dimension. */
    private class Kind(val unit: String, val other: String)

    private val kinds =
        listOf(
            Kind("miles", "km"),
            Kind("pounds", "kg"),
            Kind("usd", "eur"),
            Kind("hours", "minutes"),
            Kind("gallons", "liters"),
            Kind("GB", "MB"),
            Kind("kWh", "kcal"),
            Kind("square feet", "square meters"),
            Kind("bar", "atmospheres"),
            Kind("mAh", "coulombs"),
            Kind("degrees", "radians"),
        )

    /** A and B are units of two kinds, a and b other units of the same kinds. */
    private val phrases =
        listOf(
            "6 A at 2 B/A" to "(6 A) * (2 B/A)",
            "6 A at 2 B per A" to "(6 A) * (2 B/A)",
            "6 A at 2 B per a" to "(6 A) * (2 B/a)",
            "6 A at 2 A/B" to "(6 A) / (2 A/B)",
            "6 A at 2 B per 3 A" to "(6 A) * ((2 B) / (3 A))",
            "6 A at 2 A / 3 B" to "(6 A) / ((2 A) / (3 B))",
            "6 A for 2 B / 3 A" to "(6 A) * ((2 B) / (3 A))",
            "6 A/B at 2 A / 3 B" to "(6 A/B) / ((2 A) / (3 B))",
            "6 A at 2 B/person per 3 A" to "(6 A) * ((2 B/person) / (3 A))",
            "6 A for 2 B/person per 3 A" to "(6 A) * ((2 B/person) / (3 A))",
            "6 A/person at 2 A/person per 3 B" to "(6 A/person) / ((2 A/person) / (3 B))",
            "6 A/B at 2 A / 3 b" to "(6 A/B) / ((2 A) / (3 b))",
            "6 A/person at 2 B/A for 3 people" to "((6 A/person) * (2 B/A)) * (3 people)",
            "6 A/person at 2 A/B for 3 people" to "((6 A/person) / (2 A/B)) * (3 people)",
            "6 A/a at 2 B/A for 3 a / 2 people" to "((6 A/a) * (2 B/A)) * (3 a) / (2 people)",
            "6 A/B at 2 b/A for 3 B" to "(6 A/B) * (2 b/A) * (3 B)",
            "6 A/B at 2 A/b for 3 B" to "(6 A/B) / (2 A/b) * (3 B)",
            "6 A/a at 2 B/A for 3 a" to "((6 A/a) * (2 B/A)) * (3 a)",
            "6 A at 2 B/A / 2 in b" to "((6 A) * (2 B/A)) / 2 to b",
            "6 A at 2 B" to "(6 A) * (2 B/A)",
            "6 A + 2 a at 2 B/A" to "(6 A + 2 a) * (2 B/A)",
            "6 A for 2 B" to "(6 A) / (2 B)",
            "2 A/B for 3 B" to "(2 A/B) * (3 B)",
            "2 A/B for 3 b" to "(2 A/B) * (3 b)",
            "3 B for 2 A/B" to "(3 B) * (2 A/B)",
            "6 A in 2 B" to "(6 A) / (2 B)",
            "6 A over 2 B" to "(6 A) / (2 B)",
            "3 B over 2 A/B" to "(3 B) * (2 A/B)",
            "6 A per 2 B" to "(6 A) / (2 B)",
            "2 A per B * 3 B" to "(2 A/B) * (3 B)",
            "2 A/B in a" to "(2 A/B) in a/B",
            "2 A/B in a/b" to "(2 A/B) in a/b",
            "2 A/B a/b" to "(2 A/B) in a/b",
            "6 A a" to "(6 A) in a",
            "A a" to "(1 A) in a",
            "A in a" to "(1 A) in a",
            "a in 6 A" to "(6 A) in a",
            "a per A" to "(1 A) in a",
            "a/A" to "(1 A) in a",
            "20% off 5 A" to "(5 A) * 0.8",
            "20% of 5 A" to "(5 A) * 0.2",
            "5 A + 20%" to "(5 A) * 1.2",
            "half of 5 A" to "(5 A) / 2",
            "half a million A" to "(500000 A)",
            "two and a half A" to "(2.5 A)",
        )

    @Test
    fun `a phrase means the same for units of every kind`() {
        val failures = kinds.flatMap { first ->
            (kinds - first).flatMap { second ->
                phrases.map { (phrase, formula) -> phrase.with(first, second) to formula.with(first, second) }
            }
        }.distinct().filter { (phrase, formula) -> valueOf(phrase) != valueOf(formula) }

        assertEquals(emptyList<String>(), failures.map { (phrase, formula) -> "`$phrase` is not `$formula`" })
    }

    private fun String.with(first: Kind, second: Kind): String =
        listOf("A" to first.unit, "a" to first.other, "B" to second.unit, "b" to second.other)
            .fold(this) { text, (letter, unit) -> text.replace(Regex("\\b$letter\\b(?! (million|half))"), "<$unit>") }
            .replace(Regex("[<>]"), "")

    /** The value, the dimension and the target of [text]. */
    private fun valueOf(text: String): Any {
        val tree = (RealWorld.parse(text) as? ParseResult.Success)?.tree
        val amount = tree?.let { RealWorld.evaluate(it) as? Evaluation.Success }?.result as? Amount
        val target = (amount?.target as? Target.Unit)?.expression?.key()
        return if (amount == null) "`$text` has no value" else Triple(amount.value, amount.dimension, target)
    }
}
