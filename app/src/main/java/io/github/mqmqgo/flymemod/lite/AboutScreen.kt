package io.github.mqmqgo.flymemod.lite

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val ABOUT_PAGE = "about"
internal const val LICENSES_PAGE = "open_source"
private const val PROJECT_URL = "https://github.com/MQMQgo/flyme-mod"
private const val SOURCE_URL = "$PROJECT_URL/tree/personal"
private const val UPSTREAM_AUTHOR = "https://github.com/rikumi"

private fun openAboutLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.about_cannot_open_link, Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun FluixArrowRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
) {
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(
                start = FLUIX_DIVIDER_INSET,
                end = FLUIX_HOME_CHEVRON_END_PADDING,
                top = 12.dp,
                bottom = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (startAction != null) {
            Box(modifier = Modifier.padding(end = 14.dp)) {
                startAction()
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            BasicText(text = title, style = MiuixTheme.textStyles.body1.copy(color = onSurface))
            if (!summary.isNullOrBlank()) {
                BasicText(
                    text = summary,
                    style = MiuixTheme.textStyles.body2.copy(color = summaryColor),
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Icon(
            imageVector = MiuixIcons.ChevronForward,
            contentDescription = null,
            tint = summaryColor.copy(alpha = summaryColor.alpha * FLUIX_CATEGORY_CHEVRON_ALPHA),
            modifier = Modifier
                .padding(start = 12.dp)
                .size(FLUIX_CATEGORY_CHEVRON),
        )
    }
}

@Composable
private fun Contributor(name: String, role: String, initials: String, url: String) {
    val context = LocalContext.current
    val color = MiuixTheme.colorScheme.primary
    FluixArrowRow(
        title = name,
        summary = role,
        startAction = {
            Box(
                Modifier.size(40.dp).background(color.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(text = initials, style = MiuixTheme.textStyles.body1.copy(color = color))
            }
        },
        onClick = { openAboutLink(context, url) },
    )
}

@Composable
internal fun AboutScreen(
    onBack: () -> Unit,
    onOpenLicenses: () -> Unit,
    onSettingsImported: () -> Unit = {},
) {
    val context = LocalContext.current
    val listState = rememberScrollState()
    val overscrollOffset = remember { mutableFloatStateOf(0f) }
    Scaffold(
        topBar = {
            FluixTopAppBar(
                title = stringResource(R.string.about_title),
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
            FluixSmallTitle(text = stringResource(R.string.about_developer))
            FluixCard {
                Contributor("MQMQgo", stringResource(R.string.about_maintainer), "MQ", "https://github.com/MQMQgo")
                FluixItemDivider()
                Contributor("OpenAI Codex", stringResource(R.string.about_codex), "CX", "https://openai.com/codex/")
                FluixItemDivider()
                FluixArrowRow(
                    title = "Rikumi",
                    summary = stringResource(R.string.about_upstream),
                    startAction = {
                        Image(
                            painter = painterResource(R.drawable.github_avatar),
                            contentDescription = null,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape),
                        )
                    },
                    onClick = { openAboutLink(context, UPSTREAM_AUTHOR) },
                )
            }
            Box(Modifier.height(12.dp))
            FluixCard {
                AboutLinkRow(stringResource(R.string.about_source), SOURCE_URL, SOURCE_URL)
                FluixItemDivider()
                AboutLinkRow(
                    stringResource(R.string.about_releases),
                    stringResource(R.string.about_release_summary, BuildConfig.VERSION_NAME),
                    "$PROJECT_URL/releases",
                )
                FluixItemDivider()
                AboutLinkRow(
                    stringResource(R.string.about_sister_project),
                    "https://github.com/rikumi/coloros-mod",
                    "https://github.com/rikumi/coloros-mod",
                )
                FluixItemDivider()
                AboutLinkRow(
                    stringResource(R.string.about_floating_lyrics),
                    "https://github.com/rikumi/liri",
                    "https://github.com/rikumi/liri",
                )
                FluixItemDivider()
                FluixArrowRow(
                    title = stringResource(R.string.about_open_source),
                    onClick = onOpenLicenses,
                )
            }
            FluixSmallTitle(text = stringResource(R.string.settings_backup))
            FluixCard {
                SettingsBackupRows(onSettingsImported)
            }
            Box(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AboutLinkRow(title: String, summary: String, url: String) {
    val context = LocalContext.current
    FluixArrowRow(
        title = title,
        summary = summary,
        onClick = { openAboutLink(context, url) },
    )
}

private class OpenSourceComponent(val name: String, val url: String, vararg val licenseAssets: String)

private val OPEN_SOURCE_COMPONENTS = listOf(
    OpenSourceComponent("Flyme Mod · Rikumi Yu", "https://github.com/rikumi/flyme-mod", "licenses/flyme-mod-MIT"),
    OpenSourceComponent("Miuix", "https://github.com/compose-miuix-ui/miuix", "licenses/Apache-2.0"),
    OpenSourceComponent("COUI Icons", "https://github.com/suqi8/coui", "licenses/coui-LICENSE"),
    OpenSourceComponent("AndroidX / Jetpack Compose", "https://android.googlesource.com/platform/frameworks/support/", "licenses/androidx-NOTICE", "licenses/Apache-2.0"),
    OpenSourceComponent("Kotlin / kotlinx / Compose Multiplatform", "https://github.com/JetBrains/kotlin", "licenses/kotlin-NOTICE", "licenses/Apache-2.0"),
    OpenSourceComponent("libxposed", "https://github.com/libxposed/service", "licenses/libxposed-NOTICE", "licenses/Apache-2.0"),
    OpenSourceComponent("Inter", "https://github.com/rsms/inter", "clock_fonts/inter-OFL.txt"),
    OpenSourceComponent("Lato", "https://github.com/latofonts/lato-source", "clock_fonts/lato-OFL.txt"),
    OpenSourceComponent("Manrope", "https://github.com/googlefonts/manrope", "clock_fonts/manrope-OFL.txt"),
    OpenSourceComponent("Rubik", "https://github.com/googlefonts/rubik", "clock_fonts/rubik-OFL.txt"),
)

@Composable
internal fun OpenSourceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val listState = rememberScrollState()
    val overscrollOffset = remember { mutableFloatStateOf(0f) }
    var licenses by remember { mutableStateOf<Map<String, String>?>(null) }
    LaunchedEffect(Unit) {
        licenses = withContext(Dispatchers.IO) {
            OPEN_SOURCE_COMPONENTS.associate { component ->
                component.name to component.licenseAssets.joinToString("\n\n") { asset ->
                    context.assets.open(asset).bufferedReader().use { it.readText() }
                }
            }
        }
    }
    Scaffold(
        topBar = {
            FluixTopAppBar(
                title = stringResource(R.string.about_open_source),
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
            Box(Modifier.height(12.dp))
            if (licenses == null) {
                FluixSmallTitle(text = stringResource(R.string.ui_loading))
            } else {
                OPEN_SOURCE_COMPONENTS.forEach { component ->
                    FluixCard {
                        AboutLinkRow(component.name, component.url, component.url)
                        FluixItemDivider()
                        SelectionContainer {
                            Text(
                                text = licenses.orEmpty().getValue(component.name),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    Box(Modifier.height(12.dp))
                }
            }
            Box(Modifier.height(12.dp))
        }
    }
}
