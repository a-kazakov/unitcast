package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.ui.theme.inPosterFont

private const val REPOSITORY = "https://github.com/a-kazakov/unitcast"

/** A row that opens the page at [address]. */
private class Link(@StringRes val name: Int, val address: String, @StringRes val details: Int? = null)

private val ownPages = listOf(
    Link(R.string.source_code, REPOSITORY, R.string.source_code_licence),
    Link(R.string.privacy_policy, "$REPOSITORY/blob/main/PRIVACY.md"),
    Link(R.string.licences, "$REPOSITORY/blob/main/NOTICE"),
)

private val credits = listOf(
    Link(R.string.places, "https://www.geonames.org", R.string.places_credit),
    Link(R.string.names_of_units, "https://cldr.unicode.org", R.string.names_of_units_credit),
    Link(R.string.exchange_rates, "https://github.com/fawazahmed0/exchange-api", R.string.exchange_rates_credit),
    Link(R.string.font_name, "https://github.com/lettersoup/Sofia-Sans", R.string.font_credit),
    Link(R.string.libraries, "https://developer.android.com/jetpack/androidx", R.string.libraries_credit),
)

/** Where the app and its data come from. */
@Composable
internal fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    PageLayout(stringResource(R.string.about), onBack, modifier.testTag(Tags.ABOUT_SCREEN)) { end ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(end)) {
            Text(
                stringResource(R.string.app_name).inPosterFont(),
                Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                style = MaterialTheme.typography.headlineLarge,
            )
            Links(ownPages)
            Text(
                stringResource(R.string.data_and_libraries).inPosterFont(),
                Modifier.padding(start = 4.dp, top = 24.dp, end = 4.dp, bottom = 12.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            Links(credits)
        }
    }
}

/** Opens the page at the [address]. Without a browser, nothing happens. */
private fun UriHandler.open(address: String) {
    try {
        openUri(address)
    } catch (_: IllegalArgumentException) {
        // The device has no app for it.
    }
}

@Composable
private fun Links(links: List<Link>, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    Column(modifier, spacedBy(ListItemDefaults.SegmentedGap)) {
        links.forEachIndexed { index, link ->
            SegmentedListItem(
                { browser.open(link.address) },
                ListItemDefaults.segmentedShapes(index, links.size),
                trailingContent = { Icon(painterResource(R.drawable.ic_open), contentDescription = null) },
                supportingContent = link.details?.let { { Text(stringResource(it)) } },
                colors = rowColors(),
            ) {
                Text(stringResource(link.name))
            }
        }
    }
}
