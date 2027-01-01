package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.AngleUnits
import net.akazakov.unitcast.parser.core.catalog.BaseDimension
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.RateShape
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import java.math.BigDecimal

private val stretch = Dimension.of(BaseDimension("stretch"))
private val lapse = Dimension.of(BaseDimension("lapse"))
private val bulk = Dimension.of(BaseDimension("bulk"))
private val glow = Dimension.of(BaseDimension("glow"))
private val worth = Dimension.of(BaseDimension("worth"))
private val buzz = Dimension.of(BaseDimension("buzz"))
private val space = stretch.power(Fraction.of(3))

private val blip = CatalogUnit("blip", stretch, sizeRank = 1)
private val bloop = CatalogUnit("bloop", stretch, sizeRank = 2)
private val blorp = CatalogUnit("blorp", stretch, sizeRank = 3)
private val zorkling = CatalogUnit("zorkling", lapse, sizeRank = 1)
private val zorklet = CatalogUnit("zorklet", lapse, sizeRank = 2, part = zorkling)
private val zork = CatalogUnit("zork", lapse, sizeRank = 3, part = zorklet)
private val zorkage = CatalogUnit("zorkage", lapse, sizeRank = 4)
private val glim = CatalogUnit("glim", bulk, sizeRank = 1)
private val heavyDax = CatalogUnit("heavy-dax", bulk, sizeRank = 2)
private val dollop = CatalogUnit("dollop", space, sizeRank = 2)
private val wetDax = CatalogUnit("wet-dax", space, sizeRank = 1)
private val frob = CatalogUnit("frob", worth, sizeRank = 4, standard = "frob")
private val frobling = CatalogUnit("frobling", worth, sizeRank = 1, standard = "frob")
private val dreck = CatalogUnit("dreck", worth, sizeRank = 3, standard = "dreck")
private val dreckling = CatalogUnit("dreckling", worth, sizeRank = 2, standard = "dreck")
private val fizzle = CatalogUnit("fizzle", buzz, sizeRank = 1)
private val hum = CatalogUnit("hum", buzz / lapse, sizeRank = 1, RateShape(buzz, lapse, written = false))
private val guzzle =
    CatalogUnit(
        "guzzle",
        space / stretch,
        1,
        RateShape(space, stretch, written = true),
    )
private val swelter =
    CatalogUnit("swelter", glow, sizeRank = 1, hasArbitraryZero = true)
private val gizmo = CatalogUnit("gizmo", Dimension.of(BaseDimension("gizmo")), sizeRank = 1, isCounted = true)
private val whirl = CatalogUnit("whirl", Dimension.None, sizeRank = 1)

/** How the invented language writes a unit. */
internal val inventedNames: UnitNames = UnitNames { unit, place ->
    val isOne = place == UnitPlace.Each || (place is UnitPlace.After && place.number?.compareTo(BigDecimal.ONE) == 0)
    if (isOne) singularOf(unit) else pluralOf(unit)
}

private fun singularOf(unit: CatalogUnit): String = when (unit) {
    frob -> "FRB"
    guzzle -> "dollop/9 bloops"
    else -> unit.id.replace('-', ' ')
}

private fun pluralOf(unit: CatalogUnit): String = when (unit) {
    frob -> "FRB"
    guzzle -> "dollops/9 bloops"
    heavyDax, wetDax -> "${singularOf(unit)}es"
    else -> "${singularOf(unit)}s"
}

private val units =
    listOf(blip, bloop, blorp, zorkling, zorklet, zork, zorkage, glim, heavyDax, dollop, wetDax) +
        listOf(frob, frobling, dreck, dreckling, fizzle, hum, guzzle, whirl, swelter, gizmo)

