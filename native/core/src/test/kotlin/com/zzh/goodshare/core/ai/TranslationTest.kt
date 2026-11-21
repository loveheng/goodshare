package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ActionErrorCode
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.action.TranslateCommand
import com.zzh.goodshare.core.action.UpdateItemCommand
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 翻译层对拍（test/translation_test.dart 23 例镜像，T2.4；2026-09-28）。
 *  引擎用假实现：翻译层的**降级口径**（失败保留原文、不抛、不重入队）必须在不依赖任何平台
 *  能力的前提下可验证——真机的 ML Kit 语言包在国内不可达，恰恰是这些分支最常走的路径。 */
class TranslationTest {

    private class FakeEngine(
        private val lookup: ((String) -> String?)? = null,
        private val throwOn: String? = null,
        private val available: Boolean = true,
    ) : TranslationEngine {
        override val name = "fake"
        override val isAvailable = available
        override val unavailableReason = if (available) null else "假引擎不可用"
        override fun supportedTargets(): Set<String> = K_TARGET_LANGUAGES.toSet()
        override fun translate(text: String, from: String, to: String): String? {
            if (throwOn != null && text == throwOn) throw IllegalStateException("engine boom")
            if (lookup == null) return "[$from→$to] $text"
            return lookup!!(text)
        }
    }

    // ── splitSentences ──

    @Test
    fun `按中英标点切句并保留终结符`() {
        val r = splitSentences("First one. Second one! 第三句。第四句？")
        assertEquals(4, r.size)
        assertEquals("First one.", r.first().trim())
        assertEquals("第四句？", r.last().trim())
    }

    @Test
    fun `换行即断句`() {
        assertEquals(2, splitSentences("a\nb").size)
    }

    @Test
    fun `无标点超长串按 maxChars 硬切 防整段直灌`() {
        val long = "x".repeat(1200)
        val r = splitSentences(long, maxChars = 500)
        assertTrue(r.size > 1)
        assertTrue(r.all { s -> s.length <= 500 })
    }

    // ── detectSourceLanguage ──

    @Test
    fun `中英日韩俄判定`() {
        assertEquals("en", detectSourceLanguage("Hello world, this is English."))
        assertEquals("zh", detectSourceLanguage("这是一段中文文本"))
        assertEquals("ja", detectSourceLanguage("こんにちは世界"))
        assertEquals("ko", detectSourceLanguage("안녕하세요 세계"))
        assertEquals("ru", detectSourceLanguage("Привет мир"))
    }

    @Test
    fun `空文本回落 en 不抛 不返回未知码`() {
        assertEquals("en", detectSourceLanguage(""))
    }

    // ── translateParagraph 降级 ──

    @Test
    fun `逐句翻译并按序回填`() {
        val r = translateParagraph(FakeEngine(), "One. Two.", from = "en", to = "zh")
        assertTrue(r.contains("[en→zh] One."))
        assertTrue(r.contains("[en→zh] Two."))
    }

    @Test
    fun `单句失败保留该句原文 不拖垮整篇`() {
        val r = translateParagraph(FakeEngine(throwOn = "bad"), "good one. bad. good two.", from = "en", to = "zh")
        assertTrue(r.contains("[en→zh] good one."))
        assertTrue(r.contains("bad.")) // 失败句原样保留
        assertTrue(r.contains("[en→zh] good two."))
    }

    @Test
    fun `引擎返回 null 视为无译文 保留原文`() {
        val r = translateParagraph(FakeEngine(lookup = { null }), "keep me. And me.", from = "en", to = "zh")
        assertEquals("keep me.\nAnd me.", r)
    }

    // ── TranslationService 门控 ──

    @Test
    fun `关闭开关 无译文`() {
        val svc = TranslationService(
            router = TranslationRouter(listOf(FakeEngine())),
            isEnabled = { false },
            targetLang = { "zh" },
        )
        assertNull(svc.translateText("hello"))
    }

    @Test
    fun `源语等于目标语 不跑引擎`() {
        val svc = TranslationService(
            router = TranslationRouter(listOf(FakeEngine())),
            isEnabled = { true },
            targetLang = { "zh" },
        )
        assertNull(svc.translateText("这是一段中文"))
    }

    @Test
    fun `目标语言不在白名单 无译文`() {
        val svc = TranslationService(
            router = TranslationRouter(listOf(FakeEngine())),
            isEnabled = { true },
            targetLang = { "zz" },
        )
        assertNull(svc.translateText("hello"))
    }

    @Test
    fun `任务级 target 覆盖设置项`() {
        val svc = TranslationService(
            router = TranslationRouter(listOf(FakeEngine())),
            isEnabled = { true },
            targetLang = { "zh" },
        )
        assertTrue(svc.translateText("hello", target = "ja")!!.contains("[en→ja]"))
    }

