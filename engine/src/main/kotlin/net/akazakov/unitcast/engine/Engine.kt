package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitLengths
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

/**
 * Answers a line of text. This is the only entry point that an interface needs.
 *
 * Creating an engine reads the unit data and builds indexes: create it once, off the main thread, and keep it. It is
 * immutable, so several threads can use it. It has no clock and does no input or output.
 *
 * A query may use the words of all [languages], which are codes of [supportedLanguages]. If a word means something in
 * two of them, the rest of the query decides, then what the user prefers, and only then the order of the [languages].
 * Other codes are ignored, and if none remain, the first supported language is read. The parsed line and the answers
 * are in
 * the language [shown], or else in the first one. Other languages need another engine.
 */
public class Engine(languages: List<String> = supportedLanguages().take(1), shown: String? = null) {
    private val language = knownLanguages(languages).let { active ->
        LanguageSet(active, shown = shown?.takeIf { it in supportedLanguages() } ?: active.first())
    }
    private val catalog = UnitCatalog(language.spellings, UnitData.clock, UnitData.angles)
    private val parser = QueryParser(catalog, language, contextRules)
    private val printer = ParsedLinePrinter(language)
    private val unitText = UnitText(language.units, language.zones)
    private val clearNames = ClearNames(language, ::meaningsOf)
    private val typedText = UnitText(language.typedUnits, language.zones)

    /** The plain words that can mean another unit for the same quantity, by the unit whose name they are. */
    private val sharedWords: Map<String, String> by lazy {
        val readings = language.spellings.groupBy(
            { it.text.lowercase() },
            { it.reading.unit().factors.singleOrNull()?.unit },
        )
        language.plainNames.filter { (id, word) ->
            val dimension = UnitData.unit(id).dimension
            readings[word.lowercase()].orEmpty().any { it != null && it.usual.id != id && it.dimension == dimension }
        }
    }

    /**
     * The unit that the plain word for a unit means to this user, by their ids, if it is another one for the same
     * quantity. People do not ask for a version of a gallon, but for a gallon.
     */
    public fun versionsFor(request: Request): Map<String, String> {
        val reader = with(request) { Reader(locale.region, options.favourites, options.languages, options.local) }
        val last = versions.get()
        return if (last?.first == reader) last.second else findVersions(request).also { versions.set(reader to it) }
    }

    private fun findVersions(request: Request): Map<String, String> = sharedWords.mapNotNull { (id, word) ->
        val amount = treeOf("1 $word", request, choices = false) as? Quantity
        val meant = amount?.unit?.factors?.singleOrNull()?.takeIf { it.exponent == 1 }?.unit?.usual
        if (meant == null || meant.id == id || meant.dimension != UnitData.unit(id).dimension) null else id to meant.id
    }.toMap()

    /** What decides the meaning of a word that stands alone. */
    private data class Reader(
        val region: String,
        val favourites: Map<String, Double>,
        val languages: Map<String, Double>,
        val local: Set<String>,
    )

    /** The last versions that were found, because they stay the same while the user types. */
    private val versions = AtomicReference<Pair<Reader, Map<String, String>>?>()

    /** Nothing in the [request] is more exact than a second. */
    public fun answer(request: Request): Response = when (val parsed = parse(request.text, request)) {
        is ParseResult.Failure -> Response.NotUnderstood(parsed.error)
        is ParseResult.Success -> calculate(parsed, request)
    }

    /**
     * How to type the unit [key], one of [usualKeyOf], after a number into a query with the locale and the favourites
     * of [request], whose text does not matter. `null` if there is no such unit, or if none of its names means it to
     * this user.
     */
    public fun wordFor(key: String, request: Request): UnitWord? = wordFor(key) { word ->
        val amount = treeOf("1 $word", request, choices = false) as? Quantity
        amount?.unit?.usual()?.key() == key
    }

    /**
     * How to type those of the units [keys] that convert the query of the [request] if they are typed after it. There
     * are none if the query has a target. After some amounts a unit goes with the last number: `5 kg * 2 lb` does not
     * convert `5 kg * 2`.
     */
    public fun targetsAmong(keys: Sequence<String>, request: Request): Sequence<UnitWord> {
        val amount = treeOf(request.text, request)
        if (amount == null || amount is Convert) return emptySequence()
        return keys.mapNotNull { key ->
            wordFor(key) { word ->
                val converted = treeOf("${request.text.trimEnd()} $word", request) as? Convert
                val target = converted?.target as? Target.Unit
                target?.expression?.usual()?.key() == key && converted.value.hasSameMeaningAs(amount)
            }
        }
    }

    /**
     * The unit [key] by the first of its symbol, its name and its other spellings that [isUnderstood], in an active
     * language.
     */
    private fun wordFor(key: String, isUnderstood: (String) -> Boolean): UnitWord? = unitOf(key)
        ?.let { sequenceOf(typedText.symbol(it), typedText.name(it)) + clearNames.spellingsOf(it) }
        ?.find(isUnderstood)?.let { UnitWord(key, it) }

