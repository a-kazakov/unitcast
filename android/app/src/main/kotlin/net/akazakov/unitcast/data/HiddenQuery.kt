package net.akazakov.unitcast.data

private const val MARK = "[query]"

/** What `stackTraceToString` writes before a message: the name of the class. */
private val BeforeMessage = Regex("""^(?:\s*(?:Caused by|Suppressed): )?[^\s:]+(?:: |$)""")
private val Cause = Regex("""^\s*(?:Caused by|Suppressed): .*""")
private val Frame = Regex("""^\s+(?:at |\.\.\. \d).*""")

internal const val ABORT_MESSAGE_START = "Abort message: "
private val AbortMessage = Regex("^$ABORT_MESSAGE_START")

/** Leaves out every message that has the [query] in it. The stacks have nothing from the user. */
internal class HiddenQuery(query: String) {
    private val query = query.trim().inOneLine()

    /** The [text] has the thread in its first line, and then the stack trace with its messages of one or more lines. */
    fun inException(text: String): String {
        val parts = mutableListOf<String>()
        for (line in text.lines()) {
            val isMessageStart = parts.size == 1 || Cause.matches(line)
            if (parts.isEmpty() || isMessageStart || Frame.matches(line)) {
                parts += line
            } else {
                parts[parts.lastIndex] += "\n$line"
            }
        }
        val rest = parts.drop(1).map { if (Frame.matches(it)) it else inMessage(it, BeforeMessage) }
        return (parts.take(1) + rest).joinToString("\n")
    }

    /** In the [text] about a native crash, only one line has a message. */
    fun inTrace(text: String): String =
        text.lines().joinToString("\n") { if (AbortMessage.containsMatchIn(it)) inMessage(it, AbortMessage) else it }

    private fun inMessage(text: String, before: Regex): String {
        val start = before.find(text)?.value.orEmpty()
        return if (query in text.removePrefix(start).inOneLine()) start + MARK else text
    }
}

/** A message may be written in one line although the query has several. */
internal fun String.inOneLine() = lines().joinToString(" ")
