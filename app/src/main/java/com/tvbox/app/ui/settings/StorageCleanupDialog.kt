package com.tvbox.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tvbox.app.data.StorageCleanupRepository
import com.tvbox.app.data.StorageCleanupRepository.StorageCategory
import com.tvbox.app.ui.theme.TvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 存储分级清理对话框：把 [StorageCleanupRepository] 的扫描/分类清理/智能清理能力接到设置页。
 *
 * 仓库刻意保持纯 Kotlin（不依赖 Android framework），因此这里负责提供两个真实基目录：
 * - cacheDir：崩溃日志、EPG 快照、海报/封面缓存实际落在这里；
 * - filesDir.parentFile：应用私有数据根目录，覆盖仓库规格里的 `cache/...` 相对路径。
 * 两边都只扫描白名单目录下的一级文件，重复路径按绝对路径去重。
 */
@Composable
fun StorageCleanupDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { StorageCleanupRepository() }
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<StorageCategory>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }

    fun bases(): List<File> = listOfNotNull(context.cacheDir, context.filesDir.parentFile)
        .distinctBy { it.absolutePath }

    suspend fun refresh() {
        val merged = LinkedHashMap<String, StorageCategory>()
        withContext(Dispatchers.IO) {
            bases().forEach { base ->
                repository.scan(base).forEach { category ->
                    val previous = merged[category.key]
                    merged[category.key] = if (previous == null) {
                        category
                    } else {
                        previous.copy(
                            files = previous.files + category.files,
                            bytes = previous.bytes + category.bytes,
                        )
                    }
                }
            }
        }
        results = merged.values.toList()
    }

    LaunchedEffect(Unit) {
        refresh()
        busy = false
    }

    fun runClean(category: String) {
        scope.launch {
            busy = true
            val reports = withContext(Dispatchers.IO) { bases().map { repository.clean(category, it) } }
            message = reports.filter { it.deletedCount > 0 || it.skippedCount > 0 }
                .joinToString("；") { it.message }
                .ifBlank { reports.firstOrNull()?.message }
            refresh()
            busy = false
        }
    }

    fun runSmartClean() {
        scope.launch {
            busy = true
            val reports = withContext(Dispatchers.IO) { bases().map { repository.smartClean(it) } }
            val deleted = reports.sumOf { it.deletedCount }
            message = if (deleted == 0) {
                "智能清理完成，没有符合条件的临时/过期文件"
            } else {
                val detail = reports.filter { it.deletedCount > 0 }
                    .joinToString("、") { "${it.category} ${it.deletedCount} 个" }
                "智能清理完成：$detail"
            }
            refresh()
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = { runSmartClean() }, enabled = !busy) { Text("智能清理") }
        },
        title = { Text("存储清理") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "只清理本应用白名单目录里的临时/过期文件，不影响观看历史、收藏与设置。海报和 EPG 缓存需单独确认。",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                message?.let {
                    Text(it, color = TvColors.Accent, style = MaterialTheme.typography.bodySmall)
                }
                results.forEach { category ->
                    Text(
                        "${category.label} · ${category.fileCount} 个 · ${StorageCleanupRepository.formatBytes(category.bytes)}",
                        color = TvColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        category.impact,
                        color = TvColors.TextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    TextButton(
                        onClick = { runClean(category.key) },
                        enabled = !busy && category.fileCount > 0,
                    ) { Text("清理") }
                }
            }
        },
    )
}