    private fun treeOf(text: String, request: Request, choices: Boolean = true): Node? {
        val preferences = request.options
        val options = if (choices) {
            preferences
        } else {
            Options(
                answers = 1,
                favourites = preferences.favourites,
                languages = preferences.languages,
                local = preferences.local,
            )
        }
        return (parse(text, request, options) as? ParseResult.Success)?.tree
    }

    private fun parse(text: String, request: Request, options: Options = request.options): ParseResult {
        val preferred = options.favourites.entries.flatMap { (key, score) -> readingsOf(key).map { it to score } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, scores) -> scores.sum() }
        return parser.parse(
            Query(
                text,
                request.locale,
                request.now,
                request.zone,
                options.choices,
                preferred,
                options.readings,
                options.languages,
                localReadings(options.local),
            ),
        )
    }

    /** The units of a [text] with each reading of its words, whoever types it. `null` if it has no meaning. */
    private fun meaningsOf(text: String): List<List<UnitExpression>>? {
        val anybody = Query(text, anywhere, Instant.EPOCH, ZoneOffset.UTC)
        val parsed = parser.parse(anybody) as? ParseResult.Success ?: return null
        val readings = parsed.ambiguousWords.flatMap { it.options }
        return listOf(parsed.tree.units()) + readings.map { listOfNotNull((it as? UnitReading)?.unit()) }
    }

    private fun understood(parsed: ParseResult.Success, request: Request) =
        UnderstoodQuery(parsed, request, printer, language, unitText, clearNames, versionsFor(request)) {
            treeOf(it, request, choices = false)
        }

    private fun calculate(parsed: ParseResult.Success, request: Request): Response {
        val query = understood(parsed, request)
        return when (val evaluation = query.evaluation) {
            is Evaluation.Failure -> Response.NotComputable(evaluation.error, query.line, query.choices)

            is Evaluation.Success -> {
                Response.Answered(
                    query.line,
                    query.choices,
                    query.answersTo(evaluation.result),
                    usesRates = query.units.any { it.hasMoney() },
                    units = query.used,
                    languages = parsed.languages,
                    readings = parsed.ambiguousWords.map { ReadingChoice(it.span, it.selected) },
                    hasManyTargets = query.hasManyTargets,
                    open = openDimension(evaluation.result),
                )
            }
        }
    }
}

/** For texts whose meaning must not depend on where the user lives. */
private val anywhere =
    LocaleData(region = "", decimalSeparator = '.', groupSeparator = null, dateOrder = DateOrder.YearFirst)

/** The dimension of an amount that the query does not convert, or `null`. */
private fun openDimension(result: Result): Dimension? =
    (result as? Amount)?.takeIf { it.target == null && !it.dimension.isNone }?.dimension

/** Units come from an interface's storage, which may be older than the data: `null` if there is none. */
internal fun unitOf(key: String): UnitExpression? = try {
    UnitData.expression(key).takeIf { it.factors.isNotEmpty() }
} catch (_: NoSuchElementException) {
    null
}

/** Those of the [uses] in a history that are of units and sets of units, and not of places and other words. */
public fun usesOfUnits(uses: Map<String, Double>): Map<String, Double> {
    val sets = UnitData.sets.map { it.key }
    return uses.filterKeys { it in sets || unitOf(it) != null }
}

/** No unit has one of these signs in its key. */
private const val PLACE_SIGN = "@"
private const val WORD_SIGN = "~"

/** The key of a [reading] that does not denote a unit. */
internal fun signedKeyOf(reading: Reading): String? = when (reading) {
    is ZoneReading -> PLACE_SIGN + reading.name
    is WordReading -> WORD_SIGN + reading.id
    is UnitReading -> null
}

private fun readingOf(key: String): Reading? = when {
    key.startsWith(PLACE_SIGN) -> ZoneReading(key.drop(1))
    key.startsWith(WORD_SIGN) -> WordReading(key.drop(1))
    else -> unitOf(key)?.toReading()
}

/**
 * What using the unit or the word with this [key] favors. The length of a month in a price for each month is one
 * for every month, and that of a year also applies to a decade.
 */
private fun readingsOf(key: String): List<Reading> {
    val reading = readingOf(key)
    val lengths = (reading as? UnitReading)?.factors.orEmpty().flatMap { UnitLengths.followersOf(it.unit) }
    return (listOfNotNull(reading) + lengths.map { UnitReading(listOf(TemplateFactor(it, exponent = 1))) }).distinct()
}

/** The units with these [keys], and those that are parts of one of them. */
private fun localReadings(keys: Set<String>): Set<Reading> = if (keys.isEmpty()) {
    emptySet()
} else {
    keys.mapNotNullTo(HashSet<Reading>()) { readingOf(it) } +
        UnitData.definitions.filter { it.scale.currency in keys }.map { UnitReading(it.unit) }
}

private fun UnitExpression.toReading() = UnitReading(factors.map { TemplateFactor(it.unit, it.exponent) })
