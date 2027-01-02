package net.akazakov.unitcast.data

private const val MARK = "[query]"

/** What `stackTraceToString` writes before a message: the name of the class. */
private val BeforeMessage = Regex("""^(?:\s*(?:Caused by|Suppressed): )?[^\s:]+(?:: |$)""")
private val Cause = Regex("""^\s*(?:Caused by|Suppressed): .*""")
private val Frame = Regex("""^\s+(?:at |\.\.\. \d).*""")

internal const val ABORT_MESSAGE_START = "Abort message: "

/** Leaves every line of a message out that has the [query] in it. The stacks have nothing from the user. */
internal class HiddenQuery(query: String) {
    private val query = query.trim()

    /** The [text] has the thread in its first line, and then the stack trace with its messages of one or more lines. */
    fun inException(text: String): String = text.lines().mapIndexed { index, line ->
        when {
            index == 0 || Frame.matches(line) -> line
            index == 1 || Cause.matches(line) -> inMessage(line, BeforeMessage.find(line)?.value.orEmpty())
            else -> inMessage(line)
        }
    }.joinToString("\n")

    /** In the [text] about a native crash, only one line has a message. */
    fun inTrace(text: String): String = text.lines().joinToString("\n") { line ->
        if (line.startsWith(ABORT_MESSAGE_START)) inMessage(line, ABORT_MESSAGE_START) else line
    }

    private fun inMessage(line: String, start: String = ""): String =
        if (query in line.removePrefix(start)) start + MARK else line
}
