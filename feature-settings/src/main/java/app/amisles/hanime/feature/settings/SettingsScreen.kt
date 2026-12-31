package app.amisles.hanime.feature.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Layers
import app.amisles.hanime.domain.preferences.ThemeMode
import app.amisles.hanime.core.ui.util.AppSnackbar
import app.amisles.hanime.core.ui.components.ScreenHeader
import app.amisles.hanime.core.ui.theme.LocalAppPreferences
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.domain.repository.SettingsRepository
import app.amisles.hanime.core.ui.components.SettingsGroupCard
import app.amisles.hanime.core.ui.components.SettingsGroupDivider
import app.amisles.hanime.core.ui.components.SettingsSectionHeader
import app.amisles.hanime.core.ui.components.SettingsSwitchRow
import app.amisles.hanime.core.ui.components.SettingsNavRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

data class LanguageOption(val code: String, val label: String)

private const val CUSTOM_DOH = "__custom__"

private enum class SettingsSection(
    val icon: ImageVector,
    val titleRes: Int,
    val subtitleRes: Int
) {
    APPEARANCE(
        Icons.Outlined.Palette,
        R.string.settings_section_appearance,
        R.string.settings_section_appearance_summary
    ),
    PLAYBACK(
        Icons.Outlined.Speed,
        R.string.settings_section_playback,
        R.string.settings_section_playback_summary
    ),
    PRIVACY(
        Icons.Outlined.Lock,
        R.string.settings_section_privacy,
        R.string.settings_section_privacy_summary
    ),
    DOWNLOAD(
        Icons.Outlined.Download,
        R.string.settings_section_download,
        R.string.settings_section_download_summary
    ),
    NOTIFICATIONS(
        Icons.Outlined.NotificationsActive,
        R.string.settings_section_notifications,
        R.string.settings_section_notifications_summary
    ),
    NETWORK(
        Icons.Outlined.Dns,
        R.string.settings_section_network,
        R.string.settings_section_network_summary
    )
}

/** 语言选项：(语言代码, 展示文案资源 id)；返回资源 id 而非已解析字符串，便于在 Composable 内解析。 */
private fun languageOptionRes(): List<Pair<String, Int>> = listOf(
    SettingsRepository.LANGUAGE_ZH_CN to R.string.settings_language_zh_cn,
    SettingsRepository.LANGUAGE_ZH_TW to R.string.settings_language_zh_tw,
    SettingsRepository.LANGUAGE_EN to R.string.settings_language_en,
    SettingsRepository.LANGUAGE_JA to R.string.settings_language_ja
)

private fun speedLabel(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}×" else "${speed}×"

