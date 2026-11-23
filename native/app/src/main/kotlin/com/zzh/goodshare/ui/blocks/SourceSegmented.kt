package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import androidx.compose.ui.unit.sp

/** 翻译选源嵌入式 segmented control（四轮拍板：选源与触发同一操作流不弹窗）。
 *  未初始化时 duration=0 退化取 1 避免 max==min 除零（与切片编辑器同口径）。 */
@Composable
internal fun SourceSegmented(options: List<String>, bound: String?, onSelected: (String) -> Unit) {
    val selected = if (bound != null && options.contains(bound)) bound else options.firstOrNull()
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = Insets.xs.dp).height(32.dp)) {
        options.forEachIndexed { i, k ->
            SegmentedButton(
                selected = k == selected,
                onClick = { onSelected(k) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                label = { Text(artifactKindLabel(k), maxLines = 1, fontSize = 11.sp) },
            )
        }
    }
}