    @Test
    fun `cue 翻译 整体不可用时返回原文 translation 恒 null`() {
        val svc = TranslationService(
            router = TranslationRouter(listOf(FakeEngine(available = false))),
            isEnabled = { true },
            targetLang = { "zh" },
        )
        val out = svc.translateCues(listOf(AsrCue(start = 0.0, duration = 1.0, text = "hello")))
        assertNull(out.single().translation)
        assertEquals("hello", out.single().text)
    }

    @Test
    fun `cue 翻译 可用时逐条补译文`() {
        val svc = TranslationService(
            router = TranslationRouter(listOf(FakeEngine())),
            isEnabled = { true },
            targetLang = { "zh" },
        )
        val out = svc.translateCues(
            listOf(
                AsrCue(start = 0.0, duration = 1.0, text = "hello"),
                AsrCue(start = 2.0, duration = 1.0, text = "  "),
            ),
        )
        assertEquals("[en→zh] hello", out.first().translation)
        assertNull(out.last().translation) // 空白 cue 不送引擎
    }

    // ── 字幕三模式 ──

    private val triCues = listOf(
        AsrCue(start = 0.0, duration = 2.0, text = "hello", translation = "你好"),
        AsrCue(start = 3.0, duration = 2.0, text = "bye"),
    )

    @Test
    fun `sourceOnly 只出原文`() {
        val srt = serializeSrt(triCues, mode = SubtitleMode.sourceOnly)
        assertTrue(srt.contains("hello"))
        assertTrue(!srt.contains("你好"))
    }

    @Test
    fun `bilingual 每 cue 两行`() {
        val srt = serializeSrt(triCues, mode = SubtitleMode.bilingual)
        assertTrue(srt.contains("hello\n你好"))
    }

    @Test
    fun `separate 取译文 缺译文回退原文`() {
        val srt = serializeSrt(triCues, mode = SubtitleMode.separate)
        assertTrue(srt.contains("你好"))
        assertTrue(srt.contains("bye")) // 无译文的 cue 保留原文
    }

    // ── 翻译任务动作串 ──

    @Test
    fun `默认无后缀 带语言可解析`() {
        assertEquals("translate", TaskActionCodec.translateTaskAction())
        assertEquals("translate:ja", TaskActionCodec.translateTaskAction("ja"))
        assertTrue(TaskActionCodec.isTranslateAction("translate"))
        assertTrue(TaskActionCodec.isTranslateAction("translate:ja"))
        assertTrue(!TaskActionCodec.isTranslateAction("transcribe_audio"))
        assertNull(TaskActionCodec.translateTargetOf("translate"))
        assertEquals("ja", TaskActionCodec.translateTargetOf("translate:ja"))
    }

    // ─────────────────── 动作层（落库 / 校验） ───────────────────

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("trans_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    @Test
    fun `无正文拒绝翻译 图片音视频须先出文本`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_IMAGE, rawContent = "", createdAt = System.currentTimeMillis()),
        )
        val e = assertThrows<ActionException> { handler.execute(TranslateCommand(it.id!!)) }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
    }

    @Test
    fun `非法目标语言被动作层拦下 防呆不下放到传输层`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "hello world", createdAt = System.currentTimeMillis()),
        )
        assertThrows<ActionException> { handler.execute(TranslateCommand(it.id!!, targetLang = "zz")) }
    }

    @Test
    fun `翻译入队 translate 任务 含语言后缀`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "hello world", createdAt = System.currentTimeMillis()),
        )
        val r = handler.execute(TranslateCommand(it.id!!, targetLang = "ja"))
        assertEquals("translate", r.op)
        val actions = repo.pendingTasks(limit = 10).map { it["task_action"] as String? }
        assertTrue(actions.any { TaskActionCodec.isTranslateAction(it) })
        assertTrue(actions.any { TaskActionCodec.translateTargetOf(it) == "ja" })
    }

    @Test
    fun `译文与原文并列落库 不覆盖 human_md`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE, humanMd = "# 原文", rawContent = "raw",
                createdAt = System.currentTimeMillis(),
            ),
        )
        val r = handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "# 原文", translatedMd = "# 译文", translateLang = "zh"),
            ),
            actor = CommandActor.pipeline,
        )
        assertEquals("# 原文", r.item!!.humanMd)
        assertEquals("# 译文", r.item!!.translatedMd)
        assertEquals("zh", r.item!!.translateLang)
        assertTrue(r.item!!.hasTranslation)
    }

    @Test
    fun `快照回传含 translation 字段 AI 与详情页同口径`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE, humanMd = "body", translateLang = "zh", translatedMd = "正文",
                createdAt = System.currentTimeMillis(),
            ),
        )
        val r = handler.execute(UpdateItemCommand(id = it.id!!, title = "t"))
        val item = r.toJson()["item"] as Map<*, *>
        val tr = item["translation"] as Map<*, *>
        assertEquals("zh", tr["lang"])
        assertEquals("正文", tr["text"])
    }
}
