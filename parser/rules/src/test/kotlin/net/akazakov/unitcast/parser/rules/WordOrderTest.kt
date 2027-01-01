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
            "5 bloops kiom blips postea" to "5 bloops → blips",
        )
    }

    @Test
    fun `a half belongs to the unit before it if the next one is the target`() {
        assertMeanings(
            "5 zorks kajduono kiom zorklets" to "5 zorks + 0.5 zorks → zorklets",
            "5 zorks duonajo kiom zorklets" to "5 zorks + 0.5 zorks → zorklets",
            "5 zorks duonajo zorkletone" to "5 zorks + 0.5 zorks → zorklets",
            "5 zorks and duono zorkletone" to "5 zorks + (1 ÷ 2) zorks → zorklets",
            "5 zorks duonajo zorklets" to "5 zorks + (1 ÷ 2) zorklets",
        )
    }

    @Test
    fun `how many of one unit are in another one`() {
        assertMeanings(
            "kiom blips in bloop" to "1 bloop → blips",
            "kiom blips per bloop" to "1 bloop → blips",
            "kiom blips bloop" to "1 bloop → blips",
            "blips in bloop" to "1 blip → bloops",
            "kiom blips 5 bloops" to "5 bloops → blips",
            "kiom blips wo bloop" to "1 bloop → blips",
            "kiom unubloop in blips" to "1 bloop → blips",
            "kiom unublip in enbloop" to "1 bloop → blips",
            "kiom blips 5 bloops la" to "5 bloops → blips",
            "kiom zorklets 5 zorks postea" to "5 zorks → zorklets",
            "kiom blips in la bloop" to "1 bloop → blips",
            "kiom blips la bloop" to "1 bloop → blips",
        )
    }

    @Test
    fun `a question for the number of a unit wants a conversion`() {
        assertMeanings(
            "kiom blips in a zork" to "IncompatibleUnits: kiom blips in a zork",
            "kiom blips in bloop" to "1 bloop → blips",
        )
    }

    @Test
    fun `a unit before the time from one moment to another`() {
        assertMeanings(
            "zorks from 9:00 to 17:30" to "5:30 late − 9:00 early → zorks",
            "kiom zorkages between Primo 5 and Primo 9" to "Primo 9, 2027 − Primo 5, 2027 → zorkages",
        )
    }

    @Test
    fun `the word for the start or the end stands behind it`() {
        assertMeanings(
            "Primo 5 poi 3 zorkages" to "Primo 5, 2027 + 3 zorkages",
            "Primo 5 poi 3 zorkages ago" to "Primo 5, 2027 − 3 zorkages",
            "from Primo 5 3 zorkages" to "Primo 5, 2027 + 3 zorkages",
            "Primo 5 gise" to "Primo 5, 2027 − Dudeka 29, 2026",
            "Primo 5 kiom zorks gise" to "Primo 5, 2027 − Dudeka 29, 2026 → zorks",
            "Primo 5 gise kiom zorks gise" to "Primo 5, 2027 − Dudeka 29, 2026 → zorks",
            "9:00-17:00 kiom zorks gise" to "5:00 late − 9:00 early → zorks",
            "23:00 kiom zorklets gise" to
                "Dudeka 29, 2026, 11:00 late home − Dudeka 29, 2026, 9:36 late home → zorklets",
            "until Primo 5" to "Primo 5, 2027 − Dudeka 29, 2026",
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
            "5 bloops kurblipsn" to "5 bloops → blips",
            "noon kurfar away" to "Dudeka 29, 2026, 12:00 late home → far away",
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
            "50 blips ies 0.5" to "0.5 × 50 blips",
            "50 blips ies -20%" to "50 blips − 20% × 50 blips",
            "50 blips ies 20% rabato" to "50 blips − 20% × 50 blips",
            "20% 50 blips iesante" to "20% × 50 blips",
            "50 blips 20 percenta" to "20% × 50 blips",
        )
    }

    @Test
    fun `a discount on either side of the percentage`() {
        assertMeanings(
            "50 blips 20% rabato" to "50 blips − 20% × 50 blips",
            "50 blips - 20% rabato" to "50 blips − 20% × 50 blips",
            "50 blips rabatante 20%" to "50 blips − 20% × 50 blips",
            "rabatante 20% of 50 blips" to "50 blips − 20% × 50 blips",
            "rabatante 20% 50 blips" to "50 blips − 20% × 50 blips",
            "rabatante 20% on 50" to "50 − 20% × 50",
            "rabatante 20% for 50 blips" to "50 blips − 20% × 50 blips",
            "rabatante 20% per 50 blips" to "50 blips − 20% × 50 blips",
            "20% rabato in 50 blips" to "50 blips − 20% × 50 blips",
            "50 blips for 20% rabato" to "50 blips − 20% × 50 blips",
            "50 blips daure 20% rabato" to "50 blips − 20% × 50 blips",
            "rabatante 20% on 50 blips in bloops" to "50 blips − 20% × 50 blips → bloops",
            "rabatante 20% rabate 50 blips" to "50 blips − 20% × 50 blips",
            "20% rabato" to "(100 − 20)%",
            "50 blips 8 dekonoj" to "50 blips − 20% × 50 blips",
            "50 blips 7.5 dekonoj" to "50 blips − 25% × 50 blips",
            "50 blips ies 75 dekonoj" to "50 blips − 25% × 50 blips",
            "8 dekonoj of 50 blips" to "50 blips − 20% × 50 blips",
        )
    }

    @Test
    fun `a word behind the unit or the amount below the line`() {
        assertMeanings(
            "zork pere 20 blips" to "20 blips/zork",
            "3 zorks pere 20 blips" to "20 blips ÷ 3 zorks",
            "gribble pere 20 blips" to "20 blips ÷ 1000 FRB",
            "20 blips 5 zorks daure" to "20 blips ÷ 5 zorks",
            "20 blips/zork 5 zorks daure" to "20 blips/zork × 5 zorks",
            "20 blips 5 blips/zork rapide" to "20 blips ÷ 5 blips/zork",
        )
    }

    @Test
    fun `a rate before the amount`() {
        assertMeanings(
            "5 blips/zork for 20 blips" to "20 blips ÷ 5 blips/zork",
            "5 blips/zork at 20 blips" to "20 blips ÷ 5 blips/zork",
            "5 blips/zork at 3 zorks" to "5 blips/zork × 3 zorks",
            "at 5 blips/zork 20 blips" to "20 blips ÷ 5 blips/zork",
            "at 5 blips/zork for 3 zorks" to "5 blips/zork × 3 zorks",
            "at 8 zorks/zorkage 40 zorks" to "40 zorks ÷ 8 zorks/zorkage",
            "8 zorks/zorkage for 40 zorks" to "40 zorks ÷ 8 zorks/zorkage",
        )
    }

    @Test
    fun `a question for the time in a zone`() {
        assertMeanings(
            "3:00 late far away home now" to "Dudeka 30, 2026, 3:00 late far away → home",
            "3:00 late far away now in home" to "Dudeka 30, 2026, 3:00 late far away → home",
            "3:00 late far away in home now" to "Dudeka 30, 2026, 3:00 late far away → home",
            "tomorrow at 3:00 late in far away in middle" to "Dudeka 30, 2026, 3:00 late far away → middle",
            "Primo 5 3:00 late to far away to middle" to "Primo 5, 2027, 3:00 late far away → middle",
            "now in far away in middle" to "Dudeka 29, 2026, 9:36 late home → far away → middle",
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
    fun `the word for the hour is also a unit`() {
        assertMeanings(
            "9:30 zorko" to "9.5 zorks",
            "9:30 zorko + 1 zork" to "9.5 zorks + 1 zork",
            "horo 9:30 zorko" to "Dudeka 29, 2026, 9:30 early home",
            "tomorrow 9:30 zorko" to "Dudeka 30, 2026, 9:30 early home",
            "from 9:30 zorko to 17 zorko" to "5:00 late − 9:30 early",
        )
    }

    @Test
    fun `an hour with a word before it`() {
        assertMeanings(
            "horo 15" to "Dudeka 29, 2026, 3:00 late home",
            "5 late" to "Dudeka 29, 2026, 5:00 late home",
            "5 late gribble" to "5 FRB",
            "5 dua gribble" to "5 FRB",
            "tomorrow horo 15.30" to "Dudeka 30, 2026, 3:30 late home",
            "horo 15 far away" to "Dudeka 30, 2026, 3:00 late far away",
            "sunhoro 3 early" to "Dudeka 29, 2026, 9:00 early home",
            "sunhoro 9 late" to "Dudeka 29, 2026, 3:00 late home",
            "sunhoro 7" to "Dudeka 29, 2026, 1:00 late home",
            "sunhoro 09:00" to "Dudeka 29, 2026, 9:00 early home",
            "2 vespere" to "Dudeka 29, 2026, 8:00 late home",
            "duontria" to "Dudeka 29, 2026, 2:30 early home",
            "duontria late" to "Dudeka 29, 2026, 2:30 late home",
        )
    }

    @Test
    fun `the night has hours of two days`() {
        assertMeanings(
            "3 nokte" to "Dudeka 29, 2026, 3:00 early home",
            "11 nokte" to "Dudeka 29, 2026, 11:00 late home",
            "12 nokte" to "Dudeka 29, 2026, 12:00 early home",
        )
    }

    @Test
    fun `the time until a moment`() {
        assertMeanings(
            "zorkages until Primo 5 2027" to "Primo 5, 2027 − Dudeka 29, 2026 → zorkages",
            "zorks until 11:00 late" to
                "Dudeka 29, 2026, 11:00 late home − Dudeka 29, 2026, 9:36 late home → zorks",
            "zorks until 9:00 early" to
                "Dudeka 30, 2026, 9:00 early home − Dudeka 29, 2026, 9:36 late home → zorks",
            "kiom zorkages until Primo 5 2027" to "Primo 5, 2027 − Dudeka 29, 2026 → zorkages",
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
            "2027. 1. 5." to "Primo 5, 2027",
            "5. 1. 2027" to "Primo 5, 2027",
            "5.1.2027." to "Primo 5, 2027",
            "2027 jaro 5 Primo" to "Primo 5, 2027",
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
