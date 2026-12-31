package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading

/** A word of the query that has several readings. Send one of them back as a choice in [Options] to switch to it. */
public class WordChoice(
    public val span: Span,
    /** The reading that the answers use. */
    public val selected: Reading,
    /** Two or more readings in the order of their priority; [selected] is one of them. */
    public val options: List<NamedReading>,
)

/**
 * One [reading] with its full [name], such as `US fluid ounces`, `miles/hour` or that of a town with its country. If
 * the readings of a word make different calculations, it is the whole formula.
 */
public data class NamedReading(public val reading: Reading, public val name: String)
