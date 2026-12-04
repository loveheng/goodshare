package com.zzh.goodshare.ui.composer

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 作曲层尾段中部可达回归（2026-11-28 尾段底部留白改动）：
 *  滚到内容末尾后上滑，尾段必须仍能继续上移（改动前列表到尾部即钉死，位移恒 0），
 *  使光标行可停屏幕中部编辑。 */
@RunWith(AndroidJUnit4::class)
class ComposerTailScrollTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>(ComponentActivity::class.java)

    @Test
    fun tailCanScrollBeyondEnd() {
        val rows = (1..60).map { "第${it}行——用于撑出滚动余量的样例行文本" }
        val state = NoteComposerEditorState(rows.map { listOf(it) })
        rule.setContent {
            NoteComposerEditor(state = state, modifier = Modifier.fillMaxSize())
        }

        val list = rule.onNodeWithTag("composer_list")
        list.performScrollToIndex(rows.lastIndex)
        rule.waitForIdle()

        val rootHeight = rule.onRoot().fetchSemanticsNode().boundsInRoot.height
        // 全部可见可编辑行中最低的底边——滚到末尾后与视口底的间距即尾段留白
        // （段文本在测试态不进语义树，按 SetText 动作匹配与内容解耦）
        val editable = hasSetTextAction()
        val lowestContentBottom =
            rule.onAllNodes(editable).fetchSemanticsNodes()
                .also { if (it.isEmpty()) throw AssertionError("no editable nodes visible") }
                .maxOf { it.boundsInRoot.bottom }

        // 滚到尽头后，尾段与视口底的空隙必须 ≥ 视口 25%（修复前≈工具行高度≈5%；
        // 实现留白 45% 视口高，扣除工具行后预期 ≈40%）
        val gap = rootHeight - lowestContentBottom
        assertTrue(
            "尾段与视口底间距不足：gap=$gap rootHeight=$rootHeight",
            gap >= rootHeight * 0.25f,
        )
    }
}
