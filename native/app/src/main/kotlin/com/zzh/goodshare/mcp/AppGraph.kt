package com.zzh.goodshare.mcp

import android.content.Context
import android.util.Log
import com.zzh.goodshare.core.ai.AiCapabilities
import com.zzh.goodshare.core.ai.AsrModelManager
import com.zzh.goodshare.core.ai.AsrReconstructor
import com.zzh.goodshare.core.ai.TextAnalysisReconstructor
import com.zzh.goodshare.core.ai.TranslationReconstructor
import com.zzh.goodshare.core.ai.BlockExtractAudioReconstructor
import com.zzh.goodshare.core.ai.BarcodeCapability
import com.zzh.goodshare.core.ai.ClipReconstructor
import com.zzh.goodshare.core.ai.DocumentNormalizeReconstructor
import com.zzh.goodshare.core.ai.ImageLabelCapability
import com.zzh.goodshare.core.ai.MlKitTranslationEngine
import com.zzh.goodshare.core.ai.OcrReconstructor
import com.zzh.goodshare.core.ai.PaletteReconstructor
import com.zzh.goodshare.core.ai.PlaceholderReconstructor
import com.zzh.goodshare.core.ai.QueueConsumer
import com.zzh.goodshare.core.ai.ReconstructorRegistry
import com.zzh.goodshare.core.ai.TranslationRouter
import com.zzh.goodshare.core.ai.TranslationService
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.share.ShareIntakeProcessor
import com.zzh.goodshare.core.share.SharedPayload
import com.zzh.goodshare.core.share.TextCollector
import com.zzh.goodshare.share.AndroidSharePorts
import com.zzh.goodshare.ml.MlKitBarcodeEngine
import com.zzh.goodshare.ml.MlKitEngineAdapter
import com.zzh.goodshare.ml.MlKitLabelEngine
import com.zzh.goodshare.ml.MlKitOcrEngine
import com.zzh.goodshare.ml.MlKitOnDeviceTranslateEngine
import com.zzh.goodshare.ml.MlKitPaletteEngine
import com.zzh.goodshare.ml.MediaAudioCodecProber
import com.zzh.goodshare.ml.MediaAudioExportEngine
import com.zzh.goodshare.ml.MediaClipTrimmer
import com.zzh.goodshare.wiring.AiQueueGate
import com.zzh.goodshare.wiring.AppLifecycleHub
import com.zzh.goodshare.wiring.DraftPersistencer
import com.zzh.goodshare.wiring.DbDraftStore
import com.zzh.goodshare.wiring.MediaPaths
import com.zzh.goodshare.wiring.PrefsPort
import com.zzh.goodshare.sync.BackupService
import com.zzh.goodshare.update.RemoteConfigStore
import com.zzh.goodshare.wiring.SharedPreferencesPreferencesPort
import java.io.File

/**
 * 全 App 组合根（main.dart 装配序 9 步对位；behavior/e4-theme-components.md §4 +
 * behavior/e4-wiring.md）：UI 与 Binder 服务共用同一进程单例图（单连接制拍板）。
 * Binder 面经 [McpEngineHost] 委派至此（Expand-Contract：旧面保留）。
 *
 * 装配锚（未移植件挂账，禁静默缺失）：
 * - ~~BackupService（S3 备份）/RemoteConfigStore 消费面~~ → T5.3 补挂（2026-11-23）；
 * - DocumentScanCapability（GMS 扫描相机流）→ T4.13 走查面；
 * - **TextAnalysisCapability / TranslationReconstructor 消费面 = E2 漏件**（analyze_text_item/
 *   translate 任务现落 Placeholder 占位）——已随 T4.2b2 补挂（2026-11-23）。
 */
object AppGraph {

    @Volatile
    private var initialized = false

    /** 应用上下文单例（组合外出口如系统分享需要；init 赋值）。 */
    var appContext: android.content.Context? = null

    lateinit var repo: Repository
        private set
    lateinit var handler: ItemActionHandler
        private set
    lateinit var caps: AiCapabilities
        private set
    lateinit var mcp: McpController
        private set
    lateinit var models: AsrModelManager
        private set
    lateinit var consumer: QueueConsumer
        private set
    lateinit var gate: AiQueueGate
        private set
    lateinit var drafts: DraftPersistencer
        private set

    /** 文本收集服务（分散/合并模式选链；share_intake 与速记保存共用，T4.13）。 */
    lateinit var collector: TextCollector
        private set

