package net.akazakov.unitcast.units

/** The lines of `currencies.txt`, whose header explains the format. */
internal class CurrencyFile(text: String) {
    /** The currencies with signs or names, by priority. */
    val lines: List<CurrencyLine>

    /** The codes of all currencies, those of the [lines] first. */
    val codes: List<String>

    /** The codes of the main currencies. */
    val main: List<String> get() = codes.take(MAIN)

    init {
        val (named, others) = contentLines(text).partition { SEPARATOR in it }
        lines = named.map { CurrencyLine(it.split(SEPARATOR)) }
        codes = lines.map { it.code } + others.flatMap { it.split(" ") }
    }

    private companion object {
        const val SEPARATOR = "|"
        const val MAIN = 7
    }
}

/** A currency and everything that means it, except its code. */
internal class CurrencyLine(fields: List<String>) {
    val code: String = fields[0]

    /** Signs and abbreviations, then the names alone, then the names with a country. */
    val forms: List<UnitForm>

    init {
        val names = splitList(fields[2])
        val fullNames = splitList(fields[3]).flatMap { country -> names.map { "$country $it" } }
        forms = splitList(fields[1]).map { UnitForm(onBothSides(it)) } + (names + fullNames).map(::UnitForm)
    }

    private fun onBothSides(mark: String): String = if ('<' in mark) mark else "$$mark"
}
