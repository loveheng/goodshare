package com.zzh.goodshare.ui.theme

/**
 * 视觉间距 / 圆角令牌（ui-design §2 单一事实源；behavior/e4-theme-components.md §2 逐字照录）。
 *
 * Padding / Margin / 圆角一律走本文件常量，禁止在组件里写 13、17 之类非规范魔术数字。
 * 刻度与 Flutter 侧 tokens.dart 逐字一致（8 倍数栅格 + 12/20/24 补档）。
 */
object Insets {
    /** 4：极紧凑（图标与文字夹缝）。 */
    const val xs = 4

    /** 8：紧凑（列表项内小间隙）。 */
    const val sm = 8

    /** 12：默认（卡片内边距、网格间距、Wrap 间距）。 */
    const val md = 12

    /** 16：标准外边距（页面左右留白、Sheet 横边距）。 */
    const val lg = 16

    /** 20：宽松（详情页左右留白）。 */
    const val xl = 20

    /** 24：大间距（详情页底部留白）。 */
    const val xxl = 24
}

/** 圆角刻度（2026-09-30 mymind 视觉基准：大圆角，卡片档 xl=20；全系统去胶囊）。 */
object Radii {
    /** 8：小圆角（缩略图、开关容器、连接组内 tile）。 */
    const val sm = 8

    /** 12：默认圆角（chips、标签、输入框）。 */
    const val md = 12

    /** 16：中圆角（按钮、Sheet 内元素）。 */
    const val lg = 16

    /** 20：大圆角（卡片、媒体封面卡、浮层容器——mymind 基准）。 */
    const val xl = 20
}