    /** 系统分享摄入处理主体（SEND/SEND_MULTIPLE → CollectCommand；T4.13）。 */
    private lateinit var shareIntake: ShareIntakeProcessor

    /** 分享摄入串行执行器：handle 含 DB 写与文件 IO，禁主线程；单线程保 FIFO 序。 */
    private val shareExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    lateinit var mcpEngine: McpEngine
        private set

    /** W6-a 端侧异步消费装配（T4.15；main.dart OnDeviceAsyncService.init 对位）。 */
    lateinit var onDevice: com.zzh.goodshare.wiring.OnDeviceConsumer
        private set

    /** S3 备份编排（T5.3 补挂；main.dart BackupService 对位，不进 ai_task_queue）。 */
    lateinit var backup: BackupService
        private set

    private var gateRef: AiQueueGate? = null

    /** 组合根初始化（Application.onCreate 调用一次；幂等）。装配序 = main.dart 对位。 */
    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app // 组合外 UI 出口（分享/Toast）用的应用上下文单例

        // ① lifecycle hub + documents 路径（同步 init——预热竞态窗口消失）
        val docsDir = File(app.filesDir, "app_flutter").absolutePath
        MediaPaths.init(File(app.filesDir, "app_flutter"))

        // ② 图片缓存水位（Coil ImageLoaderFactory 于 GoodshareApplication 配置）

        // ③ 动作层先建：摄入与 MCP 共用同一写入口（R2 打码恒开不做开关）
        PrefsPort.init(app)
        val prefs = SharedPreferencesPreferencesPort(app)
        val helper = AppDbOpenHelper(app)
        repo = Repository(
            FrameworkJdbcConnection(helper.writableDatabase),
            // 快照编辑连接工厂（T5.3a）：框架侧独立连接（VACUUM INTO 产物打开编辑压实）
            openSecondary = { path ->
                FrameworkJdbcConnection(
                    android.database.sqlite.SQLiteDatabase.openDatabase(
                        path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE,
                    ),
                )
            },
        )
        // 启动物理清理超 30 天已删条目（main.dart:71 purgeDeleted 对位；T4.15 补挂——
        // 原生此前现缺，最近删除页 30 天保留语义的清账侧）
        repo.purgeDeleted()
        // handler 的 onEnqueued 延迟引用（gate 后建，闭包经 gateRef 间接）
        handler = ItemActionHandler(
            repo,
            onEnqueued = { gateRef?.kick() },
            isMaskEnabled = { true },
        )

        // ④ 能力开关 + 本机检测（首次检测后持久化）
        caps = AiCapabilities(prefs)
        caps.load()
        caps.ensureDetected()

        // ④' 采集链路（T4.13；main.dart 序 7 前段 ShareIntake.init 对位——事件抽取
        // 在 MainActivity 双口，此处装配处理主体与文本收集服务）
        collector = TextCollector(handler, prefs)
        collector.load()
        shareIntake = ShareIntakeProcessor(handler, collector, AndroidSharePorts(app))

        // ⑤ 翻译层装配（ML Kit 引擎 + caps 挂接）：router 吃 TranslationEngine 面（原始引擎），
        // caps.engine 吃 MlKitTranslationEngine 面（适配器）——Flutter 双消费同一对象，:core 两层级拆分
        val translateEngine = MlKitOnDeviceTranslateEngine(app) { caps.targetLang }
        val engineAdapter: MlKitTranslationEngine = MlKitEngineAdapter(translateEngine)
        val router = TranslationRouter(listOf(translateEngine))
        caps.router = router
        caps.engine = engineAdapter
        val translationService = TranslationService(
            router = router,
            isEnabled = { caps.translationEnabled },
            targetLang = { caps.targetLang },
        )

        // ⑥ MCP 面（Binder/HTTP 双承载引擎 + 控制器冷启恢复）
        // instructionsProvider=T4.6 挂账兑现（mcp_controller.dart:71 语义对位）：
        // 远程下发的 mcpInstructions 非空时覆盖内置说明（RemoteConfigStore.load 在 ⑨，惰性求值安全）
        mcpEngine = McpEngine(
            repo,
            handler = handler,
            docsDir = docsDir,
            instructionsProvider = { RemoteConfigStore.current.mcpInstructions },
        )
        mcp = McpController(app)
        mcp.load()
        // §3.12 组合根接线：任务入队 → task_queued 广播（Binder onEvent + HTTP SSE 双承载）
        repo.onTaskQueued = { mcpEngine.notifyTaskQueued() }

