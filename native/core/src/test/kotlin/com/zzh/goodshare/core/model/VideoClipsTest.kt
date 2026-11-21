package com.zzh.goodshare.core.model

import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.ClipCommand
import com.zzh.goodshare.core.action.ClipProcessCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 视频切片契约单测（test/video_clips_test.dart 镜像，T1.8；标记 ≠ 处理 + 块级切片 + codec）。
 *  任务动作编码往返与无 ffmpeg 残留两例已由 RepositoryTest codec 钉样覆盖（Ref 对账清单）；
 *  备份白名单两例归 E5（sync/backup_service.dart 域）。 */
class VideoClipsTest {

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("clip_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    // ── ClipSegment 与 clips_json（段结构 v2）──

    @Test
    fun `ClipSegment JSON 往返一致 坏段报错不静默`() {
        val c = ClipSegment(
            startMs = 1000, endMs = 65000,
            steps = listOf(K_CLIP_STEP_EXTRACT, K_CLIP_STEP_TRANSCRIBE),
            status = K_CLIP_STATUS_DONE,
            clipPath = "clip_segments/x.mp4",
            text = "你好", summary = "摘要",
            createdAt = 42,
        )
        val back = ClipSegment.fromJson(c.toJson())
        assertEquals(listOf(K_CLIP_STEP_EXTRACT, K_CLIP_STEP_TRANSCRIBE), back.steps)
        assertEquals(K_CLIP_STATUS_DONE, back.status)
        assertEquals("clip_segments/x.mp4", back.clipPath)
        assertEquals("你好", back.text)
        assertEquals("摘要", back.summary)

        assertThrows(IllegalArgumentException::class.java) {
            ClipSegment.fromJson(mapOf("start_ms" to 5L, "end_ms" to 1L))
        }
    }

    @Test
    fun `normalizeClipSteps 摘要带动转写前置 顺序 去重`() {
        assertEquals(listOf(K_CLIP_STEP_TRANSCRIBE, K_CLIP_STEP_SUMMARY), normalizeClipSteps(listOf(K_CLIP_STEP_SUMMARY)))
        assertEquals(
            listOf(K_CLIP_STEP_EXTRACT, K_CLIP_STEP_TRANSCRIBE, K_CLIP_STEP_SUMMARY),
            normalizeClipSteps(listOf(K_CLIP_STEP_SUMMARY, K_CLIP_STEP_EXTRACT, K_CLIP_STEP_SUMMARY, "bogus")),
        )
        assertEquals(listOf(K_CLIP_STEP_EXTRACT), normalizeClipSteps(listOf(K_CLIP_STEP_EXTRACT)))
        assertEquals(emptyList<String>(), normalizeClipSteps(emptyList()))
    }

    @Test
    fun `parseClipsJson 非 JSON 坏段跳过不拖垮整条目`() {
        val clips = parseClipsJson(
            """[{"start_ms":1,"end_ms":2000,"status":"marked","created_at":1},
               {"start_ms":"bad","end_ms":9},
               {"nonsense":true}]""",
        )
        assertEquals(1, clips.size)
        assertEquals(K_CLIP_STATUS_MARKED, clips.single().status)
        assertTrue(parseClipsJson(null).isEmpty())
        assertTrue(parseClipsJson("not-json").isEmpty())
    }

    @Test
    fun `isValidClipInterval 边界 1s 到 30min`() {
        assertTrue(isValidClipInterval(0, 1000))
        assertFalse(isValidClipInterval(0, 999))
        assertFalse(isValidClipInterval(5000, 5000))
        assertTrue(isValidClipInterval(0, 30 * 60 * 1000L))
        assertFalse(isValidClipInterval(0, 30 * 60 * 1000L + 1))
        assertFalse(isValidClipInterval(-1, 5000))
    }

    @Test
    fun `mergeClipResult 精确匹配替换未命中追加`() {
        val a = ClipSegment(startMs = 0, endMs = 1000, createdAt = 1)
        val b = ClipSegment(startMs = 2000, endMs = 3000, createdAt = 2)
        val done = a.copy(status = K_CLIP_STATUS_DONE, text = "产出")
        val merged = mergeClipResult(listOf(a, b), done)
        assertEquals(2, merged.size)
        assertEquals(K_CLIP_STATUS_DONE, merged[0].status)
        assertEquals("产出", merged[0].text)
        val appended = mergeClipResult(listOf(b), done)
        assertEquals(2, appended.size)
        assertEquals(0L, appended.last().startMs)
    }

    // ── 动作层：标记 ≠ 处理 ──

    @Test
    fun `ClipCommand 只登记时间点不触发任何处理`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        repo.add(InboxItem(itemType = InboxItem.TYPE_VIDEO, rawContent = "v", rawFilePath = "/tmp/a.mp4", createdAt = 1))
        val id = repo.list().first().id!!

        handler.execute(ClipCommand(id, startMs = 1000, endMs = 61000))
        val clips = parseClipsJson(repo.byId(id)!!.clipsJson)
        assertEquals(1, clips.size)
        assertEquals(K_CLIP_STATUS_MARKED, clips.single().status)
        assertNull(clips.single().text)
        assertTrue(repo.pendingTasks().isEmpty(), "标记不自动入队（改版核心语义）")

        // 重复登记被拒
        assertThrows(ActionException::class.java) {
            handler.execute(ClipCommand(id, startMs = 1000, endMs = 61000))
        }
        // 非视频条目被拒
        repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "n", createdAt = 2))
        val noteId = repo.list().first { e -> e.itemType == "note" }.id!!
        assertThrows(ActionException::class.java) {
            handler.execute(ClipCommand(noteId, startMs = 0, endMs = 5000))
        }
    }

    @Test
    fun `ClipProcessCommand 勾选子集入队摘要带动转写 置 processing 未标记区间拒绝`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        repo.add(InboxItem(itemType = InboxItem.TYPE_VIDEO, rawContent = "v", rawFilePath = "/tmp/a.mp4", createdAt = 1))
        val id = repo.list().first().id!!
        handler.execute(ClipCommand(id, startMs = 0, endMs = 5000))

        handler.execute(
            ClipProcessCommand(id, startMs = 0, endMs = 5000, steps = listOf(K_CLIP_STEP_EXTRACT, K_CLIP_STEP_SUMMARY)),
        )
        val tasks = repo.pendingTasks()
        assertEquals(1, tasks.size)
        assertEquals("clip:0-5000:ets", tasks.single()["task_action"], "E2：摘要带动转写")
        val seg = parseClipsJson(repo.byId(id)!!.clipsJson).single()
        assertEquals(K_CLIP_STATUS_PROCESSING, seg.status)

        // 未标记的区间不能处理
        assertThrows(ActionException::class.java) {
            handler.execute(ClipProcessCommand(id, startMs = 90000, endMs = 95000, steps = listOf(K_CLIP_STEP_EXTRACT)))
        }
        // 空步骤拒绝
        assertThrows(ActionException::class.java) {
            handler.execute(ClipProcessCommand(id, startMs = 0, endMs = 5000, steps = emptyList()))
        }
    }

    @Test
    fun `applyAiResult clip 通道 v2 回写状态产物不触碰条目级字段`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_VIDEO, rawContent = "v", rawFilePath = "/tmp/a.mp4",
                createdAt = 1,
            ),
        )
        val id = repo.list().first().id!!
        handler.execute(ClipCommand(id, startMs = 0, endMs = 5000))

        handler.execute(
            ApplyAiResultCommand(
                id,
                ReconstructResult(
                    humanMd = "SHOULD-NOT-WRITE",
                    summaryMd = "SHOULD-NOT-WRITE-2",
                    clip = ClipSegment(
                        startMs = 0, endMs = 5000,
                        steps = listOf(K_CLIP_STEP_EXTRACT, K_CLIP_STEP_TRANSCRIBE, K_CLIP_STEP_SUMMARY),
                        status = K_CLIP_STATUS_DONE,
                        clipPath = "clip_segments/x.0-5000.mp4",
                        text = "区间转写文本", summary = "区间摘要", createdAt = 9,
                    ),
                ),
            ),
            actor = CommandActor.pipeline,
        )

        val it = repo.byId(id)!!
        assertNull(it.humanMd, "切片结果不得写条目级 human_md")
        assertNull(it.summaryMd, "切片结果不得写条目级 summary_md")
        val seg = parseClipsJson(it.clipsJson).single()
        assertEquals(K_CLIP_STATUS_DONE, seg.status)
        assertEquals("clip_segments/x.0-5000.mp4", seg.clipPath)
        assertEquals("区间转写文本", seg.text)
        assertEquals("区间摘要", seg.summary)
    }

    // ── 块级切片（2026-10-05：块类型不再继承条目 itemType）──

    @Test
    fun `mergeClipResult 按 blockKey 隔离 同区间不同块互不顶替`() {
        val itemSeg = ClipSegment(startMs = 0, endMs = 1000, createdAt = 1)
        val blockSeg = ClipSegment(startMs = 0, endMs = 1000, blockKey = "local://a.mp4", createdAt = 2)
        val merged = mergeClipResult(listOf(itemSeg), blockSeg.copy(status = K_CLIP_STATUS_DONE))
        assertEquals(2, merged.size, "条目级与块级同区间不互撞")
        val back = mergeClipResult(merged, blockSeg.copy(status = K_CLIP_STATUS_DONE))
        assertEquals(2, back.size, "同块同区间精确替换")
    }

    @Test
    fun `笔记条目内的视频块可切片 块类型放行不继承 note 条目级仍拒`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val key = "local://shares/a.mp4"
        repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "n", humanMd = "[视频]($key)", createdAt = 1))
        val id = repo.list().first().id!!

        handler.execute(ClipCommand(id, startMs = 1000, endMs = 61000, blockKey = key))
        val seg = parseClipsJson(repo.byId(id)!!.clipsJson).single()
        assertEquals(key, seg.blockKey)
        assertEquals(K_CLIP_STATUS_MARKED, seg.status)

        handler.execute(ClipProcessCommand(id, startMs = 1000, endMs = 61000, steps = listOf(K_CLIP_STEP_EXTRACT), blockKey = key))
        assertEquals("block_clip:$key|1000-61000|e", repo.pendingTasks().single()["task_action"])

        // 块级放行不等于条目级放行：note 条目级切片仍被拒
        assertThrows(ActionException::class.java) {
            handler.execute(ClipCommand(id, startMs = 2000, endMs = 62000))
        }
    }

    @Test
    fun `顶级 item 哨兵归一化条目级 clips 无 block_key 任务串走 clip`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        repo.add(InboxItem(itemType = InboxItem.TYPE_VIDEO, rawContent = "v", rawFilePath = "/tmp/a.mp4", createdAt = 1))
        val id = repo.list().first().id!!

        handler.execute(ClipCommand(id, startMs = 1000, endMs = 61000, blockKey = BlockArtifactKind.TOP_LEVEL_KEY))
        assertNull(parseClipsJson(repo.byId(id)!!.clipsJson).single().blockKey)

        handler.execute(
            ClipProcessCommand(id, startMs = 1000, endMs = 61000, steps = listOf(K_CLIP_STEP_EXTRACT), blockKey = BlockArtifactKind.TOP_LEVEL_KEY),
        )
        assertEquals("clip:1000-61000:e", repo.pendingTasks().single()["task_action"])
    }

    @Test
    fun `音频同样可切片 音频块按块类型放行 顶级音频条目 item 哨兵也放行`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val aKey = "local://shares/a.m4a"
        repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "n", humanMd = "[录音]($aKey)", createdAt = 1))
        val noteId = repo.list().first().id!!
        handler.execute(ClipCommand(noteId, startMs = 1000, endMs = 61000, blockKey = aKey))
        assertEquals(aKey, parseClipsJson(repo.byId(noteId)!!.clipsJson).single().blockKey)

        // 顶级音频条目（'item' 哨兵 → 条目级）也可切片
        repo.add(InboxItem(itemType = InboxItem.TYPE_AUDIO, rawContent = "a", rawFilePath = "/tmp/a.m4a", createdAt = 2))
        val audioId = repo.list().first { e -> e.itemType == InboxItem.TYPE_AUDIO }.id!!
        handler.execute(ClipCommand(audioId, startMs = 1000, endMs = 61000, blockKey = BlockArtifactKind.TOP_LEVEL_KEY))
        assertNull(parseClipsJson(repo.byId(audioId)!!.clipsJson).single().blockKey)
    }
}