/**
 * Made-up units, one for each situation that a rule has to tell apart:
 *
 * - `in` is both a word and a spelling of the blip, which is smaller than the bloop and the blorp;
 * - `euler` is both a number and a spelling of the bloop;
 * - `glim in` is a name that ends with this word;
 * - the zork, its part the zorklet and the part of that, the zorkling, are durations;
 * - the zorkage is one too, but longer than the unit of the clock, the zork;
 * - the FRB and the frobling have one standard, the dreck has another one, and `smidge` is a part of either;
 * - `dax` is heavy first and wet second;
 * - `lap` is a zork first and a zorklet second, and the other way round in the region `WW`;
 * - `zz` is a glim first and a zork second;
 * - `sunzorko` and `zorkosune` are a zork, or the word for the hour of another clock;
 * - `unubloop` names one bloop, which nobody counts, and `enbloop` one that holds what is counted;
 * - `zorkone` and `zorkletone` are forms for "in zorks" and "in zorklets";
 * - `kiomzorke` asks how many zorks there are;
 * - `zorko` is a zork, and in the language also the word after an hour of the clock;
 * - `¤` is written before a number, and a gribble is a thousand of them;
 * - a warble is written as a quotient of units, a hum only implies one, a guzzle has one in its name;
 * - the whirl has no dimension;
 * - the zero of the swelter is arbitrary, and `swig` is a swelter first and a fizzle second.
 */
internal val inventedCatalog: UnitCatalog = catalogWith()

/** The same with the words that only one language has, each one for the unit `id`, and for no other one. */
internal fun catalogWith(vararg words: LanguageUnit): UnitCatalog = UnitCatalog(
    spellings = units.flatMap { unit ->
        setOf(singularOf(unit), pluralOf(unit)).map { UnitSpelling(it, UnitReading(unit), isName = true) }
    } +
        listOf(
            UnitSpelling("in", UnitReading(blip)),
            UnitSpelling("euler", UnitReading(bloop)),
            UnitSpelling("glim in", UnitReading(listOf(TemplateFactor(glim, 1), TemplateFactor(blip, 1)))),
            UnitSpelling("zz", UnitReading(glim)),
            UnitSpelling("zz", UnitReading(zork)),
            UnitSpelling("sunzorko", UnitReading(zork), writtenBefore = true),
            UnitSpelling("zorkosune", UnitReading(zork)),
            UnitSpelling("unubloop", UnitReading(bloop), singular = UnitSpelling.Singular.Asked),
            UnitSpelling("enbloop", UnitReading(bloop), singular = UnitSpelling.Singular.Whole),
            UnitSpelling("unublip", UnitReading(blip), singular = UnitSpelling.Singular.Asked),
            UnitSpelling("zorko", UnitReading(zork)),
            UnitSpelling("zorkone", UnitReading(zork)),
            UnitSpelling("zorkletone", UnitReading(zorklet)),
            UnitSpelling("kiomzorke", UnitReading(zork)),
            UnitSpelling("smidge", UnitReading(frobling)),
            UnitSpelling("smidge", UnitReading(dreckling)),
            UnitSpelling("dax", UnitReading(heavyDax)),
            UnitSpelling("dax", UnitReading(wetDax)),
            UnitSpelling("lap", UnitReading(zork)),
            UnitSpelling("lap", UnitReading(zorklet), regions = setOf("WW")),
            UnitSpelling("¤", UnitReading(frob), writtenBefore = true),
            UnitSpelling("gribble", UnitReading(listOf(TemplateFactor(frob, 1)), count = BigDecimal(1000))),
            UnitSpelling("late gribble", UnitReading(frob)),
            UnitSpelling("dua gribble", UnitReading(frob)),
            UnitSpelling("swig", UnitReading(swelter)),
            UnitSpelling("swig", UnitReading(fizzle)),
            UnitSpelling("warble", UnitReading(listOf(TemplateFactor(blip, 1), TemplateFactor(zork, -1)))),
        ) +
        words.map { word -> UnitSpelling(word.text, readingOf(word.unit), language = word.language) },
    clock = zork,
    angles = AngleUnits(listOf(whirl), circular = whirl),
)

/** What the [text] means in one [language]. */
internal class LanguageUnit(val language: String, val text: String, val unit: String)

internal fun readingOf(unit: String): UnitReading = UnitReading(units.single { it.id == unit })
