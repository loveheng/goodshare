package com.zzh.goodshare.ui.blocks

import androidx.compose.runtime.staticCompositionLocalOf

/** 区块能力执行作用域（BlockCapabilityExecutor 对位=CompositionLocal 下传）：
 *  详情页提供真回调，块渲染深处的长按/选区经 CompositionLocal 取用。
 *  null = 无执行作用域（独立预览等场景）不进页。 */
val LocalBlockExecutor = staticCompositionLocalOf<BlockExecutor?> { null }
