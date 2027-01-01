package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.withLengths
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.exchanged
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.parser.core.tree.place
import net.akazakov.unitcast.units.key
import java.time.temporal.ChronoUnit

/** The text of a [request] with one meaning, and what it is worth. */
internal class UnderstoodQuery(
    private val parsed: ParseResult.Success,
    private val request: Request,
    private val printer: ParsedLinePrinter,
    private val language: LanguageSet,
    private val unitText: UnitText,
    clear: ClearNames,
    private val versions: Map<String, String>,
    /** What a text means if this user types it, or `null` if it has no meaning. */
    private val meaningOf: (String) -> Node?,
) {
    private val unitsIn = { text: String -> meaningOf(text)?.units() }
    private val clearNames = clear.of(unitsIn)
    private val otherNames = clear.others(clearNames)
    private val here = language.zones.nameOf(request.zone)
    private val evaluator = Evaluator(request.rates, here)
    private val target = (parsed.tree as? Convert)?.target
    private val targetNames = TargetNames(request.text, target, unitText)

    /** The ambiguous words of the target, whose readings are answers, and all others, whose readings are choices. */
    private val targetWords: List<AmbiguousWord>
    private val sourceWords: List<AmbiguousWord>

    init {
        val source = (parsed.tree as? Convert)?.value?.span
        // A target can take a unit from the source: MB each inch.
        val spans = target?.spans().orEmpty().filterNot { source != null && it.overlaps(source) }
        val (inTarget, others) = parsed.ambiguousWords.partition { word -> spans.any(word.span::overlaps) }
        targetWords = inTarget
        sourceWords = others
    }

    /** What the query is worth with each meaning of its target, if there are several, the best one first. */
    private val targets: List<PossibleTarget> by lazy {
        val all = if (targetWords.isEmpty()) emptyList() else targetWords.map(::choicesOf).likelyCombinations()
        val possible = mutableListOf<PossibleTarget>()
        all.forEach { readings ->
            val meaning = readings.map { it.reading }
            val tree = treeWith(readings)
            if (tree == null || possible.any { it.isSameAs(meaning, tree) }) return@forEach
            val result = evaluator.evaluate(tree) as? Evaluation.Success ?: return@forEach
            possible += PossibleTarget(meaning, tree, result.result)
        }
        if (possible.size < 2) emptyList() else possible
    }

    /** The words of the target that differ between its meanings. */
    private val openWords: List<AmbiguousWord> by lazy {
        targetWords.filterIndexed { index, _ -> targets.distinctBy { it.readings[index] }.size > 1 }
    }

    /** Whether the target has several meanings, each of which has its own answer. */
    val hasManyTargets: Boolean get() = targets.isNotEmpty()

    /** What the query says with these [readings] of the words in its target. */
    private fun treeWith(readings: List<ReadingChoice>): Node? {
        val tree = parsed.tree as Convert
        val target = readings.zip(targetWords).fold(tree.target as Target?) { target, (choice, word) ->
            if (choice.reading == word.selected) target else target?.exchanged(word.span, word.selected, choice.reading)
        }
        // Another place needs to be read again, but most readings are units, and there can be many of them.
        if (target != null) return tree.copy(target = target)
        val source = sourceWords.map { ReadingChoice(it.span, it.selected) }
        val other = parsed.treeWith(source + readings) as? Convert
        // Tomorrow begins at another moment in each place.
        return other?.takeIf { it.target is Target.Day || it.value.hasSameMeaningAs(tree.value) }
    }

    /** The meanings that a [word] of the target has as an answer, the one that the query has now first. */
    private fun choicesOf(word: AmbiguousWord): List<ReadingChoice> =
        (listOf(word.selected) + word.options).distinct().map { ReadingChoice(word.span, it) }

    val evaluation: Evaluation = evaluator.evaluate(parsed.tree)

    private val names = ReadingNames(parsed.tree, unitText, request.locale)

    val line: ParsedLine get() = lineOf(parsed.tree)

    /** The words before the target with several readings that have a value. */
    val choices: List<WordChoice>
        get() = sourceWords.mapNotNull { word ->
            val isUnit = word.options.none { it is WordReading }
            val options = if (isUnit) {
                names.optionsOf(word).map { NamedReading(it, names.nameOf(it, word)) }
            } else {
                formulasOf(word)
            }
            if (options.size < 2) null else WordChoice(word.span, word.selected, options)
        }

    /**
     * The line for this [tree], which means the same if this user types it: the first one that does, with the full
     * names, with those that mean the units to this user, or with other spellings, see [ClearNames.others]. A word of
     * the target that means several units or places stays what it is. If only the length of the unit is open, it is
     * that of the main answer.
     */
    private fun lineOf(tree: Node): ParsedLine {
        val shown = evaluator.withLengths(tree)
        val plain = printer.print(shown, request.locale)
        val clear = printer.print(shown, request.locale, clearNames)
        val others = otherNames.map { printer.print(shown, request.locale, it) }
        // If no name has a second meaning, all lines are the same, and none has to be read.
        val lines = (listOf(plain, clear) + others).distinctBy { it.text }
        val line = lines.singleOrNull()
            ?: lines.find { meaningOf(it.text)?.let(evaluator::withLengths)?.hasSameMeaningAs(shown) == true }
            ?: clear
        val words = openWords.filter { word ->
            val index = targetWords.indexOf(word)
            targets.distinctBy { it.readings[index].usual() }.size > 1
        }
        return words.fold(line, targetNames::write)
    }

    /**
     * The readings of a [word] that is no unit in one of them, those with a value. The name is what the line shows for
     * the word, or, if this does not tell them all apart, the whole line.
     */
    private fun formulasOf(word: AmbiguousWord): List<NamedReading> {
        val others = request.options.choices.filter { it.span != word.span }
        val lines = names.optionsOf(word).mapNotNull { reading ->
            val isNow = reading == word.selected
            val tree = if (isNow) parsed.tree else parsed.treeWith(others + ReadingChoice(word.span, reading))
            val hasValue = isNow || tree?.let(evaluator::evaluate) is Evaluation.Success
            if (tree != null && hasValue) reading to lineOf(tree) else null
        }
        val pieces = lines.map { (reading, line) ->
            val shown = line.segmentOf(word.span)?.printed
            if (reading is WordReading) {
                shown?.let { line.text.substring(it.start, it.end) }
            } else {
                names.nameOf(reading, word)
            }
        }
        val isClear = null !in pieces && pieces.distinct().size == pieces.size
        return lines.zip(pieces) { (reading, line), piece ->
            NamedReading(reading, piece.takeIf { isClear } ?: line.text)
        }
    }

    /**
     * The units that the user has written or picked, and not those that the line only assumes, or those of a target
     * that could mean others.
     */
    val units: List<UnitExpression> = run {
        val picked = request.options.choices.map { it.span }.toSet()
        val clear = if (targets.isEmpty()) parsed.tree else (parsed.tree as Convert).value
        clear.units().filter { unit -> unit.factors.none { it.isOpen && it.span !in picked } }
    }

    /**
     * The keys of the [units], of the set of units that the query asks for, of the readings of other words, and of the
     * places that the user has picked. One that a name only means first does not count as used.
     */
    val used: List<String>
        get() {
            val set = (target as? Target.Units)?.takeIf { targets.isEmpty() }?.let { keysOf(it.expressions) }.orEmpty()
            val words = sourceWords.filter { word ->
                val picked = request.options.choices.find { it.span == word.span }?.reading
                word.selected !is ZoneReading || word.selected == picked
            }
            return (units.map { it.key() } + set + words.mapNotNull { signedKeyOf(it.selected) }).distinct()
        }

    /** Whether the query is this distance from now, so that the [answer] would only repeat it. */
    private fun isQuery(answer: ShownAnswer): Boolean =
        answer.kind == ShownAnswer.Kind.FromNow && answer.text.equals(request.text.trim(), ignoreCase = true)

    /** The answers for this [result] of the [evaluation], or one for each meaning of the target. */
    fun answersTo(result: Result): List<ShownAnswer> {
        val answers = if (targets.isEmpty()) {
            formsOf(result, parsed.tree).take(request.options.answers)
        } else {
            // The lengths of several units make many combinations.
            val targets = if (openWords.size > 1) targets.take(request.options.answers) else targets
            val shared = targets.map(::symbolsOf).groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            targets.map { answerFor(it, isShared = symbolsOf(it) in shared) }
        }
        return answers.take(1) + answers.drop(1).map { it.withoutExact() }
    }

    /** What the units of this [target] look like in its answer. */
    private fun symbolsOf(target: PossibleTarget): List<String> =
        (target.tree as Convert).target.units().map { unitText.symbol(it) }

    /** The answer for one [target]. Its unit needs a name if it [isShared], so that another answer looks the same. */
    private fun answerFor(target: PossibleTarget, isShared: Boolean): ShownAnswer {
        val answer = formsOf(target.result, target.tree).first()
        val open = target.readings.zip(targetWords).filter { (_, word) -> word in openWords }.map { it.first }
            .filter { isShared || it !is UnitReading }
        val unnamed = open.filterNot { unitText.isNamedIn(answer.text, it) }.map(names::nameOf).distinct()
            .filter { it !in answer.text }
        return answer.of(unnamed.joinToString("; "), answer.units + target.readings.mapNotNull(::signedKeyOf))
    }

    /** All forms of the [result] of this [tree]. */
    private fun formsOf(result: Result, tree: Node): List<ShownAnswer> {
        val options = request.options
        val now = request.now.truncatedTo(ChronoUnit.SECONDS)
        // One more, because one of them may be left out.
        val local = options.local.filterTo(HashSet()) { unitOf(it) != null }
        val wanted = AnswerRequest(
            options.answers + 1,
            usesOfUnits(options.favourites),
            units,
            now,
            here,
            local,
            versions,
        )
        val long = LongNumbers(tree, request.rates, here)
        val exact = ExactAnswers(tree, evaluator.exact)
        val words = language.answers
        val text = AnswerText(
            request.locale,
            printer,
            words,
            unitText,
            request.rates,
            long,
            exact,
            Rounding(tree, long),
        )
        return Converter(request.rates).answersTo(result, wanted).map { names.withLengths(text.show(it), unitsOf(it)) }
            .filterNot(::isQuery)
    }
}

