package net.akazakov.unitcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.Locale
import net.akazakov.unitcast.R

/** The language of the interface only has a say if no other one decides. */
@Composable
private fun typographyFor(languages: List<String>, isDark: Boolean): Typography {
    val all = languages + stringResource(R.string.language)
    val system = LocalConfiguration.current.locales
    return remember(all, system, isDark) {
        posterTypography(posterLocales(all, List(system.size()) { Locale(system[it].toLanguageTag()) }), isDark)
    }
}

/**
 * Material 3 Expressive in the colours of the icon and with poster numbers, whatever the wallpaper is. The [languages]
 * of the user, the most important one first, decide about the forms of the letters.
 */
@Composable
fun UnitcastTheme(
    languages: List<String>,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        motionScheme = MotionScheme.expressive(),
        typography = typographyFor(languages, darkTheme),
        content = content,
    )
}