        // ⑦ 模型管理（ASR 三档同源下载链）+ 队列消费循环（占位守卫衔接）
        models = AsrModelManager(prefs, docsDir)
        val registry = ReconstructorRegistry(
            listOf(
                OcrReconstructor(
                    isOcrEnabled = { caps.ocrEnabled },
                    isUrlFetchEnabled = { caps.urlFetchEnabled },
                    ocrEngine = MlKitOcrEngine(app),
                ),
                ImageLabelCapability(MlKitLabelEngine(app)),
                PaletteReconstructor(MlKitPaletteEngine(app)),
                BarcodeCapability(MlKitBarcodeEngine(app)),
                AsrReconstructor(
                    isAsrEnabled = { caps.asrEnabled },
                    models = models,
                    translation = translationService,
                    subtitleMode = { caps.subtitleMode },
                    blockAudioFileOf = { itemId, blockKey ->
                        try {
                            repo.blockArtifacts.get(itemId, blockKey, BlockArtifactKind.AUDIO_FILE)?.filePath
                        } catch (e: Exception) {
                            Log.e("AppGraph", "[DEGRADE] block_audio_lookup_failed item=$itemId", e)
                            null
                        }
                    },
                    docsDir = docsDir,
                ),
                DocumentNormalizeReconstructor(),
                BlockExtractAudioReconstructor(
                    docsDir = docsDir,
                    exporter = MediaAudioExportEngine(app),
                    prober = MediaAudioCodecProber(app),
                ),
                ClipReconstructor(
                    docsDir = docsDir,
                    trimmer = MediaClipTrimmer(app),
                    models = models,
                    isAsrEnabled = { caps.asrEnabled },
                    cacheDir = app.cacheDir.absolutePath,
                ),
                // T4.2b2 补挂（2026-11-23）：E2 漏件清账——translate 队列/块翻译 + analyze_text 降级形态
                TranslationReconstructor(service = translationService),
                TextAnalysisReconstructor(),
                PlaceholderReconstructor(),
            ),
        )
        consumer = QueueConsumer(repo, registry, handler, documentsDir = docsDir)
        gate = AiQueueGate(app, repo, consumer, AppLifecycleHub)
        gateRef = gate
        consumer.canProcess = { gate.inferenceAllowed }
        consumer.start()
        gate.init()

        // ⑦' W6-a 端侧异步消费（T4.15）：Pull=回前台拉一次+前台 30s 周期退后台停；
        // 登记 flutter.on_device.deferred.v1 同文件继承；正文指纹只读端口注入
        onDevice = com.zzh.goodshare.wiring.OnDeviceConsumer(app, repo, AppLifecycleHub)
        onDevice.start()

        // ⑧ 草稿端口（drafts 表生产实现；T4.11 三口 flush 消费）
        drafts = DbDraftStore(repo)

        // ⑨ 远程配置缓存装载（T4.6 update 域：口号/MCP instructions 热更消费面）
        RemoteConfigStore.load(File(docsDir))

        // ⑩ S3 备份编排（T5.3 补挂；main.dart BackupService.init 对位）——
        // prefs 五键经 PrefsPort 同文件 flutter. 前缀（C5 键位），tempDir=cacheDir 对位 getTemporaryDirectory
        backup = BackupService(repo, prefs, docsDir, app.cacheDir)
        backup.load()

        // 装配门卫先行：restoreIfNeeded→enable→subscriptions/engine lazy→McpEngineHost.engine
        // 会重入 init（T4.7 实录 StackOverflow——此前冷启 restore 必被双包占端口 bind 失败短路掩蔽），
        // initialized 先置 true 使重入幂等短路，restore 为装配完成后的末尾副作用
        initialized = true
        mcp.restoreIfNeeded() // 冷启动自动恢复 MCP 服务（上次开启过则重新拉起）
        Log.i("AppGraph", "组合根装配完成（docs=$docsDir）")
    }

    /** 分享事件入口（MainActivity onCreate/onNewIntent 双口调用）：后台串行处理，
     *  零载荷分享直接丢弃（Dart stream listen 空集跳过对位）。 */
    fun submitShare(medias: List<SharedPayload>) {
        if (medias.isEmpty()) return
        shareExecutor.execute { shareIntake.handle(medias) }
    }
}
