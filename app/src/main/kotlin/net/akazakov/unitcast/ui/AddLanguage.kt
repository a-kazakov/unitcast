package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R

/** All [languages] that are not active, with a search. A tap on one adds it. */
@Composable
internal fun AddLanguageScreen(
    languages: List<String>,
    onAdd: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val named = remember(languages, locale) { named(languages, locale) }
    val search = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    PageLayout(stringResource(R.string.add_language), onBack, modifier) { end ->
        TextField(
            search,
            Modifier.testTag(Tags.SEARCH).fillMaxWidth().padding(16.dp, 8.dp).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.search_language)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        val found = found(named, search.text.toString(), locale)
        if (found.isEmpty()) {
            Text(
                stringResource(R.string.no_such_language),
                Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = end,
            verticalArrangement = spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(found, key = { _, language -> language.code }) { index, language ->
                SegmentedListItem(
                    { onAdd(language.code) },
                    ListItemDefaults.segmentedShapes(index, found.size),
                    Modifier.testTag(Tags.LANGUAGE),
                    supportingContent = language.name.takeIf { it != language.ownName }?.let { { Text(it) } },
                    colors = rowColors(),
                ) {
                    Text(language.ownName)
                }
            }
        }
    }
}