@Composable
private fun <T> SettingsDropdownRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    selectedLabel: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onSelect: (T) -> Unit
) {
    var boxWidthPx by remember { mutableIntStateOf(0) }
    var menuWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(modifier = Modifier.onSizeChanged { boxWidthPx = it.width }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onExpandedChange(!expanded) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = title,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = selectedLabel,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(if (expanded) 0f else -90f)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier
                .onSizeChanged { menuWidthPx = it.width }
                .background(MaterialTheme.colorScheme.surface),
            offset = DpOffset(
                x = with(density) {
                    (boxWidthPx - menuWidthPx).coerceAtLeast(0).toDp()
                },
                y = 0.dp
            )
        ) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            color = if (value == selectedValue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (value == selectedValue) FontWeight.Medium else FontWeight.Normal
                        )
                    },
                    onClick = {
                        onSelect(value)
                        onExpandedChange(false)
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionIndex(
    activeSection: SettingsSection,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 15.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsSection.entries.forEachIndexed { index, section ->
            val selected = section == activeSection
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    )
                    .clickable { onSelect(index) }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = section.icon,
                    contentDescription = null,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(section.titleRes),
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionBlock(
    section: SettingsSection,
    content: @Composable () -> Unit
) {
    Column {
        SettingsSectionHeader(
            icon = section.icon,
            title = stringResource(section.titleRes),
            subtitle = stringResource(section.subtitleRes)
        )
        content()
        Spacer(modifier = Modifier.height(18.dp))
    }
}

@Composable
fun SettingsScreen(
    onBackClick: () -> Unit = {},
    onNavigate: (String) -> Unit = {},
    openBaseUrlEditor: Boolean = false,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val appPrefs = LocalAppPreferences.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val blockedAuthors by appPrefs.blockedAuthorsFlow.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsUiEvent.Toast -> {
                    val msg = if (event.arg != null) {
                        context.getString(event.messageResId, event.arg)
                    } else {
                        context.getString(event.messageResId)
                    }
                    AppSnackbar.show(msg)
                }
            }
        }
    }

    var showClearCacheDialog by remember { mutableStateOf(false) }
    var appLanguageMenuExpanded by remember { mutableStateOf(false) }
    var downloadConcurrentMenuExpanded by remember { mutableStateOf(false) }
    var downloadRateLimitMenuExpanded by remember { mutableStateOf(false) }
    var themeModeMenuExpanded by remember { mutableStateOf(false) }
    var showBaseUrlDialog by remember { mutableStateOf(false) }
    var showAppLockDialog by remember { mutableStateOf(false) }
    var baseUrlInput by remember { mutableStateOf(uiState.baseUrl) }
    var dohMenuExpanded by remember { mutableStateOf(false) }
    var showDohDialog by remember { mutableStateOf(false) }
    var dohInput by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val activeSection by remember {
        derivedStateOf {
            val lastIndex = SettingsSection.entries.lastIndex
            val index = when {
                listState.layoutInfo.totalItemsCount == 0 -> 0
                !listState.canScrollForward -> lastIndex
                else -> listState.firstVisibleItemIndex.coerceIn(0, lastIndex)
            }
            SettingsSection.entries[index]
        }
    }
    LaunchedEffect(openBaseUrlEditor) {
        if (!openBaseUrlEditor) return@LaunchedEffect
        baseUrlInput = uiState.baseUrl
        listState.scrollToItem(SettingsSection.NETWORK.ordinal)
        showBaseUrlDialog = true
    }

    var showStoragePathDialog by remember { mutableStateOf(false) }
    var longPressMenuExpanded by remember { mutableStateOf(false) }
    var detailCacheLimitMenuExpanded by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setSubscriptionReminder(granted)
        if (!granted) {
            AppSnackbar.show(
                context.getString(app.amisles.hanime.core.ui.R.string.settings_subscription_needs_permission)
            )
        }
    }

    val languageOptions = languageOptionRes()
        .map { LanguageOption(it.first, stringResource(it.second)) }
    val concurrentCountSuffix = stringResource(R.string.settings_concurrent_count_suffix)
    val rateLimitSuffix = stringResource(R.string.settings_download_rate_limit_suffix)
    val themeModeOptions = listOf(
        ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
        ThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
        ThemeMode.DARK to stringResource(R.string.settings_theme_dark)
    )
    val longPressSpeedOptions = listOf(1.5f, 2f, 2.5f, 3f).map { it to speedLabel(it) }
    val cacheLimitOptions = listOf(100, 200, 500, 1000, 2000).map {
        it to stringResource(R.string.settings_video_detail_cache_limit_value, it)
    }
    val dohOptions = listOf(
        "" to stringResource(R.string.settings_doh_system),
        "https://dns.alidns.com/dns-query" to stringResource(R.string.settings_doh_alidns),
        "https://doh.pub/dns-query" to stringResource(R.string.settings_doh_dnspod),
        "https://cloudflare-dns.com/dns-query" to stringResource(R.string.settings_doh_cloudflare),
        "https://dns.google/dns-query" to stringResource(R.string.settings_doh_google),
        CUSTOM_DOH to stringResource(R.string.settings_doh_custom)
    )
    val dohSelectedValue = if (uiState.dohUrl in dohOptions.map { it.first }) {
        uiState.dohUrl
    } else {
        CUSTOM_DOH
    }
    val dohSelectedLabel = dohOptions.firstOrNull { it.first == uiState.dohUrl }?.second ?: uiState.dohUrl

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        ScreenHeader(
            title = stringResource(R.string.profile_settings),
            onBackClick = onBackClick
        )

        SettingsSectionIndex(
            activeSection = activeSection,
            onSelect = { index ->
                scope.launch { listState.animateScrollToItem(index) }
            }
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
        ) {
            item(key = SettingsSection.APPEARANCE.name) {
                SettingsSectionBlock(SettingsSection.APPEARANCE) {
                    SettingsGroupCard {
                        SettingsDropdownRow(
                            icon = Icons.Outlined.Language,
                            title = stringResource(R.string.settings_app_language),
                            selectedLabel = languageOptions.find { it.code == uiState.appLanguage }?.label
                                ?: stringResource(R.string.settings_language_zh_cn),
                            expanded = appLanguageMenuExpanded,
                            onExpandedChange = { appLanguageMenuExpanded = it },
                            options = languageOptions.map { it.code to it.label },
                            selectedValue = uiState.appLanguage,
                            onSelect = { code -> viewModel.setAppLanguage(code) }
                        )
                        SettingsGroupDivider()
                        SettingsDropdownRow(
                            icon = Icons.Outlined.Palette,
                            title = stringResource(R.string.settings_theme_mode),
                            selectedLabel = themeModeOptions.find { it.first == uiState.themeMode }?.second
                                ?: stringResource(R.string.settings_theme_system),
                            expanded = themeModeMenuExpanded,
                            onExpandedChange = { themeModeMenuExpanded = it },
                            options = themeModeOptions,
                            selectedValue = uiState.themeMode,
                            onSelect = { mode -> viewModel.setThemeMode(mode) }
                        )
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            SettingsGroupDivider()
                            SettingsSwitchRow(
                                icon = Icons.Outlined.Wallpaper,
                                title = stringResource(R.string.settings_dynamic_color),
                                subtitle = stringResource(R.string.settings_dynamic_color_summary),
                                checked = uiState.dynamicColor,
                                onCheckedChange = { viewModel.setDynamicColor(it) }
                            )
                        }
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.Tune,
                            title = stringResource(R.string.settings_customize_ui),
                            subtitle = stringResource(R.string.settings_customize_ui_summary),
                            onClick = { onNavigate("customize") }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.Apps,
                            title = stringResource(R.string.settings_launcher_icon),
                            subtitle = stringResource(R.string.settings_launcher_icon_summary),
                            onClick = { onNavigate("launcherIcon") }
                        )
                    }
                }
            }

            item(key = SettingsSection.PLAYBACK.name) {
                SettingsSectionBlock(SettingsSection.PLAYBACK) {
                    SettingsGroupCard {
                        SettingsDropdownRow(
                            icon = Icons.Outlined.Speed,
                            title = stringResource(R.string.settings_long_press_speed),
                            selectedLabel = speedLabel(uiState.longPressBoostSpeed),
                            expanded = longPressMenuExpanded,
                            onExpandedChange = { longPressMenuExpanded = it },
                            options = longPressSpeedOptions,
                            selectedValue = uiState.longPressBoostSpeed,
                            onSelect = { speed -> viewModel.setLongPressBoostSpeed(speed) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.TouchApp,
                            title = stringResource(R.string.settings_double_tap_seek),
                            subtitle = stringResource(R.string.settings_double_tap_seek_summary),
                            checked = uiState.doubleTapSeek,
                            onCheckedChange = { enabled -> viewModel.setDoubleTapSeek(enabled) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.HighQuality,
                            title = stringResource(R.string.settings_auto_quality),
                            subtitle = stringResource(R.string.settings_auto_quality_summary),
                            checked = uiState.autoQuality,
                            onCheckedChange = { enabled -> viewModel.setAutoQuality(enabled) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.ScreenRotation,
                            title = stringResource(R.string.settings_auto_rotate_fullscreen),
                            subtitle = stringResource(R.string.settings_auto_rotate_fullscreen_summary),
                            checked = uiState.autoRotateFullscreen,
                            onCheckedChange = { enabled -> viewModel.setAutoRotateFullscreen(enabled) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.SkipNext,
                            title = stringResource(R.string.settings_auto_play_related),
                            subtitle = stringResource(R.string.settings_auto_play_related_summary),
                            checked = uiState.autoPlayRelated,
                            onCheckedChange = { enabled -> viewModel.setAutoPlayRelated(enabled) }
                        )
                        SettingsGroupDivider()
                        SettingsDropdownRow(
                            icon = Icons.Outlined.Storage,
                            title = stringResource(R.string.settings_video_detail_cache_limit),
                            selectedLabel = stringResource(
                                R.string.settings_video_detail_cache_limit_value,
                                uiState.videoDetailCacheLimit
                            ),
                            expanded = detailCacheLimitMenuExpanded,
                            onExpandedChange = { detailCacheLimitMenuExpanded = it },
                            options = cacheLimitOptions,
                            selectedValue = uiState.videoDetailCacheLimit,
                            onSelect = { viewModel.setVideoDetailCacheLimit(it) }
                        )
                    }
                }
            }

            item(key = SettingsSection.PRIVACY.name) {
                SettingsSectionBlock(SettingsSection.PRIVACY) {
                    SettingsGroupCard {
                        SettingsSwitchRow(
                            icon = Icons.Outlined.VisibilityOff,
                            title = stringResource(R.string.settings_privacy_mode),
                            subtitle = stringResource(R.string.settings_privacy_mode_summary),
                            checked = uiState.privacyMode,
                            onCheckedChange = { enabled -> viewModel.setPrivacyMode(enabled) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Lock,
                            title = stringResource(R.string.settings_app_lock),
                            subtitle = stringResource(R.string.settings_app_lock_summary),
                            checked = uiState.appLockEnabled,
                            onCheckedChange = { showAppLockDialog = true }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.Block,
                            title = stringResource(R.string.settings_blocked_authors),
                            subtitle = if (blockedAuthors.isEmpty()) {
                                stringResource(R.string.settings_blocked_authors_none)
                            } else {
                                stringResource(
                                    R.string.settings_blocked_authors_summary,
                                    blockedAuthors.size
                                )
                            },
                            onClick = { onNavigate("blockedAuthors") }
                        )
                    }
                }
            }

            item(key = SettingsSection.DOWNLOAD.name) {
                SettingsSectionBlock(SettingsSection.DOWNLOAD) {
                    SettingsGroupCard {
                        SettingsDropdownRow(
                            icon = Icons.Default.Layers,
                            title = stringResource(R.string.settings_max_concurrent),
                            selectedLabel = "${uiState.maxDownloadConcurrent}$concurrentCountSuffix",
                            expanded = downloadConcurrentMenuExpanded,
                            onExpandedChange = { downloadConcurrentMenuExpanded = it },
                            options = (1..5).map { it to "$it$concurrentCountSuffix" },
                            selectedValue = uiState.maxDownloadConcurrent,
                            onSelect = { count ->
                                viewModel.setMaxDownloadConcurrent(count)
                                AppSnackbar.show(context.getString(R.string.settings_concurrent_set_toast, count))
                            }
                        )
                        SettingsGroupDivider()
                        SettingsDropdownRow(
                            icon = Icons.Outlined.Speed,
                            title = stringResource(R.string.settings_download_rate_limit),
                            selectedLabel = if (uiState.downloadRateLimit == 0) {
                                stringResource(R.string.settings_download_rate_limit_unlimited)
                            } else {
                                "${uiState.downloadRateLimit}$rateLimitSuffix"
                            },
                            expanded = downloadRateLimitMenuExpanded,
                            onExpandedChange = { downloadRateLimitMenuExpanded = it },
                            options = listOf(0, 1, 2, 5, 10, 20).map {
                                it to if (it == 0) {
                                    stringResource(R.string.settings_download_rate_limit_unlimited)
                                } else {
                                    "$it$rateLimitSuffix"
                                }
                            },
                            selectedValue = uiState.downloadRateLimit,
                            onSelect = { viewModel.setDownloadRateLimit(it) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Wifi,
                            title = stringResource(R.string.settings_download_wifi_only),
                            subtitle = stringResource(R.string.settings_download_wifi_only_summary),
                            checked = uiState.downloadWifiOnly,
                            onCheckedChange = { viewModel.setDownloadWifiOnly(it) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.BatteryChargingFull,
                            title = stringResource(R.string.settings_download_charging_only),
                            subtitle = stringResource(R.string.settings_download_charging_only_summary),
                            checked = uiState.downloadChargingOnly,
                            onCheckedChange = { viewModel.setDownloadChargingOnly(it) }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Nightlight,
                            title = stringResource(R.string.settings_download_night_only),
                            subtitle = stringResource(R.string.settings_download_night_only_summary),
                            checked = uiState.downloadNightOnly,
                            onCheckedChange = { viewModel.setDownloadNightOnly(it) }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.Folder,
                            title = stringResource(R.string.settings_download_storage),
                            subtitle = if (uiState.downloadStoragePath.isBlank()) {
                                stringResource(R.string.settings_download_storage_external)
                            } else {
                                uiState.downloadStoragePath
                            },
                            onClick = { showStoragePathDialog = true }
                        )
                    }
                }
            }

            item(key = SettingsSection.NOTIFICATIONS.name) {
                SettingsSectionBlock(SettingsSection.NOTIFICATIONS) {
                    SettingsGroupCard {
                        val switchOn: (Boolean) -> Unit = { enabled -> viewModel.setSubscriptionReminder(enabled) }
                        SettingsSwitchRow(
                            icon = Icons.Outlined.NotificationsActive,
                            title = stringResource(R.string.settings_subscription_reminder),
                            subtitle = stringResource(R.string.settings_subscription_reminder_summary),
                            checked = uiState.subscriptionReminder,
                            onCheckedChange = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        android.Manifest.permission.POST_NOTIFICATIONS
                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    switchOn(enabled)
                                }
                            }
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Insights,
                            title = stringResource(R.string.settings_watch_stats),
                            subtitle = stringResource(R.string.settings_watch_stats_summary),
                            checked = uiState.watchStatsEnabled,
                            onCheckedChange = { enabled -> viewModel.setWatchStatsEnabled(enabled) }
                        )
                    }
                }
            }

            item(key = SettingsSection.NETWORK.name) {
                SettingsSectionBlock(SettingsSection.NETWORK) {
                    SettingsGroupCard {
                        SettingsNavRow(
                            icon = Icons.Outlined.Link,
                            title = stringResource(R.string.settings_base_url),
                            subtitle = uiState.baseUrl,
                            onClick = {
                                baseUrlInput = uiState.baseUrl
                                showBaseUrlDialog = true
                            }
                        )
                        SettingsGroupDivider()
                        SettingsDropdownRow(
                            icon = Icons.Outlined.Dns,
                            title = stringResource(R.string.settings_doh),
                            selectedLabel = dohSelectedLabel,
                            expanded = dohMenuExpanded,
                            onExpandedChange = { dohMenuExpanded = it },
                            options = dohOptions,
                            selectedValue = dohSelectedValue,
                            onSelect = { value ->
                                if (value == CUSTOM_DOH) {
                                    dohInput = uiState.dohUrl
                                    showDohDialog = true
                                } else {
                                    viewModel.setDohUrl(value)
                                }
                            }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.NetworkCheck,
                            title = stringResource(R.string.settings_diagnostics),
                            onClick = { onNavigate("diagnostics") }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.VerifiedUser,
                            title = stringResource(R.string.settings_cloudflare_verify),
                            subtitle = stringResource(R.string.settings_cloudflare_verify_summary),
                            onClick = { viewModel.verifyCloudflare() }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.CleaningServices,
                            title = stringResource(R.string.settings_clear_cache),
                            onClick = { showClearCacheDialog = true }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.BugReport,
                            title = stringResource(R.string.crash_log_entry),
                            subtitle = stringResource(R.string.crash_log_entry_summary),
                            onClick = { onNavigate("crashLog") }
                        )
                        SettingsGroupDivider()
                        SettingsNavRow(
                            icon = Icons.Outlined.Backup,
                            title = stringResource(R.string.backup_entry),
                            subtitle = stringResource(R.string.backup_entry_summary),
                            onClick = { onNavigate("backup") }
                        )
                    }
                }
            }
        }
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            title = { Text(stringResource(R.string.settings_clear_cache_title), color = MaterialTheme.colorScheme.onBackground) },
            text = {
                Text(
                    stringResource(R.string.settings_clear_cache_message),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    // 成功/失败 Toast 由 SettingsViewModel 经 events 通道在删除完成后发送
                    viewModel.clearAppCache()
                    showClearCacheDialog = false
                }) {
                    Text(stringResource(R.string.common_confirm), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showAppLockDialog) {
        AppLockPinDialog(
            mode = if (uiState.appLockEnabled) AppLockDialogMode.DISABLE else AppLockDialogMode.ENABLE,
            verify = viewModel::verifyAppLockPin,
            onEnable = { pin ->
                viewModel.setAppLockPin(pin)
                showAppLockDialog = false
            },
            onDisable = {
                viewModel.disableAppLock()
                showAppLockDialog = false
            },
            onDismiss = { showAppLockDialog = false }
        )
    }

    if (showBaseUrlDialog) {
        AlertDialog(
            onDismissRequest = { showBaseUrlDialog = false },
            title = { Text(stringResource(R.string.settings_base_url_title), color = MaterialTheme.colorScheme.onBackground) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.settings_base_url_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    OutlinedTextField(
                        value = baseUrlInput,
                        onValueChange = { baseUrlInput = it },
                        placeholder = {
                            Text(
                                text = SettingsRepository.DEFAULT_BASE_URL,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // 空白输入恢复默认地址；非法输入被拒绝且原设置不变；合法但需补 https 前缀的输入会被接受。据返回值提示成功或无效
                    val applied = viewModel.setBaseUrl(baseUrlInput)
                    showBaseUrlDialog = false
                    AppSnackbar.show(
                        context.getString(
                            if (applied) R.string.settings_base_url_updated
                            else R.string.settings_base_url_invalid
                        )
                    )
                }) {
                    Text(stringResource(R.string.common_save), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.restoreDefaultBaseUrl()
                    baseUrlInput = SettingsRepository.DEFAULT_BASE_URL
                    showBaseUrlDialog = false
                    AppSnackbar.show(context.getString(R.string.settings_base_url_restored))
                }) {
                    Text(stringResource(R.string.common_restore_default), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showDohDialog) {
        AlertDialog(
            onDismissRequest = { showDohDialog = false },
            title = {
                Text(
                    stringResource(R.string.settings_doh_custom),
                    color = MaterialTheme.colorScheme.onBackground
                )
            },
            text = {
                Column {
                    Text(
                        stringResource(R.string.settings_doh_custom_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    OutlinedTextField(
                        value = dohInput,
                        onValueChange = { dohInput = it },
                        placeholder = {
                            Text(
                                text = "https://dns.example.com/dns-query",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (viewModel.setDohUrl(dohInput)) showDohDialog = false
                }) {
                    Text(stringResource(R.string.common_save), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDohDialog = false }) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showStoragePathDialog) {
        FolderPickerDialog(
            initialPath = uiState.downloadStoragePath,
            onDismiss = { showStoragePathDialog = false },
            onConfirm = { viewModel.setDownloadStoragePath(it) }
        )
    }
}
