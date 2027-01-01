package net.akazakov.unitcast.parser.rules.unitlist

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class UnitListRuleTest {
    @Test
    fun `a sign, a word, both or nothing stands between the units of a target`() {
        val ways = listOf("bloops + blips", "bloops+blips", "bloops, blips", "bloops:blips", "bloops blips") +
            listOf("bloops and blips", "bloops, and blips", "bloops + in", "bloops in")
        val words = listOf("in ", "to ", "into ", "→ ", "")
        val queries = ways.flatMap { way -> words.map { "5 blorps $it$way" } }

        assertMeanings(*queries.map { it to "5 blorps → bloops + blips" }.toTypedArray())
    }

    @Test
    fun `there can be more than two units, in the order of the query`() {
        assertMeanings(
            "5 blips in blips + blorps + bloops" to "5 blips → blips + blorps + bloops",
            "500 zorklings zorks zorklets, and zorklings" to "500 zorklings → zorks + zorklets + zorklings",
            "blorp in bloops + blips" to "1 blorp → bloops + blips",
            "blorp bloops blips" to "1 blorp → bloops + blips",
        )
    }

    @Test
    fun `a word for a conversion is a unit after a sign, or at the end`() {
        assertMeanings(
            "5 blorps in + bloops" to "5 blorps → blips + bloops",
            "5 blorps to in + bloops" to "5 blorps → blips + bloops",
            "5 blorps to bloops in blips" to "5 blorps → bloops → blips",
            "5 bloops in" to "5 bloops → blips",
            "5 bloops in in" to "5 bloops → blips",
        )
    }

    @Test
    fun `a unit that is there twice counts once`() {
        assertMeanings(
            "5 blorps in bloops + bloops" to "5 blorps → bloops",
            "5 blorps in blips + bloops + in" to "5 blorps → blips + bloops",
        )
    }

    @Test
    fun `the units decide about each other and about the value`() {
        assertMeanings(
            "5 FRB in FRB + smidge" to "5 FRB → FRB + froblings",
            "5 FRB in drecks + smidge" to "5 FRB → drecks + drecklings",
            "5 zz in zorks + zorklets" to "5 zorks → zorks + zorklets",
        )
    }

    @Test
    fun `they keep the units below the line`() {
        assertMeanings(
            "5 blorps/zork in bloops + blips" to "5 blorps/zork → bloops/zork + blips/zork",
            "5 blorps/zork in bloops/3 zorks + blips/3 zorks" to "5 blorps/zork → bloops/3 zorks + blips/3 zorks",
            "5 blorps/zork in blorps/3 zorks in bloops + blips" to
                "5 blorps/zork → blorps/3 zorks → bloops/3 zorks + blips/3 zorks",
        )
    }

    @Test
    fun `a formula goes on with the value`() {
        assertMeanings("(5 blorps in bloops + blips) * 2" to "(5 blorps → bloops + blips) × 2")
    }

    @Test
    fun `units without a constant ratio are incompatible`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "5 blorps in bloops + zorks" to "bloops + zorks",
            "5 FRB in FRB + drecks" to "FRB + drecks",
            "5 zorks in bloops + blips" to "5 zorks in bloops + blips",
        )
        assertFailures(Reason.Syntax, "5 blorps in bloops zorks" to "zorks")
    }

    @Test
    fun `one more unit has to follow a sign`() {
        assertFailures(
            Reason.Incomplete,
            "5 blorps in bloops +" to "+",
            "5 blorps in bloops and" to "and",
        )
    }
}
