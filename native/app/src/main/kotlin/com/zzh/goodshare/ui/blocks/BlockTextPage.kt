package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets

/** 文本块三级处理页 dialog 形态（block_text_page.dart 逐字镜像）：CloseButton+保存
 *  check+能力 chips+全屏 TextField；返回值=保存文本（null=取消）；能力按钮走既有
 *  命令层（由调用方经 onCapability 组装入队，本页只负责唤出与回传——两处调用点
 *  均未传 onCapability=chips 实然仅提示，实然照录）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockTextDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
    title: String = "文本处理",
    anchorLabel: String? = null,
) {
    var text by remember { mutableStateOf(TextFieldValue(initialText)) }
    val caps = com.zzh.goodshare.core.ai.capabilitiesFor(com.zzh.goodshare.core.ai.BlockKind.text)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(Insets.lg.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton2(Icons.Filled.Close, "关闭") { onDismiss() }
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton2(Icons.Filled.Check, "保存") { onSave(text.text) }
                }
                if (anchorLabel != null) {
                    Text(
                        anchorLabel,
                        style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.padding(top = Insets.sm.dp),
                    )
                }
                // 能力行：文本块适用能力（菜单不膨胀的承载面，扩展有空间）
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = Insets.sm.dp),
                    horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp),
                ) {
                    for (c in caps) {
                        AssistChip(onClick = { ToastManager.show("已开始${c.label}", ToastKind.INFO) }, label = { Text(c.label) })
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(top = Insets.sm.dp),
                    placeholder = { Text("编辑文本…") },
                )
            }
        }
    }
}

@Composable
private fun IconButton2(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) {
        Icon(icon, contentDescription = desc)
    }
}
