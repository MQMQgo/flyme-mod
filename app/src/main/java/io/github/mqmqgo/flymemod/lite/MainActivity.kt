package io.github.mqmqgo.flymemod.lite

import android.os.Bundle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

private const val PAGE_TRANSITION_MS = 240

private data class Category(
    val id: String,
    val title: String,
    val icon: Int,
    val iconForeground: Color,
)

private object SettingsHomeColors {
    // Flyme Settings 的 fd_sys_color_primary_* 主题色。
    val blueForeground = Color(0xFF206CFF)
    val cyanForeground = Color(0xFF02BEBF)
}

private val CATEGORIES = listOf(
    Category("desktop", "桌面", R.drawable.ic_coloros_category_grid_view, SettingsHomeColors.blueForeground),
    Category("quick_settings", "控制中心", R.drawable.ic_coloros_category_tune, SettingsHomeColors.cyanForeground),
    Category("notification", "通知中心与状态栏", R.drawable.ic_coloros_category_community, SettingsHomeColors.cyanForeground),
)

class MainActivity : ComponentActivity() {
    private var requestedPage by mutableStateOf<String?>(null)
    private var pageRequest by mutableIntStateOf(0)
    private var resumeRequest by mutableIntStateOf(0)

    private fun readPageRequest() {
        requestedPage = intent.getStringExtra(ModuleSettings.SETTINGS_PAGE_EXTRA)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readPageRequest()
        pageRequest++
    }
    override fun onResume() {
        super.onResume()
        resumeRequest++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readPageRequest()
        setContent {
            val preferences = remember { ModuleSettings.preferences(this) }
            CompositionLocalProvider(LocalModulePreferences provides preferences) {
                MiuixTheme(
                    controller = remember {
                        ThemeController(
                            colorSchemeMode = ColorSchemeMode.System,
                            lightColors = lightColorScheme(
                                primary = Color(0xFF206CFF),
                                background = FLUIX_PAGE_LIGHT,
                                surface = FLUIX_PAGE_LIGHT,
                                onSurface = FLUIX_TEXT_LIGHT,
                                onSurfaceVariantSummary = FLUIX_SUMMARY_LIGHT,
                                surfaceContainer = FLUIX_GROUP_LIGHT,
                                dividerLine = Color.Transparent,
                            ),
                            darkColors = darkColorScheme(
                                primary = Color(0xFF1564ED),
                                background = FLUIX_PAGE_DARK,
                                surface = FLUIX_PAGE_DARK,
                                onSurface = FLUIX_TEXT_DARK,
                                onSurfaceVariantSummary = FLUIX_SUMMARY_DARK,
                                surfaceContainer = FLUIX_GROUP_DARK,
                                dividerLine = Color.Transparent,
                            ),
                        )
                    },
                    textStyles = fluixTextStyles(),
                ) {
                    FluixStatusBar()
                    FluixOverscrollHost {
                        SettingsScreen(
                            requestedPage = requestedPage,
                            pageRequest = pageRequest,
                            resumeRequest = resumeRequest,
                        )
                    }
                    if (RestartUiState.showLoading) RestartLoadingOverlay()
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    requestedPage: String?,
    pageRequest: Int,
    resumeRequest: Int,
) {
    var openCategoryId by remember {
        mutableStateOf(
            requestedPage?.takeIf { page ->
                page == ABOUT_PAGE || page == LICENSES_PAGE
                    || CATEGORIES.any { it.id == page }
            },
        )
    }
    var importRefreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(pageRequest) {
        if (requestedPage != null && CATEGORIES.any { it.id == requestedPage }) {
            openCategoryId = requestedPage
        }
    }
    val onPageBack: () -> Unit = {
        openCategoryId = when (openCategoryId) {
            LICENSES_PAGE -> ABOUT_PAGE
            else -> null
        }
    }
    BackHandler(enabled = openCategoryId != null, onBack = onPageBack)

    AnimatedContent(
        targetState = openCategoryId,
        transitionSpec = {
            val depth: (String?) -> Int = { page ->
                when (page) {
                    null -> 0
                    LICENSES_PAGE -> 2
                    else -> 1
                }
            }
            val direction = if (depth(targetState) >= depth(initialState)) 1 else -1
            val spec = tween<IntOffset>(durationMillis = PAGE_TRANSITION_MS)
            (fadeIn(animationSpec = tween(PAGE_TRANSITION_MS)) +
                slideInHorizontally(animationSpec = spec) { direction * it / 5 })
                .togetherWith(
                    fadeOut(animationSpec = tween(PAGE_TRANSITION_MS)) +
                        slideOutHorizontally(animationSpec = spec) { -direction * it / 5 },
                )
        },
        label = "settings_pages",
    ) { pageId ->
        val category = CATEGORIES.firstOrNull { it.id == pageId }
        if (pageId == ABOUT_PAGE) {
            AboutScreen(
                onBack = { openCategoryId = null },
                onOpenLicenses = { openCategoryId = LICENSES_PAGE },
                onSettingsImported = { importRefreshKey++ },
            )
        } else if (pageId == LICENSES_PAGE) {
            OpenSourceScreen(onBack = { openCategoryId = ABOUT_PAGE })
        } else if (category == null) {
            HomeScreen(resumeRequest + importRefreshKey, onOpenCategory = { id ->
                openCategoryId = id
            })
        } else {
            CategoryScreen(
                category = category,
                onBack = { openCategoryId = null },
            )
        }
    }
}

@Composable
private fun HomeScreen(resumeRequest: Int, onOpenCategory: (String) -> Unit) {
    val listState = rememberScrollState()
    val overscrollOffset = remember { mutableFloatStateOf(0f) }
    Scaffold(
        topBar = {
            FluixLargeTitle(
                title = stringResource(R.string.app_name),
                actions = { RestartMenu() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .fluixOverscroll(listState, overscrollOffset)
                .verticalScroll(listState),
        ) {
            HomeScopeStatus(resumeRequest)
            FluixCard {
                CATEGORIES.forEachIndexed { index, category ->
                    if (index > 0) FluixItemDivider(startInset = FLUIX_CATEGORY_TEXT_START)
                    FluixCategoryRow(
                        icon = category.icon,
                        iconForeground = category.iconForeground,
                        colorosIcon = true,
                        title = category.title,
                        onClick = { onOpenCategory(category.id) },
                    )
                }
            }
            FluixCard {
                FluixCategoryRow(
                    icon = R.drawable.ic_coloros_category_info,
                    iconForeground = SettingsHomeColors.blueForeground,
                    colorosIcon = true,
                    title = "关于",
                    onClick = { onOpenCategory(ABOUT_PAGE) },
                )
            }
            Box(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun CategoryScreen(
    category: Category,
    onBack: () -> Unit,
) {
    val extraRowSupported = LauncherExtraRowDevice.isSupported(LocalContext.current)
    val glass = category.id == "notification" && notificationGlassEnabled()
    val listState = rememberScrollState()
    val overscrollOffset = remember { mutableFloatStateOf(0f) }
    Scaffold(
        topBar = {
            FluixTopAppBar(
                title = category.title,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = "返回",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(FLUIX_BACK_ICON),
                        )
                    }
                },
                actions = { RestartMenu() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .fluixOverscroll(listState, overscrollOffset)
                .verticalScroll(listState),
        ) {
            SETTINGS_GROUPS[category.id].orEmpty().map { group ->
                val filtered = group.items.filter {
                    (it.key != ModuleSettings.LAUNCHER_EXTRA_ROW || extraRowSupported) && it.visibleForGlass(glass)
                }
                group.copy(items = filtered)
            }.filter { it.items.isNotEmpty() }.forEach { group ->
                FluixSmallTitle(text = group.title)
                group.items.forEachIndexed { index, item ->
                    FluixCardRow(first = index == 0, last = index == group.items.lastIndex) {
                        if (index > 0) FluixItemDivider()
                        SettingsItemRow(item)
                    }
                }
            }
            Box(Modifier.height(24.dp))
        }
    }
}
