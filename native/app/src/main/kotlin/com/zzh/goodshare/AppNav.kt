package com.zzh.goodshare

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.zzh.goodshare.ui.pages.DetailPage
import com.zzh.goodshare.ui.pages.HomeShell
import com.zzh.goodshare.ui.pages.MachineViewPage
import com.zzh.goodshare.ui.pages.McpPage
import com.zzh.goodshare.ui.pages.RecentDeletedPage
import com.zzh.goodshare.ui.pages.SearchPage
import com.zzh.goodshare.ui.pages.SettingsPage
import com.zzh.goodshare.ui.pages.TaskQueuePage
import com.zzh.goodshare.ui.pages.UpdatePage

/**
 * 导航路由表与 NavHost 骨架（behavior/e4-wiring.md §9）。
 *
 * 返回口径三落法（ui-design §3 冻结语义）：
 * ①路由页（detail/machine/mcp/search/update/taskQueue/recentDeleted/videoFull）无返回箭头——系统返回
 *   天然 pop；②状态层级视图（保险箱视图/工作区进入态）PopScope 接管=退上级状态不退 app
 *   （各页面节点消费）；③画布手势兜底 canPop:false（T4.14）。
 * Sheet/Dialog 关闭钮与速记收起箭头保留（语义非导航返回，例外口径）。
 */
object Routes {
    const val HOME = "home"
    const val DETAIL = "detail/{itemId}"
    const val MACHINE = "machine/{itemId}"
    const val MCP = "mcp"
    const val SETTINGS = "settings"
    const val UPDATE = "update"
    const val TASK_QUEUE = "taskQueue"
    const val RECENT_DELETED = "recentDeleted"
    const val ATTACH_MIGRATION = "attachMigration"
    const val SEARCH = "search"
    const val TEMPLATE_PREVIEW = "templatePreview"

    fun detail(itemId: String): String = "detail/$itemId"
    fun machine(itemId: String): String = "machine/$itemId"
}

/** 导航骨架（页面节点逐个落装；HOME 现挂 T4.1 组件走查样张，T4.3 替换为 HomeShell）。 */
@Composable
fun GoodshareNavHost(navController: NavHostController) {
    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeShell(onNavigate = navController::navigate)
        }
        composable(Routes.SEARCH) {
            SearchPage(onExit = { navController.popBackStack() })
        }
        composable(
            Routes.DETAIL,
            arguments = listOf(navArgument("itemId") { type = NavType.StringType }),
        ) { entry ->
            DetailPage(
                itemId = entry.arguments?.getString("itemId").orEmpty(),
                onNavigate = navController::navigate,
                onExit = { navController.popBackStack() },
            )
        }
        composable(
            Routes.MACHINE,
            arguments = listOf(navArgument("itemId") { type = NavType.StringType }),
        ) { entry ->
            MachineViewPage(itemId = entry.arguments?.getString("itemId").orEmpty())
        }
        composable(Routes.MCP) {
            McpPage(onExit = { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            // T4.6 落装：设置页真身（onNavigate → update/taskQueue/recentDeleted/attachMigration/mcp）
            SettingsPage(onNavigate = { navController.navigate(it) })
        }
        composable(Routes.UPDATE) {
            UpdatePage(onExit = { navController.popBackStack() })
        }
        composable(Routes.TASK_QUEUE) {
            TaskQueuePage(onExit = { navController.popBackStack() })
        }
        composable(Routes.RECENT_DELETED) {
            RecentDeletedPage(onExit = { navController.popBackStack() })
        }
        composable(Routes.ATTACH_MIGRATION) {
            com.zzh.goodshare.ui.capture.AttachMigrationPage(onExit = { navController.popBackStack() })
        }
        composable(Routes.TEMPLATE_PREVIEW) {
            com.zzh.goodshare.ui.pages.TemplatePreviewPage(onExit = { navController.popBackStack() })
        }
    }
}
