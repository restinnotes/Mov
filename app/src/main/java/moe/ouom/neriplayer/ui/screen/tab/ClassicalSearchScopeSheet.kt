package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.data.search.canToggleClassicalAggregateSource
import moe.ouom.neriplayer.data.search.classicalAggregateAvailableSources
import moe.ouom.neriplayer.data.search.classicalSearchModeOptions
import moe.ouom.neriplayer.data.search.decodeClassicalAggregateSources
import moe.ouom.neriplayer.data.search.normalizeDefaultSearchMode
import moe.ouom.neriplayer.data.search.resolveClassicalAggregateSources
import moe.ouom.neriplayer.data.search.toggleClassicalAggregateSource
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledModalBottomSheet
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseExploreSearchType
import moe.ouom.neriplayer.ui.viewmodel.tab.classicalNeteaseSearchTypes
import moe.ouom.neriplayer.ui.viewmodel.tab.forClassical

internal const val CLASSICAL_SCOPE_TRIGGER = "classical_scope_trigger"
internal const val CLASSICAL_SCOPE_SHEET = "classical_scope_sheet"
internal const val CLASSICAL_SCOPE_DONE = "classical_scope_done"
internal const val CLASSICAL_SCOPE_LINK = "classical_scope_link"

@Composable
private fun classicalModeLabel(mode: ClassicalDefaultSearchMode): String = stringResource(
    when (mode) {
        ClassicalDefaultSearchMode.AGGREGATE -> R.string.explore_classical_aggregate
        ClassicalDefaultSearchMode.BILIBILI -> R.string.platform_bilibili
        ClassicalDefaultSearchMode.NETEASE -> R.string.platform_netease_short
        ClassicalDefaultSearchMode.YOUTUBE -> R.string.explore_tab_youtube
    }
)

