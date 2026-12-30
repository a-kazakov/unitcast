package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

/** Word orders and joined words that English does not have. */
class WordOrderTest {
    @Test
    fun `a silent word has no meaning`() {
        assertMeanings(
            "5 bloops kiom blips" to "5 bloops → blips",
            "kiom blips in 5 bloops" to "5 bloops → blips",
        )
    }

    @Test
    fun `one word that divides and converts`() {
        assertMeanings(
            "100 FRB wo 5 zorks" to "100 FRB ÷ 5 zorks",
            "100 FRB wo zork" to "100 FRB/zork",
            "100 FRB wo zork wo FRB per zorklet" to "100 FRB/zork → FRB/zorklet",
            "100 FRB wo zork wo FRB wo zorklet" to "100 FRB/zork → FRB/zorklet",
            "100 FRB wo 100 blips wo FRB/bloop" to "100 FRB ÷ 100 blips → FRB/bloop",
            "100 FRB wo zork wo 5 zorks wo drecks" to "100 FRB/zork × 5 zorks → drecks",
            "100 FRB wo 5 zorks wo drecks" to "100 FRB ÷ 5 zorks → drecks/zork",
            "12 blips wo zork wo zorklets/bloop" to "12 blips/zork → zorklets/bloop",
            "8 zorklets wo zork wo 5 zorks wo zorklets" to "8 zorklets/zork × 5 zorks → zorklets",
            "8 zorklets wo zorks" to "8 zorklets → zorks",
            "8 zorklets wo zork wo zorks" to "8 zorklets/zork → zorks/zork",
            "8 zorklets wo zork wo zorklings wo zorkage" to "8 zorklets/zork → zorklings/zorkage",
            "5 zorks at 8 zorklets wo zork wo zorklets" to "5 zorks × 8 zorklets/zork → zorklets",
        )
        assertFailures(
            Reason.IncompatibleUnits,
            "5 zorkages at 8 zorklets wo zork" to "5 zorkages at 8 zorklets wo zork",
        )
    }

    @Test
    fun `a constant that is also a unit`() {
        assertMeanings(
            "10 blips * euler" to "10 blips × euler",
            "10 blips / euler" to "10 blips ÷ euler",
            "10 blips / (euler)" to "10 blips ÷ euler",
            "5 euler to blips" to "5 bloops → blips",
            "10 glims/euler to glims/blip" to "10 glims/bloop → glims/blip",
        )
    }

    @Test
    fun `endings and beginnings are cut off a word that nobody knows`() {
        assertMeanings(
            "5 bloopsn in blips" to "5 bloops → blips",
            "5 bloops kurblips" to "5 bloops → blips",
        )
        assertFailures(Reason.UnknownWord, "5 bloopsx in blips" to "bloopsx")
    }

    @Test
    fun `the word for the direction can stand on the other side of the duration`() {
        assertMeanings(
            "3 zorks poste" to "Dudeka 29, 2026, 9:36 late home + 3 zorks",
            "pasinte 3 zorks" to "Dudeka 29, 2026, 9:36 late home − 3 zorks",
            "pasinte zork" to "Dudeka 29, 2026, 9:36 late home − 1 zork",
            "zork ago" to "Dudeka 29, 2026, 9:36 late home − 1 zork",
        )
    }

    @Test
    fun `percentages in another order`() {
        assertMeanings(
            "cente 20 of 50 blips" to "20% × 50 blips",
            "cente dudek of 50 blips" to "20% × 50 blips",
            "50 blips ies 20%" to "20% × 50 blips",
            "20% rabate 50 blips" to "50 blips − 20% × 50 blips",
            "50 blips ies 20% rabato" to "(100 − 20)% × 50 blips",
        )
    }

    @Test
    fun `an hour with a word`() {
        assertMeanings(
            "3 horloge" to "Dudeka 29, 2026, 3:00 early home",
            "tri horloge" to "Dudeka 29, 2026, 3:00 early home",
            "late 3 horloge 20 poe" to "Dudeka 29, 2026, 3:20 late home",
            "3 horloge kajduono late" to "Dudeka 29, 2026, 3:30 late home",
            "tomorrow 3 horloge" to "Dudeka 30, 2026, 3:00 early home",
        )
    }

    @Test
    fun `a place before the time`() {
        assertMeanings(
            "far away zono 3:00 late" to "Dudeka 30, 2026, 3:00 late far away",
            "far away ies 3:00 late" to "Dudeka 30, 2026, 3:00 late far away",
            "3:00 late laue far away" to "Dudeka 30, 2026, 3:00 late far away",
            "far away now" to "Dudeka 29, 2026, 9:36 late home → far away",
        )
    }

    @Test
    fun `a day after the week and a year before the month`() {
        assertMeanings(
            "2027 jaro Primo 5" to "Primo 5, 2027",
            "5.1.2027" to "Primo 5, 2027",
            "2027.1.5" to "Primo 5, 2027",
        )
    }

    @Test
    fun `digits with several multiples, and numbers in one word`() {
        assertMeanings(
            "2 milion 500 mylo blips" to "2,500,000 blips",
            "3 miriado 5 mylo blips" to "35,000 blips",
            "tri mylo dusento miriado blips" to "32,000,000 blips",
            "dusentodudektri blips" to "223 blips",
            "2 kajduono blips" to "2.5 blips",
        )
    }
}
