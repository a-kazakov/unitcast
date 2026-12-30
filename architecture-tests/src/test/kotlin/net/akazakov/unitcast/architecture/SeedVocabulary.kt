package net.akazakov.unitcast.architecture

import net.akazakov.unitcast.parser.core.Vocabulary

/**
 * A few everyday words that guard the parser until `:units` and `:language:english` have data.
 * It stays short, so other unit names are not found until then.
 * Do not extend it: delete it when they provide their vocabularies.
 */
internal object SeedVocabulary : Vocabulary {
    override val names: Set<String> =
        setOf(
            "meter", "meters", "metre", "metres", "kilometer", "kilometers", "mile", "miles", "foot", "feet",
            "inch", "inches", "gram", "grams", "kilogram", "kilograms", "pound", "pounds", "ounce", "ounces",
            "ton", "tons", "liter", "liters", "litre", "litres", "gallon", "gallons", "celsius", "fahrenheit",
            "kelvin", "dollar", "dollars", "euro", "euros", "usd", "eur", "currency", "temperature",
            "second", "seconds", "minute", "minutes", "hour", "hours", "day", "days",
        )
    override val symbols: Set<String> = setOf("km", "cm", "mm", "kg", "lb", "oz", "mph", "°C", "°F", "$", "€", "£")
}
