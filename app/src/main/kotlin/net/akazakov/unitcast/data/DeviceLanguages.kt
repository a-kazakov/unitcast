package net.akazakov.unitcast.data

import android.content.Context
import android.os.LocaleList
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import androidx.core.app.LocaleManagerCompat
import java.util.Locale

/** The BCP 47 tags of the enabled keyboards, the current one first. */
internal fun keyboardTags(context: Context): List<String> {
    val manager = context.getSystemService(InputMethodManager::class.java)
    val enabled = manager.enabledInputMethodList.flatMap { manager.getEnabledInputMethodSubtypeList(it, true) }
    return tagsOf(listOfNotNull(manager.currentInputMethodSubtype) + enabled)
}

/** The BCP 47 tags of the languages of the system, the preferred one first. */
internal fun systemTags(): List<String> = LocaleList.getDefault().toLanguageTags().split(',')

/** The first locale of the system. The language that the user has chosen for the app does not change it. */
internal fun systemLocale(context: Context): Locale =
    LocaleManagerCompat.getSystemLocales(context)[0] ?: Locale.getDefault()

/** Voice input is not a keyboard. Some keyboards have no tag but only a locale, such as `en_US`. */
@Suppress("DEPRECATION")
internal fun tagsOf(subtypes: List<InputMethodSubtype>): List<String> =
    subtypes.filter { it.mode == "keyboard" }.map { it.languageTag.ifEmpty { it.locale.replace('_', '-') } }
