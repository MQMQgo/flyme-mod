package io.github.mqmqgo.flymemod.lite

import android.widget.Toast
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Refresh

internal object RestartUiState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var showLoading by mutableStateOf(false)
        private set

    fun restartScope(context: Context) {
        if (showLoading) return
        showLoading = true
        val applicationContext = context.applicationContext
        scope.launch {
            try {
                val success = withContext(Dispatchers.IO) {
                    runCatching {
                        val resolvedCommand = ScopeRestartPlan.command(applicationContext)
                        val process = ProcessBuilder("su", "-c", resolvedCommand)
                            .redirectErrorStream(true)
                            .start()
                        process.inputStream.bufferedReader().use { reader ->
                            while (reader.readLine() != null) { /* Drain command output. */ }
                        }
                        process.waitFor() == 0
                    }.getOrDefault(false)
                }
                if (!success) {
                    Toast.makeText(applicationContext, "重启失败，请检查 root 授权", Toast.LENGTH_SHORT).show()
                }
            } finally {
                showLoading = false
            }
        }
    }
}

@Composable
internal fun RestartMenu() {
    val context = LocalContext.current

    FluixActionMenu(
        icon = {
            Icon(
                painter = rememberVectorPainter(MiuixIcons.Refresh),
                contentDescription = "重启",
            )
        },
        items = listOf(
            ActionMenuItem("重启作用域", { RestartUiState.restartScope(context) }),
        ),
    )
}
