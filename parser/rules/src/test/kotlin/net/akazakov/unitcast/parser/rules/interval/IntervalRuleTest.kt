package net.akazakov.unitcast.parser.rules.interval

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class IntervalRuleTest {
    @Test
    fun `times of day`() {
        assertMeanings(
            "9:00 to 17:30" to "5:30 late − 9:00 early",
            "9:00 until 17:30" to "5:30 late − 9:00 early",
            "from 9:00 to 17:30" to "5:30 late − 9:00 early",
            "from 9:00 until noon" to "12:00 late − 9:00 early",
            "between 9:00 and 17:30" to "5:30 late − 9:00 early",
            "9:00 to 9:00" to "9:00 early − 9:00 early",
        )
    }

    @Test
    fun `a whole number before a time of day is an hour`() {
        assertMeanings(
            "9 to 17:30" to "5:30 late − 9:00 early",
            "from 9 until 17 horloge" to "5:00 late − 9:00 early",
            "9 to 5 late" to "5:00 late − 9:00 early",
            "1 to 5 late" to "5:00 late − 1:00 late",
            "from 12 to 5 late" to "5:00 late − 12:00 late",
            "1 to late 5" to "5:00 late − 1:00 late",
            "1 to late 5 horloge" to "5:00 late − 1:00 late",
            "9:00 to 0" to "Dudeka 30, 2026, 12:00 early home − Dudeka 29, 2026, 9:00 early home",
            "9 - 17:30" to "5:30 late − 9:00 early",
            "9:00 to 5" to "5:00 late − 9:00 early",
            "from 9:00 to 11" to "11:00 early − 9:00 early",
            "6:00 late to 6" to "Dudeka 30, 2026, 6:00 early home − Dudeka 29, 2026, 6:00 late home",
        )
    }

    @Test
    fun `after an hour of the whole day another one follows`() {
        assertMeanings(
            "from horo 18 to 6" to "Dudeka 30, 2026, 6:00 early home − Dudeka 29, 2026, 6:00 late home",
            "from 17 horloge to 8.00" to "Dudeka 30, 2026, 8:00 early home − Dudeka 29, 2026, 5:00 late home",
            "17:00 to 8" to "Dudeka 30, 2026, 8:00 early home − Dudeka 29, 2026, 5:00 late home",
            "5 late to 8" to "8:00 late − 5:00 late",
        )
    }

    @Test
    fun `a unit in the form for a conversion is the target`() {
        assertMeanings(
            "9:00 to 17 zorkone" to "5:00 late − 9:00 early → zorks",
            "from 9 to 17 zorkone" to "5:00 late − 9:00 early → zorks",
            "9:00-17 zorkone" to "5:00 late − 9:00 early → zorks",
            "9:00-16.45 zorkletone" to "4:45 late − 9:00 early → zorklets",
            "9:00 - 17 zorks" to "Dudeka 29, 2026, 9:00 early home − 17 zorks",
        )
    }

    @Test
    fun `numbers from one to another are hours`() {
        assertMeanings(
            "from 9 to 17" to "5:00 late − 9:00 early",
            "from 9 to 5" to "5:00 late − 9:00 early",
            "from ok to kvin" to "5:00 late − 8:00 early",
            "from 8.15 to 16.45" to "4:45 late − 8:15 early",
            "from 8.15 to 17:30" to "5:30 late − 8:15 early",
            "zorks from 9 to 17" to "5:00 late − 9:00 early → zorks",
            "from 18.00 to 06.00" to "Dudeka 30, 2026, 6:00 early home − Dudeka 29, 2026, 6:00 late home",
            "from 17 to 8" to "Dudeka 30, 2026, 8:00 early home − Dudeka 29, 2026, 5:00 late home",
            "9 until 17 gise" to "5:00 late − 9:00 early",
            "8.15 until 16.45 gise" to "4:45 late − 8:15 early",
            "horo 9 until 17 gise" to "5:00 late − 9:00 early",
            "from 9.00 to 05.00" to "Dudeka 30, 2026, 5:00 early home − Dudeka 29, 2026, 9:00 early home",
        )
        assertFailures(
            Reason.IncompatibleUnits,
            "from 9 to 25" to "from 9 to 25",
            "from 9.75 to 17" to "from 9.75 to 17",
        )
    }

    @Test
    fun `and between two times`() {
        assertMeanings(
            "9:00 and 17:30" to "5:30 late − 9:00 early",
            "today and tomorrow" to "Dudeka 30, 2026 − Dudeka 29, 2026",
        )
        assertFailures(Reason.Syntax, "3 blips and 5 bloops" to "and", "today and 9:00" to "and")
    }

    @Test
    fun `a time before the start is on the next day`() {
        assertMeanings(
            "22:00 to 6:00" to "Dudeka 30, 2026, 6:00 early home − Dudeka 29, 2026, 10:00 late home",
        )
    }

    @Test
    fun `a time with a zone is a moment`() {
        assertMeanings(
            "22:00 middle to 6:00" to "Dudeka 29, 2026, 6:00 early home − Dudeka 30, 2026, 10:00 late middle",
        )
    }

    @Test
    fun `days and moments`() {
        assertMeanings(
            "today to Primo 5" to "Primo 5, 2027 − Dudeka 29, 2026",
            "between today and tomorrow" to "Dudeka 30, 2026 − Dudeka 29, 2026",
            "from now to tomorrow in zorklets" to "Dudeka 30, 2026 − Dudeka 29, 2026, 9:36 late home → zorklets",
        )
    }

    @Test
    fun `the phrase is a value`() {
        assertMeanings(
            "2 * between 9:00 and 17:30" to "2 × (5:30 late − 9:00 early)",
            "(9:00 to 17:30) - 1 zork" to "5:30 late − 9:00 early − 1 zork",
        )
    }

    @Test
    fun `amounts have no time between them`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "3 to 5" to "3 to 5",
            "between 3 blips and 5 blips" to "between 3 blips and 5 blips",
            "from 3 to now" to "from 3 to now",
        )
    }

    @Test
    fun `the end is missing`() {
        assertFailures(
            Reason.Incomplete,
            "from 9:00" to "00",
            "from 9:00 to" to "to",
            "between 9:00" to "00",
            "between 9:00 and" to "and",
            "9:00 to" to "to",
            "between" to "between",
        )
    }

    @Test
    fun `another word in the middle`() {
        assertFailures(
            Reason.Syntax,
            "from 9:00 and 17:30" to "from",
            "between 9:00 to 17:30" to "between",
        )
    }
}
