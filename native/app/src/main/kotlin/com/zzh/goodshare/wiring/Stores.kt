package com.zzh.goodshare.wiring

import android.util.Log
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.Annotation
import java.io.File

/**
 * 草稿持久化端口（DraftPersistencer 对位；behavior/e4-wiring.md §5）：
 * UI 宿主经端口读写持久草稿，不直连库——测试可注入 [InMemoryDraftStore]
 * 与持久化彻底解耦（lessons：持久化依赖注入让测试与真实 IO 彻底解耦）。
 * Kotlin 同步化口径（E1 端口 JVM 同步化先例）。
 */
interface DraftPersistencer {
    fun save(id: String, targetId: String, content: String)
    fun load(id: String): String?
    fun delete(id: String)
}

/** 草稿领域存储生产实现：drafts 表（Repository.upsertDraft/getDraft/deleteDraft，E1 已落）。
 *  草稿三口 flush（收合/dispose/退后台）的消费点归 T4.11 作曲器；本面承载读写通道。 */
class DbDraftStore(private val repo: Repository) : DraftPersistencer {
    override fun save(id: String, targetId: String, content: String) = repo.upsertDraft(id, targetId, content)
    override fun load(id: String): String? = repo.getDraft(id)
    override fun delete(id: String) = repo.deleteDraft(id)
}

/** 内存实现（组件测试 / 预览用）：无 IO、无跨用例状态。 */
class InMemoryDraftStore : DraftPersistencer {
    private val data = mutableMapOf<String, String>()
    override fun save(id: String, targetId: String, content: String) {
        data[id] = content
    }

    override fun load(id: String): String? = data[id]
    override fun delete(id: String) {
        data.remove(id)
    }
}

/**
 * 标注存储（documents/annotations/{itemId}.json 逐字移植；behavior §6）：
 * 纯文件 IO，与 OCR 文本落 human_md 解耦，不进 AI 队列、不新增 inbox_items 字段。
 * 顶级哨兵 'item' 复用旧文件名 `$itemId.json`（历史标注零迁移）；行内块 key
 * （local://… 含非法文件名字符）base64url 编码（去 =）作稳定文件名。
 * load 失败兜底空列表（不阻断）。
 */
object AnnotationStore {

    /** 顶级条目哨兵（与 block_artifacts 同口径）。 */
    const val TOP_LEVEL_KEY = "item"

    private fun dir(): File = File(MediaPaths.base(), "annotations").apply { mkdirs() }

    private fun file(itemId: String, blockKey: String = TOP_LEVEL_KEY): File {
        val name = if (blockKey == TOP_LEVEL_KEY) {
            "$itemId.json"
        } else {
            "$itemId.${encodeKey(blockKey)}.json"
        }
        return File(dir(), name)
    }

    /** 行内块 key 含非法文件名字符 → base64url 编码作稳定文件名。 */
    fun encodeKey(key: String): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(key.toByteArray(Charsets.UTF_8))

    private fun toMapList(raw: String): List<Map<String, Any?>> {
        val el = JsonParser.parseString(raw)
        if (!el.isJsonArray) return emptyList()
        return el.asJsonArray.map { e ->
            val obj = e.asJsonObject
            obj.entrySet().associate { (k, v) ->
                k to when {
                    v.isJsonNull -> null
                    v.isJsonObject -> v.asJsonObject.entrySet().associate { (k2, v2) -> k2 to primitiveOf(v2) }
                    v.isJsonArray -> v.asJsonArray.map { primitiveOf(it) }
                    else -> primitiveOf(v)
                }
            }
        }
    }

    private fun primitiveOf(v: com.google.gson.JsonElement): Any? = when {
        v.isJsonNull -> null
        v.isJsonPrimitive -> v.asJsonPrimitive.let { p ->
            if (p.isBoolean) p.asBoolean else if (p.isNumber) p.asNumber else p.asString
        }
        v.isJsonArray -> v.asJsonArray.map { primitiveOf(it) }
        else -> v.asJsonObject.entrySet().associate { (k, v2) -> k to primitiveOf(v2) }
    }

