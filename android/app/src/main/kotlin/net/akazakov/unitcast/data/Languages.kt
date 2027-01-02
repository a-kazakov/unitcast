package net.akazakov.unitcast.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull

/**
 * The languages in which queries are understood. Each one is a code without a region, such as `de`. The language of the
 * interface and the keyboards of the device decide about them once, at the first start, and after that only the user.
 */
class Languages(
    private val userData: UserData,
    /** The language of a BCP 47 tag, or `null` if the app does not know it. */
    private val languageOf: (String) -> String?,
    /** The language of the texts of the app, also if the user has chosen it only for the app. */
    private val shownLanguage: () -> String,
    /** The BCP 47 tags of the enabled keyboards, the current one first. */
    private val keyboardTags: () -> List<String>,
    /** The BCP 47 tags of the system, the preferred one first. */
    private val systemTags: () -> List<String>,
) {
    /** Never empty, the most important one first. The first list waits for the disk, and at first for [setUp]. */
    val active: Flow<List<String>> = userData.languages.filterNotNull()

    /** Stores the first list. If there is a list, nobody asks for the keyboards. */
    fun setUp() = userData.setUpLanguages {
        val typed = known(keyboardTags()).ifEmpty { known(systemTags() + "en") }
        (listOf(shownLanguage()) + typed).distinct()
    }

    fun choose(languages: List<String>) = userData.chooseLanguages(languages)

    private fun known(tags: List<String>) = tags.mapNotNull(languageOf).distinct()
}
