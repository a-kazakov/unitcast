package net.akazakov.unitcast.parser.rules.mixed

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class MixedNumberRuleTest {
    @Test
    fun `a fraction is a number`() {
        assertMeanings(
            "1/2 blips" to "(1 ÷ 2) blips",
            "½ blips" to "(1 ÷ 2) blips",
            "1/2" to "1 ÷ 2",
            "2 * 1/2 blips" to "2 × (1 ÷ 2) blips",
        )
    }

    @Test
    fun `a whole number and a fraction`() {
        assertMeanings(
            "1 1/2 blips" to "(1 + 1 ÷ 2) blips",
            "1½ blips" to "(1 + 1 ÷ 2) blips",
            "33 1/3" to "33 + 1 ÷ 3",
            "2 * 1 1/2" to "2 × (1 + 1 ÷ 2)",
        )
    }

    @Test
    fun `a denominator of zero is found later`() {
        assertMeanings(
            "1 1/0" to "1 + 1 ÷ 0",
            "1/0" to "1 ÷ 0",
        )
    }

    @Test
    fun `a division in a chain stays a division`() {
        assertMeanings(
            "10/1/2" to "10 ÷ 1 ÷ 2",
            "2^1/2" to "2^1 ÷ 2",
            "1/2^2" to "1 ÷ 2^2",
            "1/3!" to "1 ÷ 3!",
            "6 / 1/2 blips" to "6 ÷ (1 ÷ 2) blips",
            "6/1/2 blips" to "6 ÷ 1 ÷ 2 blips",
            "1 / 2 blips" to "1 ÷ 2 blips",
        )
    }

    @Test
    fun `two numbers that are not a mixed number`() {
        assertFailures(
            Reason.MissingOperator,
            "1 3/2" to "3",
            "1 1 / 2" to "1",
            "1.5 1/2" to "1",
        )
    }

    @Test
    fun `what binds to the denominator comes first`() {
        assertMeanings(
            "200/25%" to "200 ÷ 25%",
            "12/3²" to "12 ÷ 3^2",
            "12/3 squared" to "12 ÷ 3^2",
            "200/25z" to "200 ÷ 25,000",
            "12/-3/2" to "12 ÷ (−3) ÷ 2",
            "2^-1/2" to "2^(−1) ÷ 2",
            "1/2 %" to "(1 ÷ 2)%",
            "33 1/3%" to "(33 + 1 ÷ 3)%",
            "1 1/2²" to "(1 + 1 ÷ 2)^2",
            "12 / -3/2 multiplied 2" to "12 ÷ (−3) ÷ 2 × 2",
            "12 / 3/2 * 2" to "12 ÷ 3 ÷ 2 × 2",
            "12 / -3/2 blips" to "12 ÷ ((−(3 ÷ 2)) blips)",
        )
    }

    @Test
    fun `a word may join the whole and the part`() {
        assertMeanings(
            "1 and 1/2 blips" to "(1 + 1 ÷ 2) blips",
            "1 and ½" to "1 + 1 ÷ 2",
        )
    }
}
