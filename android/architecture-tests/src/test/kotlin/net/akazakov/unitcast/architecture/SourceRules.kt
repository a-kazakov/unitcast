package net.akazakov.unitcast.architecture

import java.io.File

/** Places where code decides on a literal that has a letter in it; escapes such as `\n` do not count. */
private val wordBranch: Regex = run {
    val text = """(?:"(?:\\.|[^"\\\n])*?\p{L}(?:\\.|[^"\\\n])*"|'\p{L}')"""
    val comparison = "(?:equals|contentEquals|compareTo|startsWith|endsWith|contains)"
    listOf(
        """[=!]==?\s*$text""",
        """$text\s*(?:[=!]=|->)""",
        """\.$comparison\s*\(\s*$text""",
        """$text\s*\.$comparison\s*\(""",
        // A collection of words in the core only exists to be compared with.
        """\b\w*(?:[sS]et|[lL]ist|[mM]ap|[aA]rray)Of\s*(?:<[^()]*>)?\s*\([^)]*?$text""",
    ).joinToString("|").toRegex()
}

/** Places where [source] branches on a concrete word. */
internal fun wordBranchesIn(source: String): List<String> = wordBranch.findAll(source).map { it.value }.toList()

/** Files in the source sets below [directory], tests and resources included. */
internal fun sources(directory: File): List<File> = directory.filesBelow("/src/")

/** Files in the production source sets below [directory]. */
internal fun mainSources(directory: File): List<File> = directory.filesBelow("/src/main/")

private fun File.filesBelow(folder: String): List<File> =
    walkTopDown().filter { it.isFile && folder in "/${it.pathBelow(this)}" }.toList()

private fun File.pathBelow(directory: File): String = relativeTo(directory).invariantSeparatorsPath

/** What [find] reports for each of the [files], by path below [directory]; clean files are left out. */
internal fun violationsIn(
    directory: File,
    files: List<File>,
    find: (path: String, content: String) -> List<String>,
): Map<String, List<String>> = files
    .associate { file -> file.pathBelow(directory).let { it to find(it, file.readText()) } }
    .filterValues { it.isNotEmpty() }
