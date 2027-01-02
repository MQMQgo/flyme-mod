package io.github.mqmqgo.flymemod.lite

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Initialize/migrate preferences once per Activity, not while each lazy row is composed.
internal val LocalModulePreferences = staticCompositionLocalOf<SharedPreferences> {
    error("Module preferences must be provided by MainActivity")
}

internal sealed interface SettingsItem {
    val key: String
}

internal data class SettingsGroup(val title: String, val items: List<SettingsItem>)

internal data class SliderSpec(
    val key: String,
    val default: Int,
    val min: Int,
    val max: Int,
    val unit: String = "dp",
    // 所有普通滑条即时保存；部分设置仅在松手时通知 hook。
    val dividerOnlyWhenExpanded: Boolean = false,
    val format: (Int) -> String = { "$it$unit" },
    val step: Int = 1,
    val preserveStoredValue: Boolean = false,
) {
    fun snap(value: Int): Int =
        (min + ((value.coerceIn(min, max) - min).toFloat() / step).roundToInt() * step)
            .coerceIn(min, max)
}

internal data class SliderItem(val title: String, val slider: SliderSpec) : SettingsItem {
    override val key get() = slider.key
}

internal data class GlassProfilesItem(val shade: List<SettingsItem>, val popup: List<SettingsItem>) : SettingsItem {
    override val key = "notification_glass_profiles"
}

internal data class SwitchItem(
    override val key: String,
    val title: String,
    val subtitle: String? = null,
    val slider: SliderSpec? = null,
    val notifyChange: Boolean = true,
    val defaultEnabled: Boolean = false,
    val children: List<SettingsItem> = emptyList(),
    val enabledSubtitle: String? = null,
    val collapsibleChildren: Boolean = false,
) : SettingsItem

internal data class SelectItem(
    override val key: String,
    val title: String,
    val options: List<String>,
    val values: List<Int> = options.indices.toList(),
    val defaultValue: Int = values.first(),
    val subtitle: String? = null,
    val subtitleProvider: ((Context) -> String?)? = null,
    val disabledIndices: ((Context) -> Set<Int>)? = null,
    val resolveInitialValue: ((SharedPreferences, Context) -> Int)? = null,
) : SettingsItem

// 仅用于具有独立状态或预览的专用交互；普通设置使用以上声明。
internal data class CustomItem(
    override val key: String,
    val content: @Composable () -> Unit,
) : SettingsItem

@Composable
internal fun notificationGlassEnabled(): Boolean {
    val prefs = LocalModulePreferences.current
    val key = ModuleSettings.NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean(key, false)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { source, changed ->
            if (changed == key || changed == null) enabled = source.getBoolean(key, false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return enabled
}

internal fun SettingsItem.visibleForGlass(enabled: Boolean): Boolean =
    !enabled || (key != ModuleSettings.NOTIFICATION_LIGHT_MODE_ENABLED &&
        key != ModuleSettings.NOTIFICATION_DARK_MODE_ENABLED)

@Composable
internal fun SettingsItemRow(item: SettingsItem) {
    key(item.key) {
        when (item) {
            is SwitchItem -> SwitchSettingRow(item)
            is SliderItem -> SliderSettingRow(item)
            is GlassProfilesItem -> GlassProfilesRow(item)
            is SelectItem -> SelectSettingRow(item)
            is CustomItem -> item.content()
        }
    }
}

@Composable
private fun rememberSliderValue(slider: SliderSpec?): MutableState<Int> {
    val preferences = LocalModulePreferences.current
    return remember(preferences, slider?.key) {
        mutableStateOf(if (slider == null) 0 else {
            val stored = preferences.getInt(slider.key, slider.default)
            if (slider.preserveStoredValue) stored.coerceIn(slider.min, slider.max) else slider.snap(stored)
        })
    }
}

@Composable
private fun PreferenceSlider(title: String, slider: SliderSpec, value: MutableState<Int>) {
    val preferences = LocalModulePreferences.current
    val context = LocalContext.current
    val span = (slider.max - slider.min).coerceAtLeast(1)
    val save: () -> Unit = {
        preferences.edit().putInt(slider.key, value.value).apply()
        context.contentResolver.notifyChange(ModuleSettings.URI, null)
    }
    FluixSlider(
        value = (value.value - slider.min).toFloat() / span,
        referenceValue = ((slider.default - slider.min).toFloat() / span).coerceIn(0f, 1f),
        onValueChange = { value.value = slider.snap((slider.min + it * span).roundToInt()) },
        onValueChangeFinished = save,
        modifier = Modifier.semantics {
            contentDescription = title
            stateDescription = slider.format(value.value)
            progressBarRangeInfo = ProgressBarRangeInfo(
                value.value.toFloat(), slider.min.toFloat()..slider.max.toFloat(),
                (span / slider.step - 1).coerceAtLeast(0),
            )
            setProgress { target ->
                val next = slider.snap(target.roundToInt())
                if (next == value.value) return@setProgress false
                value.value = next
                save()
                true
            }
        }.padding(horizontal = 26.dp, vertical = 18.dp),
    )
}

@Composable
private fun SliderSettingRow(item: SliderItem) {
    val value = rememberSliderValue(item.slider)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = FLUIX_ROW_HPADDING).padding(top = FLUIX_ROW_VPADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            item.title,
            style = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
            modifier = Modifier.weight(1f),
        )
        BasicText(
            item.slider.format(value.value),
            style = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.padding(start = 12.dp),
        )
    }
    PreferenceSlider(item.title, item.slider, value)
}

