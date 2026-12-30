package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.data.search.canToggleClassicalAggregateSource
import moe.ouom.neriplayer.data.search.classicalAggregateAvailableSources
import moe.ouom.neriplayer.data.search.classicalSearchModeOptions
import moe.ouom.neriplayer.data.search.decodeClassicalAggregateSources
import moe.ouom.neriplayer.data.search.defaultClassicalAggregateSources
import moe.ouom.neriplayer.data.search.normalizeDefaultSearchMode
import moe.ouom.neriplayer.data.search.resolveClassicalAggregateSources
import moe.ouom.neriplayer.data.search.toggleClassicalAggregateSource
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledModalBottomSheet
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseExploreSearchType
import moe.ouom.neriplayer.ui.viewmodel.tab.classicalNeteaseSearchTypes
import moe.ouom.neriplayer.ui.viewmodel.tab.forClassical

internal const val CLASSICAL_SCOPE_TRIGGER = "classical_scope_trigger"
internal const val CLASSICAL_SCOPE_SHEET = "classical_scope_sheet"
internal const val CLASSICAL_SCOPE_DONE = "classical_scope_done"
internal const val CLASSICAL_SCOPE_LINK = "classical_scope_link"

private val ClassicalSourceTabsShape = MovShapes.TabContainer
private val ClassicalSubTypePillShape = MovShapes.Pill

@Composable
private fun classicalModeLabel(mode: ClassicalDefaultSearchMode): String = stringResource(
    when (mode) {
        ClassicalDefaultSearchMode.AGGREGATE -> R.string.explore_classical_aggregate
        ClassicalDefaultSearchMode.BILIBILI -> R.string.mov_bili
        ClassicalDefaultSearchMode.QQ -> R.string.qq_source
        ClassicalDefaultSearchMode.NETEASE -> R.string.platform_netease_short
        ClassicalDefaultSearchMode.YOUTUBE -> R.string.explore_tab_youtube
    }
)

