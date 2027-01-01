package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.rules.adjacent.AdjacentTargetRule
import net.akazakov.unitcast.parser.rules.article.ArticleRule
import net.akazakov.unitcast.parser.rules.at.AtRule
import net.akazakov.unitcast.parser.rules.by.ByRule
import net.akazakov.unitcast.parser.rules.change.ChangeRule
import net.akazakov.unitcast.parser.rules.choose.ChooseRule
import net.akazakov.unitcast.parser.rules.conversion.ConversionRule
import net.akazakov.unitcast.parser.rules.datetime.DateTimeRule
import net.akazakov.unitcast.parser.rules.interval.IntervalRule
import net.akazakov.unitcast.parser.rules.into.IntoRule
import net.akazakov.unitcast.parser.rules.lasting.ForRule
import net.akazakov.unitcast.parser.rules.mixed.MixedNumberRule
import net.akazakov.unitcast.parser.rules.modulo.ModuloRule
import net.akazakov.unitcast.parser.rules.neighbour.NeighbourRule
import net.akazakov.unitcast.parser.rules.notation.NotationRule
import net.akazakov.unitcast.parser.rules.numberword.NumberWordRule
import net.akazakov.unitcast.parser.rules.numeralbase.NumeralBaseRule
import net.akazakov.unitcast.parser.rules.over.OverRule
import net.akazakov.unitcast.parser.rules.per.PerRule
import net.akazakov.unitcast.parser.rules.percent.PercentRule
import net.akazakov.unitcast.parser.rules.period.PeriodRule
import net.akazakov.unitcast.parser.rules.rate.RateRule
import net.akazakov.unitcast.parser.rules.relative.RelativeRule
import net.akazakov.unitcast.parser.rules.share.ShareRule
import net.akazakov.unitcast.parser.rules.than.ThanRule
import net.akazakov.unitcast.parser.rules.unitlist.UnitListRule
import net.akazakov.unitcast.parser.rules.whichday.WhichDayRule
import net.akazakov.unitcast.parser.rules.zonedifference.ZoneDifferenceRule

/** Every context rule of the parser, in registration order. The application passes it to the parser. */
public val contextRules: List<ContextRule> =
    listOf(
        PeriodRule,
        ShareRule,
        PercentRule,
        MixedNumberRule,
        NeighbourRule,
        ArticleRule,
        PerRule,
        AtRule,
        ForRule,
        OverRule,
        ConversionRule,
        IntoRule,
        AdjacentTargetRule,
        UnitListRule,
        ByRule,
        ThanRule,
        ChooseRule,
        ModuloRule,
        NumeralBaseRule,
        NumberWordRule,
        DateTimeRule,
        RelativeRule,
        IntervalRule,
        ChangeRule,
        WhichDayRule,
        RateRule,
        NotationRule,
        ZoneDifferenceRule,
    )
