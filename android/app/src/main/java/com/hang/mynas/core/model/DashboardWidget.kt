package com.hang.mynas.core.model

/**
 * 首页功能小组件目录。每个小组件对应一个已有的功能模块，点击后直接跳转到该模块；
 * 显示开关与排列顺序由本机 AppSettingsStore 持久化，不影响 NAS 账号配置。
 */
enum class DashboardWidget(val section: WorkspaceSection) {
    MONITOR(WorkspaceSection.MONITOR),
    BACKUP(WorkspaceSection.BACKUP),
    FILES(WorkspaceSection.FILES),
    PHOTOS(WorkspaceSection.PHOTOS),
    DOWNLOADS(WorkspaceSection.DOWNLOADS),
    NAS_ADMIN(WorkspaceSection.NAS_ADMIN),
    SETTINGS(WorkspaceSection.SETTINGS),
    CHAT(WorkspaceSection.CHAT),
    CONTAINERS(WorkspaceSection.CONTAINERS),
    VMS(WorkspaceSection.VMS),
}

data class DashboardWidgetSetting(
    val widget: DashboardWidget,
    val enabled: Boolean,
)

private val DEFAULT_ENABLED_WIDGETS = setOf(
    DashboardWidget.MONITOR,
    DashboardWidget.BACKUP,
    DashboardWidget.FILES,
    DashboardWidget.PHOTOS,
    DashboardWidget.DOWNLOADS,
    DashboardWidget.NAS_ADMIN,
    DashboardWidget.SETTINGS,
)

/** 出厂顺序 + 默认开关：常用模块默认显示，其余模块由用户在编辑页开启。 */
val DEFAULT_DASHBOARD_WIDGET_SETTINGS: List<DashboardWidgetSetting> =
    DashboardWidget.entries.map { DashboardWidgetSetting(it, it in DEFAULT_ENABLED_WIDGETS) }

/** 把完整顺序与开关序列化为 "NAME:1,NAME:0,..."，保证关闭的小组件也能保留位置。 */
fun serializeDashboardWidgets(settings: List<DashboardWidgetSetting>): String =
    settings.joinToString(",") { "${it.widget.name}:${if (it.enabled) 1 else 0}" }

/** 反序列化并补齐新增/损坏项，始终返回完整且无重复的目录顺序。 */
fun parseDashboardWidgets(raw: String?): List<DashboardWidgetSetting> {
    val parsed = raw.orEmpty()
        .split(",")
        .mapNotNull { token ->
            val parts = token.trim().split(":")
            val widget = DashboardWidget.entries.firstOrNull { it.name == parts.firstOrNull() }
                ?: return@mapNotNull null
            DashboardWidgetSetting(widget, parts.getOrNull(1) != "0")
        }
        .distinctBy { it.widget }
    val defaults = DEFAULT_DASHBOARD_WIDGET_SETTINGS.associateBy { it.widget }
    val missing = DashboardWidget.entries
        .filter { widget -> parsed.none { it.widget == widget } }
        .mapNotNull { widget -> defaults[widget] }
    return (parsed + missing).ifEmpty { DEFAULT_DASHBOARD_WIDGET_SETTINGS }
}

/** 首页只渲染已开启的小组件，顺序与编辑页一致。 */
fun enabledDashboardWidgets(settings: List<DashboardWidgetSetting>): List<DashboardWidget> =
    settings.filter { it.enabled }.map { it.widget }

/** 规范化外部传入的编辑结果：过滤未知项、去重、补齐缺失项。 */
fun sanitizeDashboardWidgets(settings: List<DashboardWidgetSetting>): List<DashboardWidgetSetting> =
    parseDashboardWidgets(serializeDashboardWidgets(settings.distinctBy { it.widget }))
