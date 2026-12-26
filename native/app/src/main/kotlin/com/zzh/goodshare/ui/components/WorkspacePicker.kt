package com.zzh.goodshare.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import com.zzh.goodshare.core.data.listWorkspaces
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.theme.Insets
import android.util.Log

/** 「加入工作区」选择器（Flutter SimpleDialog 对位；DetailOverflow/批量选择共用——同类意图
 *  只许一个实现，ui-design §6.0 词汇表纪律。原 DetailOverflow private 抽共享，T4.3b2）。 */
@Composable
fun WorkspacePickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val workspaces = remember {
        // DEGRADE: 工作区清单读取失败按空态渲染（动作层仍会拒不可见目标）——留痕防静默
        try {
            AppGraph.repo.listWorkspaces()
        } catch (e: Exception) {
            Log.w("WorkspacePicker", "[DEGRADE] workspaces_load_failed", e)
            emptyList()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入工作区") },
        text = {
            Column {
                if (workspaces.isEmpty()) {
                    Text(
                        "还没有工作区，去『工作区』tab 新建一个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    workspaces.forEach { ws ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(ws.id) }
                                .padding(vertical = Insets.md.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(ws.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
