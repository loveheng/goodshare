package com.zzh.goodshare.ui.selection

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlaylistRemove
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets

/** 批量操作栏动作规格（e4-selection §4：呈现层数据，规则源 [selectionBar]）。 */
data class SelectionActionSpec(
    val id: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val danger: Boolean = false,
)

/** 动作集规则源（e4-selection §4）：全部/搜索=全量四项；保险箱视图=去置顶/工作区+文案换移出；
 *  工作区内页=加移出本工作区。禁在页面复刻判定（card-batch-selection §3.2 收敛于此）。 */
fun selectionBar(inVaultView: Boolean, inWorkspaceView: Boolean = false): List<SelectionActionSpec> =
    buildList {
        if (!inVaultView) add(SelectionActionSpec("set_pin", Icons.Outlined.PushPin, "置顶"))
        if (!inVaultView) add(SelectionActionSpec("workspace", Icons.Outlined.Workspaces, "工作区"))
        if (inWorkspaceView) {
            add(SelectionActionSpec("remove_from_workspace", Icons.Outlined.PlaylistRemove, "移出工作区"))
        }
        add(SelectionActionSpec("set_vault", Icons.Outlined.Lock, if (inVaultView) "移出保险箱" else "保险箱"))
        add(SelectionActionSpec("delete", Icons.Outlined.Delete, "删除", danger = true))
    }

/** 顶栏「✕ 已选 N」行（e4-selection §2：选择模式中替换页面顶栏内容）。 */
@Composable
fun SelectionHeaderRow(controller: SelectionController, onExit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onExit) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "退出选择",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(Insets.xs.dp))
        Text("已选 ${controller.count}", style = MaterialTheme.typography.titleMedium)
    }
}

/** 底部批量操作栏（e4-selection §2：取代底栏/速记条；✕ 出口左端双通道同语义）。
 *  零选中置灰（opacity 0.38 拍板）；danger&&enabled=error 色；图标+文字并排竖排（拍板视觉）。 */
@Composable
fun SelectionActionBar(
    controller: SelectionController,
    actions: List<SelectionActionSpec>,
    onExit: () -> Unit,
    onAction: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val enabled = controller.count > 0
    Surface(color = scheme.surface) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Insets.sm.dp, vertical = Insets.xs.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onExit) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "退出选择",
                    tint = scheme.onSurfaceVariant,
                )
            }
            for (a in actions) {
                val tint = if (a.danger && enabled) scheme.error else scheme.onSurfaceVariant
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(enabled = enabled) { onAction(a.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(a.icon, contentDescription = a.label, tint = tint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(a.label, style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
    }
}
