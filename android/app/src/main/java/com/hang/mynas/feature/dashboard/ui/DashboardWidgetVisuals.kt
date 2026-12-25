package com.hang.mynas.feature.dashboard.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.hang.mynas.R
import com.hang.mynas.core.model.DashboardWidget

internal fun dashboardWidgetIcon(widget: DashboardWidget): ImageVector = when (widget) {
    DashboardWidget.MONITOR -> Icons.Outlined.MonitorHeart
    DashboardWidget.BACKUP -> Icons.Outlined.Backup
    DashboardWidget.FILES -> Icons.Outlined.Folder
    DashboardWidget.PHOTOS -> Icons.Outlined.PhotoLibrary
    DashboardWidget.DOWNLOADS -> Icons.Outlined.Download
    DashboardWidget.NAS_ADMIN -> Icons.Outlined.Storage
    DashboardWidget.SETTINGS -> Icons.Outlined.Settings
    DashboardWidget.CHAT -> Icons.Outlined.ChatBubbleOutline
    DashboardWidget.CONTAINERS -> Icons.Outlined.Inventory2
    DashboardWidget.VMS -> Icons.Outlined.Computer
}

internal fun dashboardWidgetColor(widget: DashboardWidget): Color = when (widget) {
    DashboardWidget.MONITOR -> Color(0xFF0A84FF)
    DashboardWidget.BACKUP -> Color(0xFF00A8B5)
    DashboardWidget.FILES -> Color(0xFF0A84FF)
    DashboardWidget.PHOTOS -> Color(0xFFFF4F79)
    DashboardWidget.DOWNLOADS -> Color(0xFF5856D6)
    DashboardWidget.NAS_ADMIN -> Color(0xFFD9820B)
    DashboardWidget.SETTINGS -> Color(0xFF64748B)
    DashboardWidget.CHAT -> Color(0xFF1E8E4E)
    DashboardWidget.CONTAINERS -> Color(0xFF00A8B5)
    DashboardWidget.VMS -> Color(0xFF8B5CF6)
}

@Composable
internal fun dashboardWidgetTitle(widget: DashboardWidget): String = when (widget) {
    DashboardWidget.MONITOR -> stringResource(R.string.nav_monitor)
    DashboardWidget.BACKUP -> stringResource(R.string.nav_backup)
    DashboardWidget.FILES -> stringResource(R.string.nav_files)
    DashboardWidget.PHOTOS -> stringResource(R.string.nav_photos)
    DashboardWidget.DOWNLOADS -> stringResource(R.string.nav_downloads)
    DashboardWidget.NAS_ADMIN -> stringResource(R.string.nav_nas_admin)
    DashboardWidget.SETTINGS -> stringResource(R.string.nav_settings)
    DashboardWidget.CHAT -> stringResource(R.string.nav_chat)
    DashboardWidget.CONTAINERS -> stringResource(R.string.nav_containers)
    DashboardWidget.VMS -> stringResource(R.string.nav_vms)
}

@Composable
internal fun dashboardWidgetDescription(widget: DashboardWidget): String = when (widget) {
    DashboardWidget.MONITOR -> stringResource(R.string.settings_monitor_desc)
    DashboardWidget.BACKUP -> stringResource(R.string.dash_widget_backup_desc)
    DashboardWidget.FILES -> stringResource(R.string.settings_files_desc)
    DashboardWidget.PHOTOS -> stringResource(R.string.settings_photos_desc)
    DashboardWidget.DOWNLOADS -> stringResource(R.string.settings_downloads_desc)
    DashboardWidget.NAS_ADMIN -> stringResource(R.string.settings_nas_admin_desc)
    DashboardWidget.SETTINGS -> stringResource(R.string.dash_widget_settings_desc)
    DashboardWidget.CHAT -> stringResource(R.string.settings_chat_desc)
    DashboardWidget.CONTAINERS -> stringResource(R.string.settings_containers_desc)
    DashboardWidget.VMS -> stringResource(R.string.settings_vms_desc)
}