@Composable
internal fun classicalAggregateSourceLabel(source: ClassicalAggregateSource): String = stringResource(
    when (source) {
        ClassicalAggregateSource.BILIBILI -> R.string.mov_bili
        ClassicalAggregateSource.YOUTUBE -> R.string.explore_tab_youtube
        ClassicalAggregateSource.QQ -> R.string.qq_source
        ClassicalAggregateSource.NETEASE -> R.string.platform_netease_short
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClassicalSearchSourceBar(
    mode: ClassicalDefaultSearchMode,
    neteaseType: NeteaseExploreSearchType,
    youtubeAvailable: Boolean,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get(),
    onSelectMode: (ClassicalDefaultSearchMode) -> Unit,
    onSelectNeteaseType: (NeteaseExploreSearchType) -> Unit,
    onOpenAggregateFilter: () -> Unit,
    qqKind: moe.ouom.neriplayer.core.api.qq.QqKind = moe.ouom.neriplayer.core.api.qq.QqKind.SONG,
    onSelectQqKind: (moe.ouom.neriplayer.core.api.qq.QqKind) -> Unit = {}
) {
    val context = LocalContext.current
    val options = classicalSearchModeOptions(youtubeAvailable, enabledSources)
    val selectedIndex = options.indexOf(mode).coerceAtLeast(0)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AdvancedGlassSurface(
                role = AdvancedGlassRole.ScreenTopTab,
                modifier = Modifier
                    .weight(1f)
                    .clip(ClassicalSourceTabsShape),
                shape = ClassicalSourceTabsShape,
                fallbackColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                PrimaryTabRow(
                    selectedTabIndex = selectedIndex,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    divider = {},
                    modifier = Modifier.fillMaxWidth()
                ) {
                    options.forEachIndexed { index, option ->
                        val selected = index == selectedIndex
                        val label = classicalModeLabel(option)
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                            tooltip = { PlainTooltip { Text(label) } },
                            state = rememberTooltipState()
                        ) {
                            Tab(
                                selected = selected,
                                onClick = {
                                    context.performHapticFeedback()
                                    onSelectMode(option)
                                },
                                selectedContentColor = MaterialTheme.colorScheme.primary,
                                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("classical_source_tab_${option.name}")
                            ) {
                                ClassicalSearchSourceIcon(option, label)
                            }
                        }
                    }
                }
            }
            HapticIconButton(
                onClick = onOpenAggregateFilter,
                modifier = Modifier.testTag(CLASSICAL_SCOPE_TRIGGER)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = stringResource(R.string.explore_classical_aggregate_sources),
                    tint = if (mode == ClassicalDefaultSearchMode.AGGREGATE) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
        if (mode == ClassicalDefaultSearchMode.NETEASE) {
            val activeType = neteaseType.forClassical()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                classicalNeteaseSearchTypes.forEach { option ->
                    val selected = activeType == option
                    Surface(
                        shape = ClassicalSubTypePillShape,
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(ClassicalSubTypePillShape)
                            .selectable(selected = selected, role = Role.Tab) {
                                context.performHapticFeedback()
                                onSelectNeteaseType(option)
                            }
                            .testTag("classical_netease_type_${option.name}")
                    ) {
                        Text(
                            text = neteaseSearchTypeLabel(option),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
        if (mode == ClassicalDefaultSearchMode.QQ) {
            val qqKinds = listOf(
                moe.ouom.neriplayer.core.api.qq.QqKind.SONG to R.string.qq_song,
                moe.ouom.neriplayer.core.api.qq.QqKind.ALBUM to R.string.qq_album,
                moe.ouom.neriplayer.core.api.qq.QqKind.SINGER to R.string.qq_singer,
                moe.ouom.neriplayer.core.api.qq.QqKind.PLAYLIST to R.string.qq_playlist,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                qqKinds.forEach { (option, labelRes) ->
                    val selected = qqKind == option
                    Surface(
                        shape = ClassicalSubTypePillShape,
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(ClassicalSubTypePillShape)
                            .selectable(selected = selected, role = Role.Tab) {
                                context.performHapticFeedback()
                                onSelectQqKind(option)
                            }
                            .testTag("classical_qq_type_${option.name}")
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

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
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get(),
    onDismiss: () -> Unit,
    onApply: (ClassicalDefaultSearchMode, NeteaseExploreSearchType, Set<ClassicalAggregateSource>) -> Unit,
    onOpenLink: () -> Unit,
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth
) {
    val context = LocalContext.current
    val available = classicalAggregateAvailableSources(youtubeAvailable, enabledSources)
    var draftMode by rememberSaveable(mode) { mutableStateOf(mode) }
    var draftType by rememberSaveable(neteaseType) { mutableStateOf(neteaseType.forClassical()) }
    var draftSourceNames by rememberSaveable(preferredSources) {
        mutableStateOf(ArrayList(preferredSources.map { it.name }))
    }
    val shownMode = normalizeDefaultSearchMode(draftMode.name, youtubeAvailable, enabledSources)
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
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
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
                    classicalSearchModeOptions(youtubeAvailable, enabledSources).forEach { option ->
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
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                ScopeSectionTitle(stringResource(R.string.explore_classical_aggregate_sources))
                            }
                            if (selectedSources != available) {
                                HapticTextButton(onClick = {
                                    draftSourceNames = ArrayList(available.map { it.name })
                                }) { Text(stringResource(R.string.mov_select_all_sources)) }
                            }
                        }
                        Text(
                            stringResource(R.string.explore_classical_aggregate_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        ClassicalAggregateSource.entries
                            .filter { it in available }
                            .forEach { source ->
                                val checked = source in selectedSources
                                val canToggle = canToggleClassicalAggregateSource(source, selectedSources, available)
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
                                    Text(
                                        classicalAggregateSourceLabel(source),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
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
                        style = MaterialTheme.typography.bodyLarge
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
private fun ClassicalSearchSourceIcon(mode: ClassicalDefaultSearchMode, label: String) {
    when (mode) {
        ClassicalDefaultSearchMode.AGGREGATE -> Icon(Icons.Outlined.GridView, label)
        ClassicalDefaultSearchMode.BILIBILI -> Icon(
            painterResource(R.drawable.ic_bilibili),
            label,
            Modifier.size(28.dp),
            tint = Color.Unspecified
        )
        ClassicalDefaultSearchMode.QQ -> Icon(
            painterResource(R.drawable.ic_qq_music), label, Modifier.size(24.dp), tint = Color.Unspecified
        )
        ClassicalDefaultSearchMode.NETEASE -> Icon(
            painterResource(R.drawable.ic_netease_cloud_music),
            label,
            Modifier.size(24.dp),
            tint = Color(0xFFDF2637)
        )
        ClassicalDefaultSearchMode.YOUTUBE -> Icon(
            painterResource(R.drawable.ic_youtube),
            label,
            Modifier.size(24.dp),
            tint = Color.Unspecified
        )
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
