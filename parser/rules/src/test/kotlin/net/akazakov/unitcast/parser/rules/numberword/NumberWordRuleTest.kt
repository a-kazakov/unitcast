package net.akazakov.unitcast.parser.rules.numberword

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class NumberWordRuleTest {
    @Test
    fun `numbers in words`() {
        assertMeanings(
            "unu" to "1",
            "dudek-tri" to "23",
            "dudek tri" to "23",
            "sento and kvin" to "105",
            "sento kvin" to "105",
            "du sento" to "200",
            "undek sento" to "1100",
            "du mylo tri sento dudek unu" to "2321",
            "tri sento mylo" to "300,000",
            "du milion kvin mylo ses" to "2,005,006",
            "unu doz" to "12",
        )
    }

    @Test
    fun `an article before a multiple`() {
        assertMeanings(
            "a sento" to "100",
            "a doz blips" to "12 blips",
            "a mylo and unu" to "1001",
        )
    }

    @Test
    fun `digits before a multiple`() {
        assertMeanings(
            "3 sento" to "300",
            "2.5 milion" to "2,500,000",
            "3 sento mylo blips" to "300,000 blips",
        )
    }

    @Test
    fun `decimals`() {
        assertMeanings(
            "tri punkto unu kvar" to "3.14",
            "nil punkto nil kvin" to "0.05",
        )
    }

    @Test
    fun `parts`() {
        assertMeanings(
            "duono" to "1 ÷ 2",
            "a triono" to "1 ÷ 3",
            "du triono" to "2 ÷ 3",
            "duono a blip" to "(1 ÷ 2) blips",
            "duono of 80" to "1 ÷ 2 × 80",
        )
    }

    @Test
    fun `a whole number and a part`() {
        assertMeanings(
            "du and a duono blips" to "(2 + 1 ÷ 2) blips",
            "du and duono" to "2 + 1 ÷ 2",
        )
    }

    @Test
    fun `words that do not continue the number`() {
        assertFailures(
            Reason.MissingOperator,
            "kvin ses" to "ses",
            "dudek nil" to "nil",
            "dudek undek" to "undek",
            "mylo milion" to "milion",
            "doz unu" to "unu",
            "kvin a sento" to "a",
        )
    }

    @Test
    fun `an unfinished number leaves its last word unused`() {
        assertFailures(
            Reason.Syntax,
            "tri punkto" to "punkto",
            "a unu" to "a",
        )
    }

    @Test
    fun `a hyphen with spaces is a minus`() {
        assertMeanings(
            "dudek - tri" to "20 − 3",
            "kvin-tri" to "5 − 3",
        )
    }

    @Test
    fun `a part of a multiple`() {
        assertMeanings(
            "duono a milion" to "1 ÷ 2 × 1,000,000",
            "a triono milion blips" to "(1 ÷ 3 × 1,000,000) blips",
            "du and a duono milion" to "(2 + 1 ÷ 2) × 1,000,000",
            "duono a doz blips" to "(1 ÷ 2 × 12) blips",
        )
    }

    @Test
    fun `a part after digits`() {
        assertMeanings(
            "2 and a duono blips" to "(2 + 1 ÷ 2) blips",
            "3 mylo and a duono" to "3000 + 1 ÷ 2",
        )
    }
}
