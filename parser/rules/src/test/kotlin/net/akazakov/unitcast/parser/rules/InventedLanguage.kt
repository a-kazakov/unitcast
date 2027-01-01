package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.language.CalendarWords
import net.akazakov.unitcast.parser.core.language.ConstantName
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.LanguageWords
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.PrintedWords
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.token.silent
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal
import java.time.ZoneId
import java.time.ZoneOffset

private val monthNames =
    listOf("Primo", "Dua", "Tria", "Kvara", "Kvina", "Sesa", "Sepa", "Okto", "Nauxa", "Deka", "Undeka", "Dudeka")

/** A small language. Most words are the names of their roles, so a test reads like its rule. */
internal object InventedLanguage : LanguagePack, LanguageWords {
    override val code: String = "invented"
    override val languages: List<LanguageWords> = listOf(this)
    private val sameAsRole =
        listOf("per", "at", "for", "over", "in", "to", "into", "percent", "of", "off", "on") +
            listOf("by", "choose", "modulo", "article", "each", "after", "before", "from", "ago", "until", "between") +
            listOf("and", "decimal-mark", "base", "unix", "now", "this", "next") +
            listOf(
                "share",
                "share-of",
                "share-after",
                "out-of",
                "percent-change",
                "which-weekday",
                "which-weekday-today",
            ) +
            listOf("rate", "roman", "fraction", "zone-difference") +
            listOf("last", "noon", "midnight")