/** What a query is worth with these [readings] of the words in its target, which make it this [tree]. */
private class PossibleTarget(val readings: List<Reading>, val tree: Node, val result: Result) {
    /** Whether other [readings] make the query this [tree] too. Two places can have the same time. */
    fun isSameAs(readings: List<Reading>, tree: Node): Boolean = tree.hasSameMeaningAs(this.tree) &&
        readings.filterIsInstance<ZoneReading>() == this.readings.filterIsInstance<ZoneReading>()
}

private fun Target.spans(): List<Span> = when (this) {
    is Target.Unit -> expression.factors.map { it.span }
    is Target.Units -> expressions.flatMap { it.factors }.map { it.span }
    is Target.Zone, is Target.Day -> listOfNotNull(place?.word?.span)
    is Target.NumberBase, is Target.Written, Target.Percent, Target.Timestamp -> emptyList()
}

private fun Span.overlaps(other: Span): Boolean = start < other.end && other.start < end

/**
 * One element of each list: the first ones, and then also each other element with the first ones of the other lists,
 * the earlier ones first. Two unusual meanings at once are not worth an answer.
 */
private fun <T> List<List<T>>.likelyCombinations(): List<List<T>> {
    val usual = map { it.first() }
    val others = withIndex().flatMap { (place, all) ->
        all.withIndex().drop(1).map { (rank, one) ->
            rank to usual.mapIndexed { index, first -> if (index == place) one else first }
        }
    }
    return listOf(usual) + others.sortedBy { it.first }.map { it.second }
}