@Composable
private fun GlassProfilesRow(item: GlassProfilesItem) {
    // The tab selects which settings to edit. Both surfaces remain active.
    var popup by rememberSaveable { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FLUIX_ROW_HPADDING, vertical = 12.dp)
            .background(colors.onSurface.copy(alpha = 0.06f), shape).padding(4.dp).selectableGroup(),
    ) {
        listOf("通知栏与锁屏", "悬浮通知").forEachIndexed { index, title ->
            val selected = popup == (index == 1)
            Box(
                Modifier.weight(1f).clip(shape)
                    .then(if (selected) Modifier.background(colors.surface) else Modifier)
                    .selectable(selected, role = Role.Tab) { popup = index == 1 }
                    .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(title, style = MiuixTheme.textStyles.body1.copy(
                    color = if (selected) colors.primary else colors.onSurface,
                ))
            }
        }
    }
    ChildSettings(if (popup) item.popup else item.shade)
}

@Composable
internal fun HeadsUpCheckRow() {
    val context = LocalContext.current
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("点此检查连接，收到悬浮通知后可查看绘制状态") }
    if (checking) {
        DisposableEffect(context) {
            val cancel = HeadsUpCheck.request(context) {
                message = it
                checking = false
            }
            onDispose { cancel.run() }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth()
            .clickable(enabled = !checking, role = Role.Button) { checking = true }
            .padding(horizontal = FLUIX_ROW_HPADDING, vertical = FLUIX_ROW_VPADDING),
    ) {
        BasicText("检查悬浮通知", style = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface))
        BasicText(
            if (checking) "正在读取…" else message,
            style = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun SwitchSettingRow(
    item: SwitchItem,
) {
    val context = LocalContext.current
    val preferences = LocalModulePreferences.current
    var checked by remember(preferences, item.key) { mutableStateOf(preferences.getBoolean(item.key, item.defaultEnabled)) }
    var expanded by rememberSaveable(item.key) { mutableStateOf(checked && item.collapsibleChildren) }
    val slider = item.slider
    val value = rememberSliderValue(slider)
    val canExpand = checked && (slider != null || item.collapsibleChildren)
    FluixSwitchPreference(
        title = item.title,
        subtitle = if (checked) item.enabledSubtitle ?: item.subtitle else item.subtitle,
        checked = checked,
        onCheckedChange = {
            checked = it
            expanded = it
            preferences.edit().putBoolean(item.key, it).apply()
            if (item.notifyChange) context.contentResolver.notifyChange(ModuleSettings.URI, null)
            if (item.key == ModuleSettings.LAUNCHER_EXTRA_ROW) {
                android.widget.Toast.makeText(context, "重启桌面后生效，两套桌面布局分别保存", android.widget.Toast.LENGTH_LONG).show()
            }
        },
        onTitleClick = if (canExpand) ({ expanded = !expanded }) else null,
        leftTrailingContent = {
            if (checked && slider != null) BasicText(
                slider.format(value.value),
                style = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                modifier = Modifier.padding(start = 12.dp),
            )
        },
        showDivider = canExpand && (slider?.dividerOnlyWhenExpanded != true || expanded),
    )
    if (slider != null) {
        AnimatedVisibility(visible = checked && expanded, enter = expandVertically(), exit = shrinkVertically()) {
            PreferenceSlider(item.title, slider, value)
        }
    }
    if (item.collapsibleChildren) {
        AnimatedVisibility(visible = checked && expanded, enter = expandVertically(), exit = shrinkVertically()) {
            Column { ChildSettings(item.children) }
        }
    } else if (checked) {
        ChildSettings(item.children)
    }
}

@Composable
private fun ChildSettings(items: List<SettingsItem>) {
    items.forEach { child ->
        key(child.key) {
            FluixItemDivider()
            SettingsItemRow(child)
        }
    }
}

@Composable
private fun SelectSettingRow(item: SelectItem) {
    val context = LocalContext.current
    val preferences = LocalModulePreferences.current
    val disabledIndices = remember(context, item.key) { item.disabledIndices?.invoke(context).orEmpty() }
    val subtitle = remember(context, item.key) { item.subtitleProvider?.invoke(context) ?: item.subtitle }
    var selected by remember(preferences, context, item.key) {
        val value = item.resolveInitialValue?.invoke(preferences, context)
            ?: preferences.getInt(item.key, item.defaultValue)
        // 顺序型选项沿用原来的边界截断；字重等非连续取值回退到首项。
        val index = if (item.values == item.options.indices.toList()) value.coerceIn(item.options.indices)
            else item.values.indexOf(value).coerceAtLeast(0)
        mutableStateOf(if (index in disabledIndices) 0 else index)
    }
    FluixDropdownPreference(
        title = item.title,
        options = item.options,
        selected = selected,
        subtitle = subtitle,
        disabledIndices = disabledIndices,
        onSelected = {
            if (it in disabledIndices) return@FluixDropdownPreference
            selected = it
            preferences.edit().putInt(item.key, item.values[it]).apply()
            context.contentResolver.notifyChange(ModuleSettings.URI, null)
        },
    )
}
