package edu.gdut.schedule.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import edu.gdut.schedule.BuildConfig
import edu.gdut.schedule.domain.CalendarSyncPrefs
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.GlasmioPreferenceEntry
import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MineScreen(
    uiState: AppUiState,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onLogin: () -> Unit,
    onSyncAll: () -> Unit,
    onRequestCalendarPermissionAndSync: () -> Unit,
    onClearCalendar: () -> Unit,
    onExportIcs: () -> Unit,
    onUpdateCalendarPrefs: ((CalendarSyncPrefs) -> CalendarSyncPrefs) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenPromotedSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenAutostartSettings: () -> Unit,
    onTestNotification: (String) -> Unit,
    onCancelTestNotifications: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenReleaseUrl: (String) -> Unit,
    onClearAllData: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val uiOpacity = uiState.store.backgroundSettings.uiOpacity
    val focus = uiState.focusStatus
    val cal = uiState.calendarStatus
    val calPrefs = uiState.store.calendarSyncPrefs
    val update = uiState.updateInfo
    var showClearConfirm by remember { mutableStateOf(false) }

    val lastSyncLabel = remember(uiState.store.fetchedAt) {
        uiState.store.fetchedAt?.let {
            SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(it))
        } ?: "尚未同步"
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            HeroPageHeader(
                title = "我的",
                subtitle = if (uiState.authenticated) "教务已认证 · 上次同步 $lastSyncLabel" else "未登录教务 · 本地离线模式",
                hasCustomWallpaper = uiState.hasCustomBackground,
            )
        }

        item(key = "account") {
            FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(
                                text = if (uiState.authenticated) "广工教务会话有效" else "未登录教务系统",
                                style = GlasmioTheme.typography.titleMedium,
                                color = colors.content,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text("上次同步：$lastSyncLabel", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                        }
                        StatusPill(
                            text = if (uiState.isSyncing) "同步中…" else if (uiState.authenticated) "已认证" else "未登录",
                            containerColor = if (uiState.authenticated) Color(0x2210B981) else colors.secondaryContent.copy(alpha = 0.14f),
                            contentColor = if (uiState.authenticated) Color(0xFF059669) else colors.secondaryContent,
                        )
                    }
                    if (uiState.syncError.isNotEmpty()) {
                        Text(uiState.syncError, style = GlasmioTheme.typography.bodySmall, color = colors.destructive)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        FastActionButton(onClick = onLogin, modifier = Modifier.weight(1f)) {
                            Text(if (uiState.authenticated) "切换 / 重登" else "登录教务系统")
                        }
                        FastActionButton(onClick = onSyncAll, prominent = true, modifier = Modifier.weight(1f)) {
                            Text(if (uiState.isSyncing) "同步中…" else "全量同步")
                        }
                    }
                }
            }
        }

        item(key = "calendar") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassSectionTitle("系统日历联动与 .ics 导出")
                GlasmioGroupedList {
                    GlasmioSwitchPreference(
                        title = { Text("同步课程安排") },
                        checked = calPrefs.includeCourses,
                        onCheckedChange = { c -> onUpdateCalendarPrefs { it.copy(includeCourses = c) } },
                        showTopSeparator = false,
                    )
                    GlasmioSwitchPreference(
                        title = { Text("同步考试安排") },
                        checked = calPrefs.includeExams,
                        onCheckedChange = { c -> onUpdateCalendarPrefs { it.copy(includeExams = c) } },
                    )
                    GlasmioSwitchPreference(
                        title = { Text("同步待办 DDL") },
                        checked = calPrefs.includeTasks,
                        onCheckedChange = { c -> onUpdateCalendarPrefs { it.copy(includeTasks = c) } },
                    )
                    GlasmioSwitchPreference(
                        title = { Text("日历接管后自动去重 App 原生提醒") },
                        description = "开启系统日历同步时避免双重弹窗",
                        checked = calPrefs.dedupNativeWhenCalendar,
                        onCheckedChange = { c -> onUpdateCalendarPrefs { it.copy(dedupNativeWhenCalendar = c) } },
                    )
                }
                FrostedContentCard(cornerRadius = 20.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (cal.hasPermission) {
                                "目标日历：${cal.targetCalendarName.ifEmpty { "默认日历" }} · 已同步 ${cal.syncedCourseCount} 课 / ${cal.syncedExamCount} 考 / ${cal.syncedTaskCount} 事项"
                            } else {
                                "尚未授予系统日历读写权限，点击下方按钮授权并同步。"
                            },
                            style = GlasmioTheme.typography.bodySmall,
                            color = colors.secondaryContent,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            FastActionButton(onClick = onRequestCalendarPermissionAndSync, prominent = true, modifier = Modifier.weight(1f)) {
                                Text(if (uiState.calendarSyncing) "同步中…" else "同步到系统日历")
                            }
                            FastActionButton(onClick = onExportIcs, modifier = Modifier.weight(1f)) {
                                Text("导出 .ics")
                            }
                        }
                        if (cal.syncedCourseCount + cal.syncedExamCount + cal.syncedTaskCount > 0 || cal.autoSyncEnabled) {
                            FastActionButton(onClick = onClearCalendar, destructive = true, modifier = Modifier.fillMaxWidth()) {
                                Text("清除已同步系统日历日程")
                            }
                        }
                    }
                }
            }
        }

        item(key = "island") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassSectionTitle("超级岛 / 流体云与后台权限向导")
                FrostedContentCard(cornerRadius = 20.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(focus.deviceLabel.ifEmpty { "系统实时通知状态" }, style = GlasmioTheme.typography.titleSmall, color = colors.content)
                            StatusPill(
                                text = if (focus.ready) "实时岛就绪" else focus.conclusionLabel.ifEmpty { "待配置" },
                                containerColor = if (focus.ready) Color(0x2210B981) else Color(0x22F59E0B),
                                contentColor = if (focus.ready) Color(0xFF059669) else Color(0xFFD97706),
                            )
                        }
                        if (focus.notice.isNotEmpty()) {
                            Text(focus.notice, style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                        }
                    }
                }
                GlasmioGroupedList {
                    PermissionRow("1. 通知与提醒渠道", focus.notifications && focus.channelEnabled, onOpenNotificationSettings, showTopSeparator = false)
                    PermissionRow("2. 精确闹钟权限", focus.exactAlarmAllowed, onOpenExactAlarmSettings)
                    PermissionRow("3. 电池无限制放行", focus.batteryUnrestricted, onOpenBatterySettings)
                    PermissionRow("4. 厂商自启动 / 后台保护", true, onOpenAutostartSettings, actionText = "去设置")
                    if (focus.supported) {
                        val islandOk = focus.focusAllowed || focus.promotedAllowed == true
                        PermissionRow("5. 实时通知 / 焦点通知授权", islandOk, onOpenPromotedSettings)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FastActionButton(onClick = { onTestNotification("course") }, modifier = Modifier.weight(1f)) { Text("测上课") }
                    FastActionButton(onClick = { onTestNotification("exam") }, modifier = Modifier.weight(1f)) { Text("测考试") }
                    FastActionButton(onClick = { onTestNotification("course-day") }, modifier = Modifier.weight(1f)) { Text("测明日") }
                    FastActionButton(onClick = onCancelTestNotifications) { Text("清除") }
                }
            }
        }

        item(key = "update") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionTitle("在线检查更新（强制 SHA-256 + 签名校验）")
                FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column {
                            Text("当前版本 v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", style = GlasmioTheme.typography.titleSmall, color = colors.content)
                            Text(
                                text = when {
                                    uiState.updateChecking -> "正在检查更新…"
                                    update?.hasUpdate == true -> "发现新版本 v${update.latestVersionName}（${update.source}）"
                                    update?.ok == true -> "已是最新版本（${update.source}）"
                                    else -> "点击下方按钮检查 GitHub Release 新版本"
                                },
                                style = GlasmioTheme.typography.bodySmall,
                                color = if (update?.hasUpdate == true) colors.accent else colors.secondaryContent,
                            )
                        }

                        if (update?.hasUpdate == true && update.notes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                update.notes.take(4).forEach { note ->
                                    Text("• $note", style = GlasmioTheme.typography.bodySmall, color = colors.content)
                                }
                            }
                        }

                        if (uiState.updateDownloading) {
                            Text("${uiState.updateStatusText} (${uiState.updateProgress}%)", style = GlasmioTheme.typography.bodySmall, color = colors.accent)
                            FastActionButton(onClick = onCancelUpdateDownload, destructive = true, modifier = Modifier.fillMaxWidth()) {
                                Text("取消下载")
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FastActionButton(onClick = onCheckUpdate, modifier = Modifier.weight(1f)) {
                                    Text(if (uiState.updateChecking) "检查中…" else "检查更新")
                                }
                                if (uiState.updateReadyToInstall) {
                                    FastActionButton(onClick = onInstallUpdate, prominent = true, modifier = Modifier.weight(1f)) {
                                        Text("立即安装")
                                    }
                                } else if (update?.hasUpdate == true) {
                                    FastActionButton(onClick = onDownloadUpdate, prominent = true, modifier = Modifier.weight(1f)) {
                                        Text("安全下载更新")
                                    }
                                }
                            }
                            if (update?.hasUpdate == true) {
                                Text(
                                    text = "在浏览器打开 GitHub Release 页面",
                                    style = GlasmioTheme.typography.labelMedium,
                                    color = colors.accent,
                                    modifier = Modifier.clickable { onOpenReleaseUrl(update.releaseUrl) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "danger-zone") {
            GlasmioGroupedList {
                GlasmioPreferenceEntry(
                    title = { Text("清除全部本地数据", color = colors.destructive, fontWeight = FontWeight.Medium) },
                    description = "清空课表、考试、DDL、成绩、背景与登录 Cookie",
                    onClick = { showClearConfirm = true },
                    showTopSeparator = false,
                )
            }
        }

        item(key = "footer-spacer") { Spacer(Modifier.height(8.dp)) }
    }

    GlasmioAlertDialog(
        visible = showClearConfirm,
        onDismissRequest = { showClearConfirm = false },
        title = "清空全部本地数据？",
        message = "此操作将删除本机保存的所有课表、自定义课程、考试、DDL、成绩与背景，同时注销教务会话和清空小组件。",
        buttons = listOf(
            GlasmioAlertButtonSpec("取消", { showClearConfirm = false }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("确认清空", {
                showClearConfirm = false
                onClearAllData()
            }, GlasmioAlertButtonRole.Destructive),
        ),
    )
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onClick: () -> Unit,
    actionText: String? = null,
    showTopSeparator: Boolean = true,
) {
    val colors = GlasmioTheme.colors
    GlasmioPreferenceEntry(
        title = { Text(title) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(
                    text = actionText ?: if (granted) "已开启" else "去开启",
                    containerColor = if (granted && actionText == null) Color(0x2210B981) else colors.accent.copy(alpha = 0.14f),
                    contentColor = if (granted && actionText == null) Color(0xFF059669) else colors.accent,
                )
                SfIcon("chevron.right", null, size = 14.dp, tint = colors.secondaryContent)
            }
        },
        onClick = onClick,
        showTopSeparator = showTopSeparator,
    )
}
