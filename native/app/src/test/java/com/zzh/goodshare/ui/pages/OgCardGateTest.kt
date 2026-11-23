package com.zzh.goodshare.ui.pages

import com.zzh.goodshare.core.ai.ogFromMachineJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** OG 卡渲染门控断言（test/og_metadata_test.dart testWidgets 2 例镜像，T4.16 归属
 *  改判件；SSOT=behavior/e4-ai-diff.md）。OgCard 面板体（站点/标题/描述三行文本 +
 *  可选图 + 正文并列结构）的组合渲染走真机走查（T4.10 七类型面已走查）；此处
 *  断言数据门控面——typedUrlView 以 `ogFromMachineJson(machineJson) != null`
 *  决定是否插卡（卡在正文前），null 时不插卡、正文照常渲染。 */
class OgCardGateTest {

    @Test
    fun `OG 卡片显示站点 标题 描述（数据门控面非空）`() {
        val og = ogFromMachineJson(
            """{"schema":"og.v1","title":"OG 标题","description":"OG 描述文本","site":"某站点"}""",
        )
        assertNotNull("有 og.v1 schema 必须产出 OgMeta（卡片渲染门控真值）", og)
        assertEquals("OG 标题", og!!.title)
        assertEquals("OG 描述文本", og.description)
        assertEquals("某站点", og.siteName)
    }

    @Test
    fun `无 OG 元数据不出现卡片（null 门控 正文照常）`() {
        assertNull("machine_json 为 null → 不插卡", ogFromMachineJson(null))
        assertNull("非 og.v1 schema → 不插卡（正文照常渲染）", ogFromMachineJson("""{"schema":"x.v1"}"""))
        assertNull("坏 JSON → 不插卡", ogFromMachineJson("{oops"))
    }
}