    override val roles: List<RoleWord> =
        sameAsRole.map { RoleWord(it, WordRole(it)) } +
            listOf(
                RoleWord("%", WordRole("percent")),
                RoleWord("in", WordRole("ahead-before")),
                RoleWord("poste", WordRole("ahead-after")),
                RoleWord("postea", silent),
                RoleWord("postea", WordRole("ahead-after")),
                RoleWord("pasinte", WordRole("ago-before")),
                RoleWord("cente", WordRole("percent-before")),
                RoleWord("ies", WordRole("of-reversed")),
                RoleWord("rabate", WordRole("percent-off")),
                RoleWord("rabato", WordRole("off-after")),
                RoleWord("rabatante", WordRole("off-before")),
                RoleWord("dekonoj", WordRole("tenths-left")),
                RoleWord("pere", WordRole("per-after")),
                RoleWord("daure", WordRole("for-after")),
                RoleWord("rapide", WordRole("at-after")),
                RoleWord("iesante", WordRole("of-after")),
                RoleWord("horloge", WordRole("oclock")),
                RoleWord("zorko", WordRole("oclock")),
                RoleWord("horo", WordRole("oclock-before")),
                RoleWord("sunhoro", WordRole("oclock-before"), value = 6),
                RoleWord("sunzorko", WordRole("oclock-before"), value = 6),
                RoleWord("zorkosune", WordRole("oclock"), value = 6),
                RoleWord("vespere", WordRole("oclock"), value = 18),
                RoleWord("nokte", WordRole("night")),
                RoleWord("zorkone", WordRole("in-unit")),
                RoleWord("zorkletone", WordRole("in-unit")),
                RoleWord("kiomzorke", WordRole("how-many-unit")),
                RoleWord("duontria", WordRole("half-past"), value = 2),
                RoleWord("kajduono", WordRole("and-half")),
                RoleWord("duonajo", WordRole("and-half")),
                RoleWord("milion", WordRole("decimals-after"), value = 2),
                RoleWord("poe", WordRole("past-oclock")),
                RoleWord("jaro", WordRole("era")),
                RoleWord("laue", WordRole("zone-before")),
                RoleWord("zono", WordRole("zone-after")),
                RoleWord("kiom", silent),
                RoleWord("kiom", WordRole("how-many")),
                RoleWord("la", silent),
                RoleWord("la", WordRole("per")),
                RoleWord("poi", WordRole("from-after")),
                RoleWord("gise", WordRole("until-after")),
                RoleWord("percenta", WordRole("percent-of")),
                RoleWord("pote", WordRole("per")),
                RoleWord("pote", WordRole("at")),
                RoleWord("pote", WordRole("by")),
                RoleWord("wo", WordRole("per")),
                RoleWord("wo", WordRole("in")),
                RoleWord("wo", WordRole("over")),
                RoleWord("wo kota", WordRole("share")),
                RoleWord("_n", silent),
                RoleWord("kur_", WordRole("to")),
                RoleWord("a", WordRole("article")),
                RoleWord("yesterday", WordRole("from-today"), value = -1),
                RoleWord("today", WordRole("from-today"), value = 0),
                RoleWord("tomorrow", WordRole("from-today"), value = 1),
                RoleWord("punkto", WordRole("decimal-mark")),
                RoleWord("more than", WordRole("more-than")),
                // Its first word also looks like a beginning, a unit and an ending.
                RoleWord("kurblips than", WordRole("more-than")),
                RoleWord("less than", WordRole("less-than")),
                RoleWord("dozenal", WordRole("radix"), value = 12),
                RoleWord("ono", WordRole("ordinal")),
                RoleWord("early", WordRole("before-noon")),
                RoleWord("late", WordRole("after-noon")),
                RoleWord("T", WordRole("iso-separator"), caseSensitive = true),
                RoleWord("Z", WordRole("iso-utc"), caseSensitive = true),
            )
    override val operators: List<OperatorWord> = listOf(OperatorWord("multiplied", Operator.Multiply))
    override val powerSuffixes: List<PowerWord> = listOf(PowerWord("squared", 2))
    override val powerPrefixes: List<PowerWord> = listOf(PowerWord("cubic", 3))
    override val functions: List<FunctionName> =
        MathFunction.entries.map { FunctionName(it.name.map { char -> char.lowercase() }.joinToString(""), it) }
    override val constants: List<ConstantName> =
        listOf(ConstantName("pi", Constant.Pi), ConstantName("euler", Constant.E))
    override val numberWords: List<NumberWord> =
        listOf("nil", "unu", "du", "tri", "kvar", "kvin", "ses", "hept", "ok", "naux", "dek", "undek")
            .mapIndexed { index, text -> NumberWord(text, index.toBigDecimal(), NumberWordKind.Unit) } +
            listOf(
                NumberWord("dudek", BigDecimal(20), NumberWordKind.Ten),
                NumberWord("tridek", BigDecimal(30), NumberWordKind.Ten),
                NumberWord("sento", BigDecimal(100), NumberWordKind.Hundred),
                NumberWord("dusento", BigDecimal(200), NumberWordKind.Hundreds),
                NumberWord("miriado", BigDecimal(10_000), NumberWordKind.Myriad),
                NumberWord("doz", BigDecimal(12), NumberWordKind.Dozen),
                NumberWord("mylo", BigDecimal(1000), NumberWordKind.Scale),
                NumberWord("milion", BigDecimal(1_000_000), NumberWordKind.Scale),
                NumberWord("duono", BigDecimal(2), NumberWordKind.Fraction),
                NumberWord("duonajo", BigDecimal(2), NumberWordKind.Fraction),
                NumberWord("triono", BigDecimal(3), NumberWordKind.Fraction),
            )
    override val numberSuffixes: List<NumberSuffix> =
        listOf(
            NumberSuffix("z", BigDecimal(1000), standsAlone = true),
            NumberSuffix("M", BigDecimal(1_000_000)),
        )
    override val numberSyntax: NumberSyntax = NumberSyntax(listOf('e'), mapOf('x' to 16))
    override val calendar: CalendarWords =
        CalendarWords(
            months = monthNames.withIndex().associate { (index, name) -> name.lowercase() to index + 1 },
            weekdays = listOf("lun", "mard", "mer", "jov", "ven", "sab", "dim").withIndex()
                .associate { (index, name) -> name to index + 1 },
        )
    override val zones: ZoneNames = InventedZones
    override val units: UnitNames = inventedNames
    override val ignoredEndings: Set<String> = setOf("=")
    override val printed: PrintedWords =
        PrintedWords(
            date = { monthNames[it.monthValue - 1] + " ${it.dayOfMonth}, " + it.year.toString().padStart(4, '0') },
            time = { digits, isEarly -> digits + if (isEarly) " early" else " late" },
            percent = "%",
            timestamp = "unix",
            numberBase = "base",
            moment = { date, time -> "$date, $time" },
            day = "which-weekday",
            notation = { it.name.lowercase() },
        )
}

/**
 * Home is where the user lives, Away half an hour off a full hour, and Middle is universal time. Twin is the name of
 * two
 * places, the better known one with the time of Away and the other one with that of Home.
 */
internal object InventedZones : ZoneNames {
    val home: ZoneId = ZoneId.of("America/Los_Angeles")
    val away: ZoneId = ZoneId.of("Asia/Kolkata")
    private val names = mapOf("home" to home, "far away" to away, "middle" to ZoneId.of("UTC"))

    override fun isBeginning(phrase: String): Boolean = names.keys.any { it.startsWith("${phrase.lowercase()} ") }

    override fun meaningsOf(phrase: String, languages: List<String>): List<NamedZone> =
        when (val key = phrase.lowercase()) {
            "twin" -> listOf(NamedZone(away, "Twin, Up"), NamedZone(home, "Twin, Down"))
            "twin, up" -> listOf(NamedZone(away, "Twin, Up"))
            "twin, down" -> listOf(NamedZone(home, "Twin, Down"))
            else -> listOfNotNull(names[key]?.let(::nameOf))
        }

    override fun nameOf(zone: ZoneId): NamedZone {
        val name = names.entries.firstOrNull { it.value == zone }?.key ?: "middle$zone"
        return NamedZone(zone, if (zone == ZoneOffset.UTC) "middle+00:00" else name)
    }
}
