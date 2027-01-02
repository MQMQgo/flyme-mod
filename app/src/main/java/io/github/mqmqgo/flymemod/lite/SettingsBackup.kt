package io.github.mqmqgo.flymemod.lite

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object SettingsBackup {
    private const val FORMAT = BuildConfig.APPLICATION_ID + ".settings"
    // The mq.19 and earlier APKs have a different package and cannot be upgraded in place.
    private const val LEGACY_FORMAT = "dev.rikumi.flymemod.settings"
    private const val LIMIT = 4 * 1024 * 1024

    private val supportedTypes by lazy {
        buildMap<String, Class<*>> {
            fun include(item: SettingsItem) {
                when (item) {
                    is SwitchItem -> {
                        put(item.key, Boolean::class.javaObjectType)
                        item.slider?.let { put(it.key, Int::class.javaObjectType) }
                        item.children.forEach(::include)
                    }
                    is GlassProfilesItem -> {
                        item.shade.forEach(::include)
                        item.popup.forEach(::include)
                    }
                    is SliderItem -> put(item.key, Int::class.javaObjectType)
                    is SelectItem -> put(item.key, Int::class.javaObjectType)
                    is CustomItem -> Unit
                }
            }
            SETTINGS_GROUPS.values.flatten().forEach { it.items.forEach(::include) }
            put(ModuleSettings.CONTROL_CENTER_STYLE, Int::class.javaObjectType)
            put(ModuleSettings.CONTROL_CENTER_ACTIVE_COLOR, Int::class.javaObjectType)
            put(ModuleSettings.WHITE_ACTIVE, Boolean::class.javaObjectType)
        }
    }

    fun encode(context: Context): String {
        val entries = JSONObject()
        for ((key, value) in ModuleSettings.preferences(context).all.toSortedMap()) {
            val expected = supportedTypes[key] ?: continue
            require(expected.isInstance(value)) { "Invalid setting type: $key" }
            val type = if (value is Boolean) "boolean" else "int"
            entries.put(key, JSONObject().put("type", type).put("value", value))
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("settings", entries)
            .toString(2)
    }

    fun decode(input: InputStream): Map<String, Any> {
        val data = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(data.size() + count <= LIMIT) { "Settings backup is too large" }
            data.write(buffer, 0, count)
        }
        val document = JSONObject(data.toString(Charsets.UTF_8.name()))
        val format = document.getString("format")
        require((format == FORMAT || format == LEGACY_FORMAT) && document.get("version") == 1) {
            "不支持此备份格式或版本"
        }
        val entries = document.getJSONObject("settings")
        require(entries.length() <= 10000) { "Too many settings" }
        return buildMap {
            for (key in entries.keys()) {
                if (key !in supportedTypes) continue
                val entry = entries.getJSONObject(key)
                val value = entry.get("value")
                require(supportedTypes.getValue(key).isInstance(value) ||
                    (supportedTypes[key] == Int::class.javaObjectType && value is Long)) {
                    "设置类型不匹配 $key"
                }
                put(
                    key,
                    when (entry.getString("type")) {
                        "boolean" -> {
                            require(value is Boolean)
                            value
                        }
                        "int" -> {
                            require(value is Int || value is Long)
                            val number = (value as Number).toLong()
                            require(number in Int.MIN_VALUE..Int.MAX_VALUE)
                            number.toInt()
                        }
                        else -> error("Unsupported setting type")
                    },
                )
            }
        }
    }

    fun restore(context: Context, values: Map<String, Any>) {
        val prefs = ModuleSettings.preferences(context)
        require(values.isNotEmpty()) { "备份中没有可用的设置" }
        val editor = prefs.edit()
        supportedTypes.keys.forEach { editor.remove(it) }
        for ((key, value) in values) {
            require(supportedTypes.getValue(key).isInstance(value)) { "Invalid setting type: $key" }
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
            }
        }
        check(editor.commit()) { "Cannot restore settings" }
        // Run migrations/defaults on the restored preferences.
        ModuleSettings.preferences(context)
        context.contentResolver.notifyChange(ModuleSettings.URI, null)
        val app = context.applicationContext as? ModuleSettingsBridge
        app?.publishNow()
    }
}

@Composable
internal fun SettingsBackupRows(onImported: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun complete(success: Boolean, error: Throwable? = null) {
        busy = false
        val message = if (success) context.getString(R.string.settings_backup_success)
        else context.getString(R.string.settings_backup_failed, error?.message.orEmpty())
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = SettingsBackup.encode(context.applicationContext).toByteArray(Charsets.UTF_8)
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }
                complete(true)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                complete(false, error)
            } finally {
                busy = false
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val values = checkNotNull(context.contentResolver.openInputStream(uri)).use(SettingsBackup::decode)
                    SettingsBackup.restore(context.applicationContext, values)
                }
                onImported()
                complete(true)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                complete(false, error)
            } finally {
                busy = false
            }
        }
    }
    FluixArrowRow(
        title = context.getString(R.string.settings_export),
        onClick = { if (!busy) exportLauncher.launch("flyme-mod-lite-settings.json") },
    )
    FluixItemDivider()
    FluixArrowRow(
        title = context.getString(R.string.settings_import),
        onClick = { if (!busy) importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
    )
}
