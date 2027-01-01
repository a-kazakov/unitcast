package net.akazakov.unitcast.parser.rules

import java.util.Random

/** Writes random queries that use every rule. Most of them have a meaning, because the types of the parts fit. */
internal class RandomQueries(private val random: Random) {
    private enum class Type { Number, Percent, Stretch, Lapse, Worth, Rate, Moment }

    fun next(): String {
        val type = pick(*Type.entries.toTypedArray())
        val query = value(type, MAX_DEPTH)
        return if (random.nextInt(4) == 0) phrase(query, pick("in", "to", "into", "→"), target(type)) else query
    }

    private fun value(type: Type, depth: Int): String =
        if (depth == 0 || random.nextInt(5) == 0) leaf(type) else compound(type, depth - 1)

    private fun leaf(type: Type): String = when (type) {
        Type.Number -> pick(
            number(),
            number(),
            "½", "2 1/3", "3/4", "pi", "euler", "tri", "du sento", "0x1f", "7z", "2e30",
        )

        Type.Percent -> "${number()}%"

        Type.Stretch -> phrase(number(), pick("blips", "bloops", "in", "blorp"))

        Type.Lapse -> pick("${number()} zorks", "${number()} zorklets", "a zork", "2 zorks 5 zorklets", "1:20 zorks")

        Type.Worth -> pick("¤${number()}", "${number()} FRB", "¤3M", "2 gribble")

        Type.Rate -> pick("¤${number()}/zork", "¤${number()} a zork", "${number()} FRB per zorklet")

        Type.Moment -> pick(
            "now",
            "tomorrow",
            "noon",
            "15:20",
            "Primo 5",
            "next ven",
            "Primo 5, 2027 at 3:15 late far away",
        )
    }

    private fun compound(type: Type, depth: Int): String = when (type) {
        Type.Number -> number(depth)

        Type.Percent -> phrase(value(type, depth), sign(), leaf(type))

        Type.Moment -> pick(
            phrase(value(type, depth), sign(), group(Type.Lapse, depth)),
            phrase(group(Type.Lapse, depth), pick("after", "before", "from"), group(type, depth)),
            phrase(leaf(Type.Lapse), "ago"),
        )

        Type.Lapse -> lapse(depth)

        Type.Worth -> pick(
            amount(type, depth),
            phrase(group(Type.Rate, depth), pick("per", "for", "each"), leaf(Type.Lapse)),
            phrase(group(Type.Lapse, depth), "at", group(Type.Rate, depth)),
        )

        Type.Stretch, Type.Rate -> amount(type, depth)
    }

    private fun lapse(depth: Int): String {
        val start = group(Type.Moment, depth)
        val end = group(Type.Moment, depth)
        return pick(
            amount(Type.Lapse, depth),
            "$end - $start",
            "($start to $end)",
            "(from $start to $end)",
            "between $start and $end",
            phrase(group(Type.Worth, depth), "at", group(Type.Rate, depth)),
        )
    }

    private fun number(depth: Int): String {
        val number = group(Type.Number, depth)
        val function = pick("squareroot", "sine", "maximum", "round")
        return pick(
            phrase(number, pick("+", "-", "*", "/", "multiplied"), value(Type.Number, depth)),
            number + pick("^2", "^-1", "^0.5", "^(1/2)"),
            phrase(number, pick("squared", "!", "²")),
            "-" + value(Type.Number, depth),
            "$function(${value(Type.Number, depth)})",
            "minimum(${value(Type.Stretch, depth)}, ${value(Type.Stretch, depth)}) / ${leaf(Type.Stretch)}",
            phrase(number, "choose", group(Type.Number, depth)),
            phrase(group(Type.Stretch, depth), "/", group(Type.Stretch, depth)),
        )
    }

    /** What can be done with values of every dimension. */
    private fun amount(type: Type, depth: Int): String {
        val value = group(type, depth)
        val function = pick("average", "maximum")
        return pick(
            phrase(value, sign(), value(type, depth)),
            phrase(value, sign(), leaf(Type.Percent)),
            phrase(value, pick("*", "/"), group(Type.Number, depth)),
            phrase(group(Type.Number, depth), "*", value),
            phrase(leaf(Type.Percent), pick("of", "off", "on", "more than", "less than"), value),
            "$function(${value(type, depth)}, ${value(type, depth)})",
            "-$value",
        )
    }

    private fun group(type: Type, depth: Int): String {
        val value = value(type, depth)
        return if (random.nextInt(3) == 0) value else "($value)"
    }

    private fun target(type: Type): String = when (type) {
        Type.Number -> pick("%", "base 7", "dozenal")
        Type.Percent -> "%"
        Type.Stretch -> pick("in", "bloops", "bloops + in", "blips bloops blorps")
        Type.Lapse -> pick("zorklets", "1/zork", "zorks, zorklets and zorklings")
        Type.Worth -> pick("froblings", "FRB froblings")
        Type.Rate -> pick("FRB/zorklet", "FRB per zork", "FRB + froblings")
        Type.Moment -> pick("far away", "unix", "middle+05:30")
    }

    private fun number(): String = pick("0", "1", "7", "42", "0.5", "1.250", "3,600", ".75")

    private fun sign(): String = pick("+", "-")

    private fun phrase(vararg parts: String): String = parts.joinToString(" ")

    private fun <T> pick(vararg options: T): T = options[random.nextInt(options.size)]

    private companion object {
        const val MAX_DEPTH = 4
    }
}
