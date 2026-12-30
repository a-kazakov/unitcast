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
import java.math.BigDecimal

private val stretch = Dimension.of(BaseDimension("stretch"))
private val lapse = Dimension.of(BaseDimension("lapse"))
private val bulk = Dimension.of(BaseDimension("bulk"))
private val glow = Dimension.of(BaseDimension("glow"))
private val worth = Dimension.of(BaseDimension("worth"))
private val buzz = Dimension.of(BaseDimension("buzz"))
private val space = stretch.power(Fraction.of(3))

private val blip = CatalogUnit("blip", "blip", "blips", stretch, sizeRank = 1)
private val bloop = CatalogUnit("bloop", "bloop", "bloops", stretch, sizeRank = 2)
private val blorp = CatalogUnit("blorp", "blorp", "blorps", stretch, sizeRank = 3)
private val zorkling = CatalogUnit("zorkling", "zorkling", "zorklings", lapse, sizeRank = 1)
private val zorklet = CatalogUnit("zorklet", "zorklet", "zorklets", lapse, sizeRank = 2, part = zorkling)
private val zork = CatalogUnit("zork", "zork", "zorks", lapse, sizeRank = 3, part = zorklet)
private val zorkage = CatalogUnit("zorkage", "zorkage", "zorkages", lapse, sizeRank = 4)
private val glim = CatalogUnit("glim", "glim", "glims", bulk, sizeRank = 1)
private val heavyDax = CatalogUnit("heavy-dax", "heavy dax", "heavy daxes", bulk, sizeRank = 2)
private val dollop = CatalogUnit("dollop", "dollop", "dollops", space, sizeRank = 2)
private val wetDax = CatalogUnit("wet-dax", "wet dax", "wet daxes", space, sizeRank = 1)
private val frob = CatalogUnit("frob", "FRB", "FRB", worth, sizeRank = 4, standard = "frob")
private val frobling = CatalogUnit("frobling", "frobling", "froblings", worth, sizeRank = 1, standard = "frob")
private val dreck = CatalogUnit("dreck", "dreck", "drecks", worth, sizeRank = 3, standard = "dreck")
private val dreckling = CatalogUnit("dreckling", "dreckling", "drecklings", worth, sizeRank = 2, standard = "dreck")
private val fizzle = CatalogUnit("fizzle", "fizzle", "fizzles", buzz, sizeRank = 1)
private val hum = CatalogUnit("hum", "hum", "hums", buzz / lapse, sizeRank = 1, RateShape(buzz, lapse, written = false))
private val guzzle =
    CatalogUnit(
        "guzzle",
        "dollop/9 bloops",
        "dollops/9 bloops",
        space / stretch,
        1,
        RateShape(space, stretch, written = true),
    )
private val swelter =
    CatalogUnit("swelter", "swelter", "swelters", glow, sizeRank = 1, hasArbitraryZero = true)
private val whirl = CatalogUnit("whirl", "whirl", "whirls", Dimension.None, sizeRank = 1)

private val units =
    listOf(blip, bloop, blorp, zorkling, zorklet, zork, zorkage, glim, heavyDax, dollop, wetDax) +
        listOf(frob, frobling, dreck, dreckling, fizzle, hum, guzzle, whirl, swelter)

/**
 * Made-up units, one for each situation that a rule has to tell apart:
 *
 * - `in` is both a word and a spelling of the blip, which is smaller than the bloop and the blorp;
 * - `glim in` is a name that ends with this word;
 * - the zork, its part the zorklet and the part of that, the zorkling, are durations;
 * - the zorkage is one too, but longer than the unit of the clock, the zork;
 * - the FRB and the frobling share one standard, the dreck has another one, and `smidge` is a part of either;
 * - `dax` is heavy first and wet second, `daxy` the other way round in the region `WW`;
 * - `zz` is a glim first and a zork second;
 * - `¤` is written before a number, and a gribble is a thousand of them;
 * - a warble is written as a quotient of units, a hum only implies one, a guzzle has one in its name;
 * - the whirl has no dimension;
 * - the zero of the swelter is arbitrary, and `swig` is a swelter first and a fizzle second.
 */
internal val inventedCatalog: UnitCatalog = UnitCatalog(
    spellings = units.flatMap { unit -> setOf(unit.one, unit.many).map { UnitSpelling(it, UnitReading(unit)) } } +
        listOf(
            UnitSpelling("in", UnitReading(blip)),
            UnitSpelling("glim in", UnitReading(listOf(TemplateFactor(glim, 1), TemplateFactor(blip, 1)))),
            UnitSpelling("zz", UnitReading(glim)),
            UnitSpelling("zz", UnitReading(zork)),
            UnitSpelling("smidge", UnitReading(frobling)),
            UnitSpelling("smidge", UnitReading(dreckling)),
            UnitSpelling("dax", UnitReading(heavyDax)),
            UnitSpelling("dax", UnitReading(wetDax)),
            UnitSpelling("daxy", UnitReading(heavyDax)),
            UnitSpelling("daxy", UnitReading(wetDax), regions = setOf("WW")),
            UnitSpelling("¤", UnitReading(frob), writtenBefore = true),
            UnitSpelling("gribble", UnitReading(listOf(TemplateFactor(frob, 1)), count = BigDecimal(1000))),
            UnitSpelling("swig", UnitReading(swelter)),
            UnitSpelling("swig", UnitReading(fizzle)),
            UnitSpelling("warble", UnitReading(listOf(TemplateFactor(blip, 1), TemplateFactor(zork, -1)))),
        ),
    clock = zork,
    angles = AngleUnits(listOf(whirl), circular = whirl),
)
