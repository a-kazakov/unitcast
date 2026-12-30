package net.akazakov.unitcast.language

/** The data files of one language, or of `common`, what no language has for itself. */
internal class LanguageFiles(private val folder: String) {
    /** The lines of a file without the comments; none if the language has no such file. */
    fun lines(name: String): List<String> =
        readOrNull("$folder/$name").orEmpty().lines().filter { it.isNotEmpty() && !it.startsWith("#") }

    companion object {
        // An absolute path, so that it survives when R8 renames the class.
        private fun readOrNull(path: String): String? =
            LanguageFiles::class.java.getResource("/net/akazakov/unitcast/language/$path")?.readText()

        fun read(path: String): String = checkNotNull(readOrNull(path)) { "missing $path" }
    }
}

internal fun splitList(text: String): List<String> = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
