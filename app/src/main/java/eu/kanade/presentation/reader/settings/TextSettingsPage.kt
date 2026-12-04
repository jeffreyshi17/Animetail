package eu.kanade.presentation.reader.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import eu.kanade.domain.entries.manga.model.readerOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsViewModel
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.SettingsChipRow
import tachiyomi.presentation.core.components.SliderItem
import tachiyomi.presentation.core.i18n.stringResource
import java.text.NumberFormat
import tachiyomi.presentation.core.util.collectAsState as collectPreferenceAsState

/**
 * Settings of the text viewer, for novel chapters. Each applies to the open chapter right away.
 */
@Composable
internal fun ColumnScope.TextSettingsPage(viewModel: ReaderSettingsViewModel) {
    val preferences = viewModel.preferences
    val numberFormat = remember { NumberFormat.getPercentInstance() }

    val size by preferences.textSize.collectPreferenceAsState()
    SliderItem(
        value = size,
        valueRange = ReaderPreferences.TEXT_SIZE_MIN..ReaderPreferences.TEXT_SIZE_MAX step 10,
        steps = (ReaderPreferences.TEXT_SIZE_MAX - ReaderPreferences.TEXT_SIZE_MIN) / 10 - 1,
        label = stringResource(TLMR.strings.text_size),
        valueText = numberFormat.format(size / 100.0),
        onChange = preferences.textSize::set,
        pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )

    val font by preferences.textFont.collectPreferenceAsState()
    SettingsChipRow(TLMR.strings.text_font) {
        ReaderPreferences.TextFont.entries.map {
            FilterChip(
                selected = it == font,
                onClick = { preferences.textFont.set(it) },
                label = { Text(stringResource(it.titleRes)) },
            )
        }
    }

    val lineHeight by preferences.textLineHeight.collectPreferenceAsState()
    SliderItem(
        value = lineHeight,
        valueRange = ReaderPreferences.TEXT_LINE_HEIGHT_MIN..ReaderPreferences.TEXT_LINE_HEIGHT_MAX,
        label = stringResource(TLMR.strings.text_line_height),
        valueText = "%.1f".format(lineHeight / 10f),
        onChange = preferences.textLineHeight::set,
        pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )

    val margin by preferences.textMargin.collectPreferenceAsState()
    SliderItem(
        value = margin,
        valueRange = 0..ReaderPreferences.TEXT_MARGIN_MAX step 4,
        steps = ReaderPreferences.TEXT_MARGIN_MAX / 4 - 1,
        label = stringResource(TLMR.strings.text_margin),
        valueText = "$margin",
        onChange = preferences.textMargin::set,
        pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )

    val theme by preferences.textTheme.collectPreferenceAsState()
    SettingsChipRow(TLMR.strings.text_theme) {
        ReaderPreferences.TextTheme.entries.map {
            FilterChip(
                selected = it == theme,
                onClick = { preferences.textTheme.set(it) },
                label = { Text(stringResource(it.titleRes)) },
            )
        }
    }

    val alignment by preferences.textAlignment.collectPreferenceAsState()
    SettingsChipRow(TLMR.strings.text_alignment) {
        ReaderPreferences.TextAlignment.entries.map {
            FilterChip(
                selected = it == alignment,
                onClick = { preferences.textAlignment.set(it) },
                label = { Text(stringResource(it.titleRes)) },
            )
        }
    }

    val manga by viewModel.mangaFlow.collectAsState()
    val orientation = remember(manga) { ReaderOrientation.fromPreference(manga?.readerOrientation?.toInt()) }
    SettingsChipRow(MR.strings.rotation_type) {
        ReaderOrientation.entries.map {
            FilterChip(
                selected = it == orientation,
                onClick = { viewModel.setOrientation(it) },
                label = { Text(stringResource(it.stringRes)) },
            )
        }
    }
}