    /** 加载某 item 全部标注（无文件返回**可变**空列表——add/removeWhere 直接在此值上变更）。 */
    fun load(itemId: String, blockKey: String = TOP_LEVEL_KEY): MutableList<Annotation> = try {
        val f = file(itemId, blockKey)
        if (!f.exists()) {
            mutableListOf()
        } else {
            val list = toMapList(f.readText())
            mutableListOf<Annotation>().apply { addAll(list.map { Annotation.fromJson(it) }) }
        }
    } catch (e: Exception) {
        Log.e("AnnotationStore", "[DEGRADE] load_failed item=$itemId", e)
        mutableListOf()
    }

    /** 列表角标判定：文件存在即视为「有标注」（零重绘）。 */
    fun hasAnnotations(itemId: String, blockKey: String = TOP_LEVEL_KEY): Boolean = try {
        file(itemId, blockKey).exists()
    } catch (e: Exception) {
        Log.w("AnnotationStore", "[DEGRADE] has_annotations_check_failed item=$itemId", e)
        false
    }

    /** 整体写回（平铺列表足够；按 z 排序）。 */
    fun saveAll(itemId: String, list: List<Annotation>, blockKey: String = TOP_LEVEL_KEY) {
        val sorted = list.sortedBy { it.z }
        val json = GsonBuilder().setPrettyPrinting().create().toJson(sorted.map { it.toJson() })
        file(itemId, blockKey).writeText(json)
    }

    fun add(itemId: String, a: Annotation, blockKey: String = TOP_LEVEL_KEY) {
        val list = load(itemId, blockKey)
        list.add(a)
        saveAll(itemId, list, blockKey)
    }

    fun remove(itemId: String, id: String, blockKey: String = TOP_LEVEL_KEY) {
        val list = load(itemId, blockKey)
        list.removeAll { it.id == id }
        saveAll(itemId, list, blockKey)
    }
}

/**
 * 字幕文件存取（documents/subtitles/；E2 缓办件真机落装）：srt/vtt 序列化本体在
 * :core SubtitleStorePort（baseDir 注入 ✓）；本面补 listFiles/exists 目录面。
 */
object SubtitleFileStore {

    data class SubtitleFileMeta(val path: String, val ext: String, val size: Long)

    private fun dir(): File = File(MediaPaths.base(), "subtitles")

    fun exists(itemId: String): Boolean = File(dir(), "$itemId.srt").exists()

    fun listFiles(itemId: String): List<SubtitleFileMeta> = try {
        (dir().listFiles() ?: emptyArray())
            .filter { it.name.startsWith("$itemId.") && (it.name.endsWith(".srt") || it.name.endsWith(".vtt")) }
            .map { SubtitleFileMeta(it.path, it.extension, it.length()) }
    } catch (e: Exception) {
        Log.w("SubtitleFileStore", "[DEGRADE] subtitle_list_failed item=$itemId", e)
        emptyList()
    }
}

/**
 * 译文文件存取（documents/translations/{itemId}.{lang}.md；E2 缓办件真机落装）。
 * 与字幕/附件/标注同层私有目录。
 */
object TranslationFileStore {

    private fun dir(): File = File(MediaPaths.base(), "translations").apply { mkdirs() }

    private fun fileFor(itemId: String, lang: String): File = File(dir(), "$itemId.$lang.md")

    fun save(itemId: String, lang: String, text: String): String =
        fileFor(itemId, lang).apply { writeText(text) }.path

    fun load(itemId: String, lang: String): String? = fileFor(itemId, lang).takeIf { it.exists() }?.readText()

    fun exists(itemId: String, lang: String): Boolean = fileFor(itemId, lang).exists()
}
