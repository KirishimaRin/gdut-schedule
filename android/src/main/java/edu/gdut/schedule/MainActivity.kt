package edu.gdut.schedule

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import edu.gdut.schedule.domain.ThemeMode
import edu.gdut.schedule.ui.AgendaScreen
import edu.gdut.schedule.ui.AppBackgroundLayer
import edu.gdut.schedule.ui.AppViewModel
import edu.gdut.schedule.ui.FastActionButton
import edu.gdut.schedule.ui.FastIconResolver
import edu.gdut.schedule.ui.GlassToastOverlay
import edu.gdut.schedule.ui.GradesScreen
import edu.gdut.schedule.ui.GroupedFormSection
import edu.gdut.schedule.ui.LabeledFormDivider
import edu.gdut.schedule.ui.MainTab
import edu.gdut.schedule.ui.MineScreen
import edu.gdut.schedule.ui.PersonalizeScreen
import edu.gdut.schedule.ui.ScheduleScreen
import edu.gdut.schedule.ui.SheetBodyColumn
import edu.gdut.schedule.ui.copyTextToClipboard
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioBottomSheet
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioSheetToolbarButton
import io.github.neoruaa.glasmio.ui.GlasmioSheetTopToolbar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()
    private var pendingInstallAfterPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (NativeBridge.consumeInstallNonce(intent)) {
            triggerUpdateInstall()
        }

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (uiState.store.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val bg = uiState.store.backgroundSettings
            val appearance = remember(bg.uiOpacity) {
                GlassAppearance(
                    liquidGlassEnabled = true,
                    adaptiveColorScheme = false,
                    glassDiffusion = (bg.uiOpacity / 100f).coerceIn(0f, 1f),
                )
            }

            // Hoisted scroll states preserve each tab's position without Crossfade double-rendering
            val scheduleScrollState = rememberScrollState()
            val agendaListState = rememberLazyListState()
            val gradesListState = rememberLazyListState()
            val personalizeListState = rememberLazyListState()
            val mineListState = rememberLazyListState()

            val loginLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == RESULT_OK) {
                    val cookie = result.data?.getStringExtra(LoginActivity.EXTRA_SESSION_COOKIE)
                    viewModel.onLoginSucceeded(cookie)
                }
            }

            val appBgPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                if (uri != null) viewModel.importAppBackground(uri)
            }

            val widgetBgPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                if (uri != null) viewModel.importWidgetBackground(uri)
            }

            val icsCreator = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("text/calendar")
            ) { uri ->
                if (uri != null) exportIcsToUri(uri)
            }

            val calendarPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val ok = grants[Manifest.permission.READ_CALENDAR] == true &&
                    grants[Manifest.permission.WRITE_CALENDAR] == true
                if (ok) viewModel.syncToSystemCalendar(autoSync = true)
                else viewModel.showToast("未授予系统日历读写权限")
            }

            val notifPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { _ ->
                viewModel.onAppResume()
            }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            LaunchedEffect(uiState.needLoginEvent) {
                if (uiState.needLoginEvent > 0) {
                    val intent = Intent(this@MainActivity, LoginActivity::class.java)
                        .putExtra(LoginActivity.EXTRA_DARK_THEME, isDark)
                    loginLauncher.launch(intent)
                }
            }

            val launchLogin = remember(isDark) {
                {
                    val intent = Intent(this@MainActivity, LoginActivity::class.java)
                        .putExtra(LoginActivity.EXTRA_DARK_THEME, isDark)
                    loginLauncher.launch(intent)
                }
            }

            val onCopyText = remember {
                { label: String, text: String ->
                    copyTextToClipboard(this@MainActivity, label, text)
                    viewModel.showToast("已复制$label")
                }
            }

            GlasmioTheme(isDark = isDark, appearance = appearance) {
                GlasmioIconProvider(FastIconResolver) {
                GlasmioBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    sampledContent = {
                        AppBackgroundLayer(
                            settings = bg,
                            hasCustomFile = uiState.hasCustomBackground,
                            isDark = isDark,
                        )
                    },
                    overlayContent = {
                        val haptics = LocalHapticFeedback.current
                        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val screenPadding = remember(topInset, bottomInset) {
                            PaddingValues(
                                top = topInset + 8.dp,
                                bottom = bottomInset + 108.dp,
                            )
                        }

                        Box(Modifier.fillMaxSize()) {
                            when (uiState.selectedTab) {
                                MainTab.SCHEDULE -> ScheduleScreen(
                                    uiState = uiState,
                                    contentPadding = screenPadding,
                                    scrollState = scheduleScrollState,
                                    onRefresh = { viewModel.syncAll() },
                                    onLogin = launchLogin,
                                    onSelectWeek = viewModel::selectWeek,
                                    onSwitchSemester = viewModel::switchSemester,
                                    onSetWeekendMode = viewModel::setWeekendMode,
                                    onHideSchoolCourse = viewModel::hideSchoolCourseOccurrence,
                                    onSaveCustomRule = viewModel::saveCustomCourseRule,
                                    onDeleteCustomRule = viewModel::deleteCustomCourseRule,
                                    onExcludeCustomDate = viewModel::excludeCustomCourseDate,
                                    onRescheduleCourse = viewModel::rescheduleCourse,
                                    onRestoreHidden = viewModel::restoreHiddenSchoolEntry,
                                    onRestoreAllHidden = viewModel::restoreAllHiddenSchoolEntries,
                                    onOpenExamsTab = viewModel::openExamFromSchedule,
                                    onOpenTasksTab = viewModel::openTasksFromSchedule,
                                    onCopyText = onCopyText,
                                )

                                MainTab.AGENDA -> AgendaScreen(
                                    uiState = uiState,
                                    contentPadding = screenPadding,
                                    listState = agendaListState,
                                    onSelectSubTab = viewModel::selectAgendaSubTab,
                                    onRefresh = { viewModel.syncAll() },
                                    onSaveCustomExam = viewModel::saveCustomExam,
                                    onDeleteCustomExam = viewModel::deleteCustomExam,
                                    onSaveTask = viewModel::saveTask,
                                    onToggleTaskDone = viewModel::toggleTaskDone,
                                    onDeleteTask = viewModel::deleteTask,
                                    onTogglePinTask = viewModel::togglePinTaskToIsland,
                                    onCopyText = onCopyText,
                                )

                                MainTab.GRADES -> GradesScreen(
                                    uiState = uiState,
                                    contentPadding = screenPadding,
                                    listState = gradesListState,
                                    onRefresh = { viewModel.syncAll() },
                                    onLogin = launchLogin,
                                    onSelectFilter = viewModel::setGradeFilter,
                                    onSelectSort = viewModel::setGradeSort,
                                )

                                MainTab.PERSONALIZE -> PersonalizeScreen(
                                    uiState = uiState,
                                    contentPadding = screenPadding,
                                    listState = personalizeListState,
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onPickAppBackground = {
                                        appBgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                                    },
                                    onPreviewBackground = viewModel::previewBackgroundSettings,
                                    onCommitBackground = viewModel::commitBackgroundSettings,
                                    onResetAppBackground = viewModel::resetAppBackground,
                                    onUpdateReminders = viewModel::updateReminderSettings,
                                    onPickWidgetBackground = {
                                        widgetBgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    onUpdateWidgetAppearance = viewModel::updateWidgetAppearance,
                                    onClearWidgetBackground = viewModel::clearWidgetBackground,
                                )

                                MainTab.MINE -> MineScreen(
                                    uiState = uiState,
                                    contentPadding = screenPadding,
                                    listState = mineListState,
                                    onLogin = launchLogin,
                                    onSyncAll = { viewModel.syncAll() },
                                    onRequestCalendarPermissionAndSync = {
                                        if (NativeBridge.hasCalendarPermissions(this@MainActivity)) {
                                            viewModel.syncToSystemCalendar(autoSync = true)
                                        } else {
                                            calendarPermissionLauncher.launch(
                                                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                                            )
                                        }
                                    },
                                    onClearCalendar = viewModel::clearSystemCalendar,
                                    onExportIcs = { icsCreator.launch("gdut-schedule-${uiState.store.semester}.ics") },
                                    onUpdateCalendarPrefs = viewModel::updateCalendarPrefs,
                                    onOpenNotificationSettings = { NativeBridge.openNotificationSettings(this@MainActivity) },
                                    onOpenPromotedSettings = { NativeBridge.openPromotedSettings(this@MainActivity) },
                                    onOpenExactAlarmSettings = { NativeBridge.openExactAlarmSettings(this@MainActivity) },
                                    onOpenBatterySettings = { NativeBridge.openBatterySettings(this@MainActivity) },
                                    onOpenAutostartSettings = { NativeBridge.openAutostartSettings(this@MainActivity) },
                                    onTestNotification = { scene ->
                                        val ok = NativeBridge.showTestNotification(this@MainActivity, scene)
                                        viewModel.showToast(if (ok) "已发送测试实时通知" else "请先开启通知权限")
                                    },
                                    onCancelTestNotifications = {
                                        NativeBridge.cancelTestNotifications(this@MainActivity)
                                        viewModel.showToast("已清除测试通知")
                                    },
                                    onCheckUpdate = { viewModel.checkForUpdate(silent = false) },
                                    onDownloadUpdate = viewModel::startUpdateDownload,
                                    onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                                    onInstallUpdate = { triggerUpdateInstall() },
                                    onOpenReleaseUrl = ::openTrustedHttpsUrl,
                                    onClearAllData = viewModel::clearAllLocalData,
                                )
                            }

                            // Floating Liquid Glass Bottom Navigation Bar
                            val tabs = remember(uiState.selectedTab) { buildMainTabItems(uiState.selectedTab) }
                            val compactProgress = remember { mutableFloatStateOf(0f) }
                            GlasmioNavigationBar(
                                items = tabs,
                                selectedKey = uiState.selectedTab,
                                onSelected = { tab ->
                                    if (tab != uiState.selectedTab) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    viewModel.selectTab(tab)
                                },
                                onExpand = {},
                                compactProgress = compactProgress,
                                compactSize = 56.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = bottomInset + 10.dp),
                            )

                            // Floating Glass Toast
                            GlassToastOverlay(
                                message = uiState.toastMessage,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = topInset + 12.dp),
                            )

                            // First-run minimalist welcome onboarding sheet (1 screen, never interrupts returning users)
                            val showOnboarding = uiState.loaded &&
                                !uiState.store.onboardingSeen &&
                                !uiState.authenticated &&
                                uiState.visibleCourses.isEmpty()
                            GlasmioBottomSheet(
                                visible = showOnboarding,
                                fitContent = true,
                                onDismissRequest = viewModel::dismissOnboarding,
                                topBar = {
                                    GlasmioSheetTopToolbar(
                                        title = "欢迎使用广工课表",
                                        actions = {
                                            GlasmioSheetToolbarButton(onClick = viewModel::dismissOnboarding) {
                                                SfIcon("xmark", "跳过")
                                            }
                                        },
                                    )
                                },
                            ) {
                                SheetBodyColumn(scrollable = true, verticalSpacing = 12.dp) {
                                    Text(
                                        text = "原生 Liquid Glass 重构版 · 账号密码仅在广工官方统一认证页提交，本地零密码留存。",
                                        style = GlasmioTheme.typography.bodySmall,
                                        color = GlasmioTheme.colors.secondaryContent,
                                    )
                                    GroupedFormSection {
                                        OnboardingTipRow("calendar", "跟手切周 & 点空格加课/调课", "左右滑切周次，点空白格速加课程，点课程卡片一键调课。")
                                        LabeledFormDivider()
                                        OnboardingTipRow("clock.fill", "7 款桌面小组件 + 超级岛实时提醒", "支持小米/OPPO/vivo 与 Android 16 实况通知及系统日历联动。")
                                        LabeledFormDivider()
                                        OnboardingTipRow("sparkles", "自定义图片 / 短视频液态玻璃", "在「外观」页导入相册照片或 10 秒短视频，支持实时裁切预览。")
                                    }
                                    FastActionButton(
                                        onClick = {
                                            viewModel.dismissOnboarding()
                                            launchLogin()
                                        },
                                        prominent = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("登录广工教务同步课表")
                                    }
                                    FastActionButton(
                                        onClick = viewModel::dismissOnboarding,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("先逛逛")
                                    }
                                }
                            }

                            // Post-sync Diff Summary Sheet
                            val diff = uiState.syncDiff
                            GlasmioBottomSheet(
                                visible = diff != null && diff.hasChanges,
                                fitContent = true,
                                onDismissRequest = viewModel::dismissSyncDiff,
                                topBar = {
                                    GlasmioSheetTopToolbar(
                                        title = "同步发现新动态",
                                        actions = {
                                            GlasmioSheetToolbarButton(onClick = viewModel::dismissSyncDiff) {
                                                SfIcon("xmark", "关闭")
                                            }
                                        },
                                    )
                                },
                            ) {
                                if (diff != null) {
                                    SheetBodyColumn(scrollable = true) {
                                        if (diff.addedExams.isNotEmpty()) {
                                            Text(
                                                "新增考试安排 (${diff.addedExams.size})",
                                                style = GlasmioTheme.typography.titleSmall,
                                                color = GlasmioTheme.colors.content,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            diff.addedExams.take(5).forEach { e ->
                                                Text(
                                                    "• ${e.course} · ${e.dateLabel} ${e.time}",
                                                    style = GlasmioTheme.typography.bodySmall,
                                                    color = GlasmioTheme.colors.secondaryContent,
                                                )
                                            }
                                            FastActionButton(
                                                onClick = {
                                                    viewModel.dismissSyncDiff()
                                                    viewModel.openExamFromSchedule()
                                                },
                                                prominent = true,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("查看考试日程") }
                                        }
                                        if (diff.addedGrades.isNotEmpty()) {
                                            Text(
                                                "新出 / 更新成绩 (${diff.addedGrades.size})",
                                                style = GlasmioTheme.typography.titleSmall,
                                                color = GlasmioTheme.colors.content,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            diff.addedGrades.take(6).forEach { g ->
                                                Text(
                                                    "• ${g.course}：${g.score}（绩点 ${g.gpaText.ifEmpty { "—" }}）",
                                                    style = GlasmioTheme.typography.bodySmall,
                                                    color = GlasmioTheme.colors.secondaryContent,
                                                )
                                            }
                                            FastActionButton(
                                                onClick = {
                                                    viewModel.dismissSyncDiff()
                                                    viewModel.selectTab(MainTab.GRADES)
                                                },
                                                prominent = true,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("前往成绩单") }
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (NativeBridge.consumeInstallNonce(intent)) {
            triggerUpdateInstall()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResume()
        if (pendingInstallAfterPermission && packageManager.canRequestPackageInstalls()) {
            pendingInstallAfterPermission = false
            triggerUpdateInstall()
        }
    }

    private fun triggerUpdateInstall() {
        val state = NativeBridge.launchUpdateInstaller(this)
        when (state) {
            "need_install_permission" -> {
                pendingInstallAfterPermission = true
                viewModel.showToast("请允许本应用安装未知来源更新包")
            }
            "launched" -> Unit
            else -> viewModel.showToast("未找到可安装的更新包")
        }
    }

    private fun openTrustedHttpsUrl(rawUrl: String) {
        if (!rawUrl.startsWith("https://github.com/")) {
            viewModel.showToast("仅允许打开 GitHub 官方页面")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            viewModel.showToast("无法打开浏览器")
        }
    }

    private fun exportIcsToUri(uri: Uri) {
        lifecycleScope.launch {
            try {
                val ics = withContext(Dispatchers.Default) { viewModel.buildIcsContent() }
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(ics.toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    } ?: error("无法写入目标文件")
                }
                viewModel.showToast("已成功导出 .ics 日历文件")
            } catch (e: Exception) {
                viewModel.showToast(e.message ?: "导出失败")
            }
        }
    }
}

private fun buildMainTabItems(selected: MainTab): List<GlasmioTabItem<MainTab>> = listOf(
    GlasmioTabItem(MainTab.SCHEDULE, MainTab.SCHEDULE.title, if (selected == MainTab.SCHEDULE) SfSymbol.HouseFilled else SfSymbol.House),
    GlasmioTabItem(MainTab.AGENDA, MainTab.AGENDA.title, if (selected == MainTab.AGENDA) SfSymbol.ClockFilled else SfSymbol.Clock),
    GlasmioTabItem(MainTab.GRADES, MainTab.GRADES.title, if (selected == MainTab.GRADES) SfSymbol.StarFilled else SfSymbol.Star),
    GlasmioTabItem(MainTab.PERSONALIZE, MainTab.PERSONALIZE.title, SfSymbol.Sparkles),
    GlasmioTabItem(MainTab.MINE, MainTab.MINE.title, SfSymbol.PersonFilled),
)

@Composable
private fun OnboardingTipRow(icon: String, title: String, desc: String) {
    val colors = GlasmioTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SfIcon(icon, null, size = 20.dp, tint = colors.accent)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = GlasmioTheme.typography.titleSmall, color = colors.content, fontWeight = FontWeight.SemiBold)
            Text(desc, style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
        }
    }
}
