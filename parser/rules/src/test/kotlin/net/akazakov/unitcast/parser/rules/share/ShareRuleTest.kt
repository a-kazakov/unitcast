package net.akazakov.unitcast.parser.rules.share

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ShareRuleTest {
    @Test
    fun `a question about a percentage takes both values in any order`() {
        assertMeanings(
            "share 20 of 80" to "20 ÷ 80 → %",
            "20 of 80 share" to "20 ÷ 80 → %",
            "share-of 80 20" to "20 ÷ 80 → %",
            "20 share-of 80" to "20 ÷ 80 → %",
            "80 share-after 20" to "20 ÷ 80 → %",
            "20 80 share-after" to "20 ÷ 80 → %",
        )
    }

    @Test
    fun `a conversion to percent of a whole is the same question`() {
        assertMeanings(
            "20 in % of 80" to "20 ÷ 80 → %",
            "20 to % of 80" to "20 ÷ 80 → %",
            "3 blips in % of 12 blips" to "3 blips ÷ 12 blips → %",
            "15 + 5 in % of 60 + 20" to "(15 + 5) ÷ (60 + 20) → %",
            "(20 in % of 80) * 2" to "(20 ÷ 80 → %) × 2",
        )
        assertFailures(Reason.Incomplete, "20 in % of" to "of")
    }

    @Test
    fun `without the word between them, a number is not one of percent`() {
        assertMeanings("la 20 % of 80" to "20% × 80", "20 la in % of 80" to "20 ÷ 80 → %")
        assertFailures(Reason.IncompatibleUnits, "20 la % of 80" to "20 la % of 80")
    }

    @Test
    fun `a part of a whole in percent is not a product`() {
        assertMeanings(
            "20 of 80 in %" to "20 ÷ 80 → %",
            "20 of 80 to %" to "20 ÷ 80 → %",
            "20 of 80" to "20 × 80",
            "20% of 80" to "20% × 80",
            "20 of 80 in base 7" to "20 × 80 → base 7",
            "20% of 80 in %" to "20% × 80 → %",
        )
    }

    @Test
    fun `the part may be any number, and the whole any sum`() {
        assertMeanings(
            "20z of 80z in %" to "20,000 ÷ 80,000 → %",
            "-20 of 80 in %" to "−20 ÷ 80 → %",
            "-20z of 80z in %" to "−20,000 ÷ 80,000 → %",
            "-duono of 80 in %" to "−(1 ÷ 2) × 80 → %",
            "(20 + 5) of 80 in %" to "(20 + 5) ÷ 80 → %",
            "0.5 of 2 in %" to "0.5 ÷ 2 → %",
            "20 of 80 + 20 in %" to "20 ÷ (80 + 20) → %",
            "(40 - 60) of 80 in %" to "(40 − 60) ÷ 80 → %",
            "-(40 - 60) of 80 in %" to "−(40 − 60) ÷ 80 → %",
            "(0.2 + 0.3) of 2 in %" to "(0.2 + 0.3) ÷ 2 → %",
            "(1/2) of 80 in %" to "1 ÷ 2 × 80 → %",
            "-½ of 80 in %" to "−(1 ÷ 2) × 80 → %",
            "(1 / 2) of 80 in %" to "1 ÷ 2 ÷ 80 → %",
            "(1z / 2z) of 80 in %" to "1000 ÷ 2000 ÷ 80 → %",
            "(-40 / 2) of 80 in %" to "−40 ÷ 2 ÷ 80 → %",
            "(-40/2) of 80 in %" to "−(40 ÷ 2) ÷ 80 → %",
            "20z of 80z share" to "20,000 ÷ 80,000 → %",
            "duono of 80 in %" to "1 ÷ 2 × 80 → %",
        )
    }

    @Test
    fun `a part in parentheses may be long`() {
        assertMeanings(
            "(2z + 3z) of 10z + 10z in %" to "(2000 + 3000) ÷ (10,000 + 10,000) → %",
            "-((1 + 2) * (3 + 4) + 5) of 50 + 2 in %" to "−((1 + 2) × (3 + 4) + 5) ÷ (50 + 2) → %",
            "5 + (1 + 2 + 3 + 4) of 20 in %" to "5 + (1 + 2 + 3 + 4) ÷ 20 → %",
        )
    }

    @Test
    fun `the question may end what is in parentheses`() {
        assertMeanings(
            "(20 of 80 in %)" to "20 ÷ 80 → %",
            "(20 of 80 in %) * 2" to "(20 ÷ 80 → %) × 2",
            "(20 of 80 share)" to "20 ÷ 80 → %",
        )
    }

    @Test
    fun `a question at the end may begin with a word that converts`() {
        assertMeanings("20 of 80 wo kota" to "20 ÷ 80 → %")
    }

    @Test
    fun `quantities of one dimension are parts of each other`() {
        assertMeanings(
            "3 blips of 12 blips" to "3 blips ÷ 12 blips",
            "share 3 blips of 2 bloops" to "3 blips ÷ 2 bloops → %",
            "3 blips share-of 2 bloops" to "3 blips ÷ 2 bloops → %",
        )
        assertFailures(
            Reason.IncompatibleUnits,
            "3 blips of 2 zorks" to "3 blips of 2 zorks",
            "3 blips share-of 2 zorks" to "3 blips share-of 2 zorks",
        )
    }

    @Test
    fun `out of divides`() {
        assertMeanings(
            "20 out-of 80" to "20 ÷ 80",
            "20 out-of 80 in %" to "20 ÷ 80 → %",
            "1 + 20 out-of 80" to "1 + 20 ÷ 80",
        )
    }
}