@Composable
internal fun classicalAggregateSourceLabel(source: ClassicalAggregateSource): String = stringResource(
    when (source) {
        ClassicalAggregateSource.BILIBILI -> R.string.platform_bilibili
        ClassicalAggregateSource.YOUTUBE -> R.string.explore_tab_youtube
        ClassicalAggregateSource.NETEASE -> R.string.platform_netease_short
    }
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ClassicalSearchScopeLine(
    mode: ClassicalDefaultSearchMode,
    neteaseType: NeteaseExploreSearchType,
    aggregateSourceCount: Int,
    hasQuery: Boolean,
    linkMode: Boolean,
    onClick: () -> Unit
) {
    val sectionTitle = when {
        linkMode -> stringResource(R.string.explore_tag_link_recognition)
        hasQuery -> stringResource(R.string.explore_classical_results)
        else -> stringResource(R.string.explore_classical_scope)
    }
    val scopeLabel = when {
        linkMode -> stringResource(R.string.explore_classical_back_to_search)
        mode == ClassicalDefaultSearchMode.NETEASE -> stringResource(
            R.string.explore_classical_scope_pair, classicalModeLabel(mode),
            neteaseSearchTypeLabel(neteaseType.forClassical())
        )
        mode == ClassicalDefaultSearchMode.AGGREGATE -> stringResource(
            R.string.explore_classical_scope_pair, classicalModeLabel(mode),
            pluralStringResource(R.plurals.explore_classical_source_count, aggregateSourceCount, aggregateSourceCount)
        )
        else -> classicalModeLabel(mode)
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = sectionTitle,
            modifier = Modifier
                .semantics { heading() }
                .padding(vertical = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        HapticTextButton(
            onClick = onClick,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(CLASSICAL_SCOPE_TRIGGER),
            contentPadding = PaddingValues(start = 8.dp)
        ) {
            Text(scopeLabel, modifier = Modifier.weight(1f, fill = false))
            if (!linkMode) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
internal fun ClassicalSearchScopeSheet(
    mode: ClassicalDefaultSearchMode,
    neteaseType: NeteaseExploreSearchType,
    preferredSources: Set<ClassicalAggregateSource>,
    youtubeAvailable: Boolean,
    neteaseAvailable: Boolean,
    onDismiss: () -> Unit,
    onApply: (ClassicalDefaultSearchMode, NeteaseExploreSearchType, Set<ClassicalAggregateSource>) -> Unit,
    onOpenLink: () -> Unit,
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth
) {
    val context = LocalContext.current
    val available = classicalAggregateAvailableSources(youtubeAvailable, neteaseAvailable)
    var draftMode by rememberSaveable(mode) { mutableStateOf(mode) }
    var draftType by rememberSaveable(neteaseType) { mutableStateOf(neteaseType.forClassical()) }
    var draftSourceNames by rememberSaveable(preferredSources) {
        mutableStateOf(ArrayList(preferredSources.map { it.name }))
    }
    val shownMode = normalizeDefaultSearchMode(draftMode.name, youtubeAvailable)
    val draftSources = decodeClassicalAggregateSources(draftSourceNames.toSet())
    val selectedSources = resolveClassicalAggregateSources(draftSources, available)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val title = stringResource(R.string.explore_classical_scope)
    DensityScaledModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.fillMaxWidth().testTag(CLASSICAL_SCOPE_SHEET).semantics { paneTitle = title }) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif)
                )
                HapticTextButton(
                    onClick = { onApply(shownMode, draftType, draftSources) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(CLASSICAL_SCOPE_DONE)
                ) {
                    Text(stringResource(R.string.action_done))
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp)
            ) {
                ScopeSectionTitle(stringResource(R.string.explore_classical_sources))
                Column(Modifier.selectableGroup()) {
                    classicalSearchModeOptions(youtubeAvailable).forEach { option ->
                        val selected = shownMode == option
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("classical_scope_mode_${option.name}")
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    context.performHapticFeedback()
                                    draftMode = option
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = classicalModeLabel(option),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                            )
                            if (selected) {
                                Icon(
                                    Icons.Default.Check, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }

                when (shownMode) {
                    ClassicalDefaultSearchMode.AGGREGATE -> {
                        ScopeSectionTitle(stringResource(R.string.explore_classical_aggregate_sources))
                        Text(
                            stringResource(R.string.explore_classical_aggregate_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        ClassicalAggregateSource.entries
                            .filter { it != ClassicalAggregateSource.YOUTUBE || youtubeAvailable }
                            .forEach { source ->
                                val checked = source in selectedSources
                                val canToggle = canToggleClassicalAggregateSource(source, selectedSources, available)
                                val gated = source !in available
                                val hint = when {
                                    gated -> stringResource(R.string.explore_classical_netease_login)
                                    source == ClassicalAggregateSource.NETEASE ->
                                        stringResource(R.string.explore_search_type_song)
                                    else -> null
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("classical_scope_source_${source.name}")
                                        .toggleable(value = checked, enabled = canToggle, role = Role.Checkbox) {
                                            context.performHapticFeedback()
                                            val next = toggleClassicalAggregateSource(draftSources, available, source)
                                            draftSourceNames = ArrayList(next.map { it.name })
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            classicalAggregateSourceLabel(source),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = if (gated) MaterialTheme.colorScheme.onSurfaceVariant
                                                else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (hint != null) {
                                            Text(
                                                hint,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    // Row owns the checkbox role and hit target, not the visual mark.
                                    Checkbox(checked = checked, onCheckedChange = null, enabled = canToggle)
                                }
                            }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    ClassicalDefaultSearchMode.NETEASE -> {
                        ScopeSectionTitle(stringResource(R.string.explore_classical_netease_type))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            classicalNeteaseSearchTypes.forEach { option ->
                                val selected = draftType == option
                                Column(
                                    modifier = Modifier.widthIn(min = 48.dp)
                                        .heightIn(min = 48.dp)
                                        .testTag("classical_scope_type_${option.name}")
                                        .selectable(selected = selected, role = Role.RadioButton) {
                                            context.performHapticFeedback()
                                            draftType = option
                                        }
                                        .padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = neteaseSearchTypeLabel(option),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    if (selected) {
                                        HorizontalDivider(
                                            modifier = Modifier.width(23.dp),
                                            thickness = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Spacer(Modifier.height(2.dp))
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    else -> Unit
                }

                Row(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag(CLASSICAL_SCOPE_LINK)
                        .clickable(role = Role.Button) {
                            context.performHapticFeedback()
                            onOpenLink()
                        }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(19.dp))
                    Text(
                        stringResource(R.string.explore_classical_open_link),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ScopeSectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() }.padding(top = 12.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium
    )
}
