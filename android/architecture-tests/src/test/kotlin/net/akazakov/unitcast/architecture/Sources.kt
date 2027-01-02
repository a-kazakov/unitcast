package net.akazakov.unitcast.architecture

import java.io.File

/** What one thing looks like in one place. The [shape] is null if it is like all others. */
internal data class Case(val pattern: String, val thing: String, val shape: String?, val language: String = "-")

internal class Source(val name: String, text: String) {
    /** Without comments and the text of literals. */
    val code: String = text.replace(NOT_CODE) { if (it.value.startsWith("\"")) "\"\"" else " " }
    private val imports =
        IMPORT.findAll(code).associate { match ->
            val (name, alias) = match.destructured
            alias.ifEmpty { name.substringAfterLast('.') } to name
        }

    /** The [name] with its package if it is imported. */
    fun fullName(name: String): String {
        val first = name.substringBefore('.')
        return imports[first]?.plus(name.removePrefix(first)) ?: name
    }

    private companion object {
        val NOT_CODE = Regex("""/\*.*?\*/|//[^\n]*|"(?:\\.|[^"\\\n])*"""", RegexOption.DOT_MATCHES_ALL)
        val IMPORT = Regex("""^import ([\w.]+)(?: as (\w+))?""", RegexOption.MULTILINE)
    }
}

/** A class or an object with its types. */
internal class Declaration(
    val name: String,
    val properties: List<String>,
    val classes: List<String>,
    val interfaces: List<String>,
)

private val DECLARATION = Regex("""\b(?:class|interface|object)\b\s*(\w*)""")
private val CONSTRUCTOR = Regex("""^(?:\s*<[^>{(]*>)?(?:\s+(?:private|internal|protected)\s+constructor)?\s*(?=\()""")
private val PROPERTY = Regex("""\bva[lr]\s+\w+\s*:\s*(\w+)""")
private val SUPERTYPE = Regex("""^\s*([\w.]+)""")

/** The text from the opening bracket at [start] to the one that closes it. */
private fun String.brackets(start: Int): String {
    var depth = 0
    val end =
        (start until length).firstOrNull {
            val isArrow = this[it] == '>' && this[it - 1] == '-'
            if (this[it] in "(<") depth++
            if (this[it] in ")>" && !isArrow) depth--
            depth == 0
        }
    return substring(start, (end ?: lastIndex) + 1)
}

/** A header ends with a bracket, or with a line that does not go on. */
private fun String.isEndOfHeader(at: Int): Boolean =
    this[at] == '{' || (this[at] == '\n' && substring(0, at).trimEnd().lastOrNull() !in listOf(':', ','))

/** The supertypes after a colon at the start of this text, each with what follows its name. */
private fun String.supertypes(): List<String> {
    if (!trimStart().startsWith(":")) return emptyList()
    val types = mutableListOf("")
    var at = indexOf(':') + 1
    while (at < length && !isEndOfHeader(at)) {
        val part = if (this[at] in "(<") brackets(at) else this[at].toString()
        if (part == ",") types += "" else types[types.lastIndex] += part
        at += part.length
    }
    return types
}

private fun List<String>.names(): List<String> = mapNotNull { SUPERTYPE.find(it)?.groupValues?.get(1) }

internal fun Source.declarations(): List<Declaration> =
    DECLARATION.findAll(code).filter { code.getOrNull(it.range.first - 1) !in listOf('.', ':') }.map { match ->
        var rest = code.substring(match.range.last + 1)
        val constructor = CONSTRUCTOR.find(rest)?.let { rest.brackets(it.range.last + 1) }.orEmpty()
        if (constructor.isNotEmpty()) rest = rest.substring(rest.indexOf(constructor) + constructor.length)
        // A class is called, an interface is not.
        val (classes, interfaces) = rest.supertypes().partition { '(' in it.substringBefore(" by ") }
        Declaration(
            name = match.groupValues[1].ifEmpty { "an object in $name" },
            properties = PROPERTY.findAll(constructor).map { it.groupValues[1] }.toList(),
            classes = classes.names(),
            interfaces = interfaces.names(),
        )
    }.toList()

private val PLATFORM = listOf("android.", "androidx.")

/** The packages of the services that the platform has for every app: clipboard, keyboard, focus, menus. */
private val SERVICES =
    listOf(
        "android.content.ClipboardManager",
        "android.view.",
        "androidx.compose.ui.focus.",
        "androidx.compose.ui.hapticfeedback.",
        "androidx.compose.ui.platform.",
    )

private val PROVIDED = Regex("""([\w.]*\w)\s*\.?\s*\bprovides(?:Default|Computed)?\b""")

/**
 * Each class of the app with what it implements, extends or holds of the platform, and each file with the values of the
 * platform that it replaces.
 */
internal fun platformCases(sources: List<Source>): List<Case> = sources.flatMap { source ->
    fun case(pattern: String, thing: String, names: List<String>, packages: List<String>): Case {
        val found = names.filter { name -> packages.any { source.fullName(name).startsWith(it) } }
        return Case(pattern, thing, found.joinToString(" and ").ifEmpty { null })
    }
    val provided = PROVIDED.findAll(source.code).map { it.groupValues[1] }.distinct().toList()
    source.declarations().flatMap { declaration ->
        listOf(
            case("implements", declaration.name, declaration.interfaces, PLATFORM),
            case("extends", declaration.name, declaration.classes, SERVICES),
            case("holds", declaration.name, declaration.properties, SERVICES),
        )
    } + case("provides", source.name, provided, SERVICES)
}

/** The values of `AnswerKind` in the source of the library. */
internal fun answerKinds(library: String): List<String> = library
    .substringAfter("pub enum AnswerKind {")
    .substringBefore("}")
    .split(",")
    .map { it.trim() }
    .filter { it != "" }

/** Each kind of answer, and the files that treat it in their own way. */
internal fun kindCases(sources: List<Source>, kinds: List<String>): List<Case> = kinds.map { kind ->
    val value = Regex("AnswerKind\\." + kind.replace(Regex("(?<=[a-z])(?=[A-Z])"), "_").uppercase() + "\\b")
    val files = sources.filter { value.containsMatchIn(it.code) }.map { it.name }
    Case("names a kind of answer", kind, files.joinToString(" and ").ifEmpty { null })
}

private val COMPOSABLE = Regex("""@Composable\s[^=({]*?\bfun\s+(?:<[^>]*>\s*)?(?:\w+\.)?(\w+)\(""")
private val STRING = Regex("""<string name="(\w+)"""")

/** The composables and texts with the name of a kind of answer that only one place uses. */
internal fun namedCases(sources: List<Source>, strings: String, kinds: List<String>): List<Case> {
    fun String.isOfKind() = kinds.any { replace("_", "").startsWith(it, ignoreCase = true) }

    fun case(name: String, uses: Int) = Case("is for a kind of answer", name, "one use".takeIf { uses <= 1 })
    fun uses(text: String) = sources.sumOf { Regex("\\b$text\\b").findAll(it.code).count() }
    val composables = sources.flatMap { source -> COMPOSABLE.findAll(source.code).map { it.groupValues[1] } }
    val texts = STRING.findAll(strings).map { it.groupValues[1] }
    return composables.distinct().filter { it.isOfKind() }.map { case(it, uses(it) - 1) } +
        texts.filter { it.isOfKind() }.map { case(it, uses("string\\.$it")) }
}

private val LOCALE = Regex("""android:name="([^"]+)"""")

/** The languages whose code in the names of the resources is an old one. */
private val OLD_CODES = mapOf("he" to "iw", "id" to "in")

/** Each language of the app with the files that it needs. All [files] are relative to `android`. */
internal fun languageCases(localesConfig: String, files: Set<String>): List<Case> {
    val languages = LOCALE.findAll(localesConfig).map { it.groupValues[1] }.toList()
    val resources = mapOf("values" to "strings.xml", "raw" to "examples.txt")
    val needed =
        languages.flatMap { language ->
            val suffix = if (language == "en") "" else "-" + (OLD_CODES[language] ?: language)
            val inApp =
                resources.map { (folder, file) ->
                    val path = "app/src/main/res/$folder$suffix/$file"
                    Case("has", "$folder/$file", "missing".takeIf { path !in files }, language)
                }
            val inStore =
                listOf("title", "short_description", "full_description").map { text ->
                    val path = Regex("fastlane/metadata/android/$language(-\\w+)?/$text\\.txt")
                    Case("has", "store/$text.txt", "missing".takeIf { files.none(path::matches) }, language)
                }
            inApp + inStore
        }
    val scripts =
        files.mapNotNull { file ->
            val (folder, language, script) =
                Regex("""app/src/main/res/(\w+)-b\+(\w+)\+(\w+)/.*""").matchEntire(file)?.destructured
                    ?: return@mapNotNull null
            Case("has a second script", "$folder/${file.substringAfterLast('/')}", script, language)
        }
    return needed + scripts
}

/** Everything that the source checks look at in the [repository]. */
internal fun sourceCases(repository: File): List<Case> {
    val android = repository.resolve("android")
    val app = android.resolve("app/src/main")
    val sources = app.walk().filter { it.extension == "kt" }.map { Source(it.name, it.readText()) }.toList()
    val kinds = answerKinds(repository.resolve("core/bindings/src/output.rs").readText())
    val files =
        listOf(app.resolve("res"), android.resolve("fastlane/metadata")).flatMap { root ->
            root.walk().filter { it.isFile }.map { it.relativeTo(android).invariantSeparatorsPath }
        }
    check(sources.size > 10 && kinds.size > 1) { "The sources of the app were not found" }
    return platformCases(sources) +
        kindCases(sources, kinds) +
        namedCases(sources, app.resolve("res/values/strings.xml").readText(), kinds) +
        languageCases(app.resolve("res/xml/locales_config.xml").readText(), files.toSet())
}
