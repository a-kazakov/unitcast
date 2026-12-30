package net.akazakov.unitcast.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * The languages in which queries are understood. Each one is a code without a region, such as `de`. They follow the
 * keyboards of the device until the user changes them.
 */
class Languages(
    private val userData: UserData,
    /** Asks for the keyboards, which another process knows. */
    private val scope: CoroutineScope,
    /** The language of a BCP 47 tag, or `null` if the app does not know it. */
    private val languageOf: (String) -> String?,
    /** The BCP 47 tags of the keyboards, the current one first. */
    private val keyboardTags: () -> List<String>,
    /** The BCP 47 tags of the system, the preferred one first. */
    private val systemTags: () -> List<String>,
) {
    private val ofDevice = MutableStateFlow<List<String>?>(null)

    /** Never empty, the most important one first. The first list waits for the disk and for [followDevice]. */
    val active: Flow<List<String>> =
        combine(userData.languages, ofDevice.filterNotNull()) { own, device -> own ?: device }.distinctUntilChanged()

    /** Looks at the keyboards again. */
    fun followDevice() {
        scope.launch { ofDevice.value = known(keyboardTags()).ifEmpty { known(systemTags() + "en") } }
    }

    /** From now on, the [languages] are those that the user has chosen. */
    fun choose(languages: List<String>) = userData.chooseLanguages(languages)

    private fun known(tags: List<String>) = tags.mapNotNull(languageOf).distinct()
}
