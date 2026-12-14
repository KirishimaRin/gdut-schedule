package edu.gdut.schedule.ui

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import edu.gdut.schedule.domain.BackgroundSettings
import edu.gdut.schedule.domain.ReminderSettings
import edu.gdut.schedule.domain.ThemeMode
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import kotlin.math.roundToInt

private val WIDGET_NAMES = listOf(
    "今日课表 (2×2)",
    "待办 DDL (2×2)",
    "今明课表 (2×4)",
    "今明·DDL 三栏 (2×4)",
    "全景课表 (3×4)",
    "周课表网格 (4×4)",
    "每日课表概览 (4×4)",
)

private val THEME_ITEMS = listOf(
    ThemeMode.SYSTEM to "跟随系统",
    ThemeMode.LIGHT to "浅色",
    ThemeMode.DARK to "深色",
)

@Composable
fun PersonalizeScreen(
    uiState: AppUiState,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onPickAppBackground: () -> Unit,
    onPreviewBackground: ((BackgroundSettings) -> BackgroundSettings) -> Unit,
    onCommitBackground: () -> Unit,
    onResetAppBackground: () -> Unit,
    onUpdateReminders: (ReminderSettings) -> Unit,
    onPickWidgetBackground: () -> Unit,
    onUpdateWidgetAppearance: (Int, Int, Int, Int, Int) -> Unit,
    onClearWidgetBackground: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val bg = uiState.store.backgroundSettings
    val rem = uiState.store.reminderSettings
    val widget = uiState.widgetAppearance

    // Local draft states so slider drags NEVER trigger disk I/O or widget refreshes until release!
    var leadDraft by remember(rem.leadMinutes) { mutableIntStateOf(rem.leadMinutes) }
    var examLeadDraft by remember(rem.examLeadMinutes) { mutableIntStateOf(rem.examLeadMinutes) }
    var afterStartDraft by remember(rem.afterStartMinutes) { mutableIntStateOf(rem.afterStartMinutes) }
    var dailyDisplayDraft by remember(rem.dailyDisplayMinutes) { mutableIntStateOf(rem.dailyDisplayMinutes) }
    var dailyTimeDraft by remember(rem.dailyReminderTime) { mutableStateOf(rem.dailyReminderTime) }

    var wOpacity by remember(widget.bgOpacity) { mutableIntStateOf(widget.bgOpacity) }
    var wScrim by remember(widget.scrimAlpha) { mutableIntStateOf(widget.scrimAlpha) }
    var wScale by remember(widget.scalePercent) { mutableIntStateOf(widget.scalePercent) }
    var wOffsetX by remember(widget.offsetX) { mutableIntStateOf(widget.offsetX) }
    var wOffsetY by remember(widget.offsetY) { mutableIntStateOf(widget.offsetY) }
    var showRemoveBgConfirm by remember { mutableStateOf(false) }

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
            val modeLabel = when (uiState.store.themeMode) {
                ThemeMode.SYSTEM -> "跟随系统"
                ThemeMode.LIGHT -> "浅色外观"
                ThemeMode.DARK -> "深色外观"
            }
            val bgLabel = when (bg.type) {
                "image" -> "自定义图片背景"
                "video" -> "自定义短视频背景"
                else -> "默认环境渐变"
            }
            HeroPageHeader(
                title = "自定义外观",
                subtitle = "$modeLabel · $bgLabel",
                hasCustomWallpaper = uiState.hasCustomBackground,
            )
        }

        item(key = "theme") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionTitle("深浅色外观")
                GlasmioSegmentedControl(
                    items = THEME_ITEMS,
                    selected = uiState.store.themeMode,
                    onSelected = onSetThemeMode,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "app-bg") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionTitle("全 App 液态玻璃与自定义背景")
                FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = bg.uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        WallpaperMiniPreview(
                            settings = bg,
                            hasCustomFile = uiState.hasCustomBackground,
                            isDark = colors.isDark,
                        )
                        Column {
                            Text(
                                text = when (bg.type) {
                                    "image" -> "自定义图片：${bg.displayName}"
                                    "video" -> "自定义视频：${bg.displayName}"
                                    else -> "默认 Liquid Glass 环境渐变"
                                },
                                style = GlasmioTheme.typography.titleSmall,
                                color = colors.content,
                            )
                            Text("支持相册图片或 10 秒内短视频，实时光学折射采样。", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            FastActionButton(onClick = onPickAppBackground, prominent = true, modifier = Modifier.weight(1f)) {
                                Text("选择图片 / 短视频")
                            }
                            if (bg.type != "default") {
                                FastActionButton(
                                    onClick = { showRemoveBgConfirm = true },
                                    destructive = true,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("移除背景")
                                }
                            }
                        }

                        SliderSettingRow(
                            label = "卡片与玻璃不透明度",
                            valueText = "${bg.uiOpacity}%",
                            value = bg.uiOpacity.toFloat(),
                            range = 0f..100f,
                            onChange = { v -> onPreviewBackground { it.copy(uiOpacity = v.roundToInt()) } },
                            onFinish = onCommitBackground,
                        )

                        if (bg.type != "default") {
                            SliderSettingRow(
                                label = "背景缩放",
                                valueText = "${bg.scale.roundToInt()}%",
                                value = bg.scale,
                                range = 100f..250f,
                                onChange = { v -> onPreviewBackground { it.copy(scale = v) } },
                                onFinish = onCommitBackground,
                            )
                            SliderSettingRow(
                                label = "水平偏移",
                                valueText = "${bg.offsetX.roundToInt()}%",
                                value = bg.offsetX,
                                range = -100f..100f,
                                onChange = { v -> onPreviewBackground { it.copy(offsetX = v) } },
                                onFinish = onCommitBackground,
                            )
                            SliderSettingRow(
                                label = "垂直偏移",
                                valueText = "${bg.offsetY.roundToInt()}%",
                                value = bg.offsetY,
                                range = -100f..100f,
                                onChange = { v -> onPreviewBackground { it.copy(offsetY = v) } },
                                onFinish = onCommitBackground,
                            )
                        }

                        val paramsModified = bg.uiOpacity != 70 ||
                            bg.scale.roundToInt() != 100 ||
                            bg.offsetX.roundToInt() != 0 ||
                            bg.offsetY.roundToInt() != 0
                        if (paramsModified) {
                            FastActionButton(
                                onClick = {
                                    onPreviewBackground {
                                        it.copy(uiOpacity = 70, scale = 100f, offsetX = 0f, offsetY = 0f)
                                    }
                                    onCommitBackground()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("重置调节参数（保留当前背景）")
                            }
                        }
                    }
                }
            }
        }

        item(key = "reminders") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionTitle("提醒节奏配置")
                FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = bg.uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SliderSettingRow(
                            label = "上课前提醒",
                            valueText = if (leadDraft == 0) "开课时" else "提前 $leadDraft 分钟",
                            value = leadDraft.toFloat(),
                            range = 0f..60f,
                            onChange = { leadDraft = it.roundToInt() },
                            onFinish = { onUpdateReminders(rem.copy(leadMinutes = leadDraft)) },
                        )
                        SliderSettingRow(
                            label = "考试前提醒",
                            valueText = if (examLeadDraft == 0) "开考时" else "提前 $examLeadDraft 分钟",
                            value = examLeadDraft.toFloat(),
                            range = 0f..60f,
                            onChange = { examLeadDraft = it.roundToInt() },
                            onFinish = { onUpdateReminders(rem.copy(examLeadMinutes = examLeadDraft)) },
                        )
                        SliderSettingRow(
                            label = "开课后保留实时岛",
                            valueText = "$afterStartDraft 分钟",
                            value = afterStartDraft.toFloat(),
                            range = 0f..15f,
                            onChange = { afterStartDraft = it.roundToInt() },
                            onFinish = { onUpdateReminders(rem.copy(afterStartMinutes = afterStartDraft)) },
                        )
                        SliderSettingRow(
                            label = "次日课表摘要展示时长",
                            valueText = "$dailyDisplayDraft 分钟",
                            value = dailyDisplayDraft.toFloat(),
                            range = 1f..30f,
                            onChange = { dailyDisplayDraft = it.roundToInt() },
                            onFinish = { onUpdateReminders(rem.copy(dailyDisplayMinutes = dailyDisplayDraft)) },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GlasmioTextField(
                                value = dailyTimeDraft,
                                onValueChange = { dailyTimeDraft = it },
                                placeholder = "晚间次日提醒时间 如 18:00",
                                modifier = Modifier.weight(1f),
                            )
                            FastActionButton(
                                onClick = {
                                    if (Regex("""^\d{1,2}:\d{2}$""").matches(dailyTimeDraft.trim())) {
                                        onUpdateReminders(rem.copy(dailyReminderTime = dailyTimeDraft.trim()))
                                    }
                                },
                                prominent = true,
                            ) {
                                Text("应用")
                            }
                        }
                    }
                }
            }
        }

        item(key = "widgets") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionTitle("7 款原生桌面小组件外观")
                FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = bg.uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = if (widget.hasImage) "已启用自定义小组件背景图（同步全部 7 款组件）" else "当前使用默认自适应卡片背景",
                            style = GlasmioTheme.typography.bodySmall,
                            color = colors.secondaryContent,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            FastActionButton(onClick = onPickWidgetBackground, prominent = true, modifier = Modifier.weight(1f)) {
                                Text("选择小组件背景图")
                            }
                            if (widget.hasImage) {
                                FastActionButton(onClick = onClearWidgetBackground, destructive = true, modifier = Modifier.weight(1f)) {
                                    Text("移除背景图")
                                }
                            }
                        }

                        SliderSettingRow("小组件背景不透明度", "$wOpacity%", wOpacity.toFloat(), 0f..100f, onChange = { wOpacity = it.roundToInt() })
                        SliderSettingRow("遮罩可读性浓度", "$wScrim%", wScrim.toFloat(), 0f..85f, onChange = { wScrim = it.roundToInt() })
                        if (widget.hasImage) {
                            SliderSettingRow("裁切缩放", "$wScale%", wScale.toFloat(), 100f..250f, onChange = { wScale = it.roundToInt() })
                            SliderSettingRow("裁切水平偏移", "$wOffsetX%", wOffsetX.toFloat(), -100f..100f, onChange = { wOffsetX = it.roundToInt() })
                            SliderSettingRow("裁切垂直偏移", "$wOffsetY%", wOffsetY.toFloat(), -100f..100f, onChange = { wOffsetY = it.roundToInt() })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            FastActionButton(
                                onClick = {
                                    wOpacity = 88
                                    wScrim = 24
                                    wScale = 100
                                    wOffsetX = 0
                                    wOffsetY = 0
                                    onUpdateWidgetAppearance(88, 24, 100, 0, 0)
                                },
                                modifier = Modifier.weight(0.9f),
                            ) {
                                Text("重置参数")
                            }
                            FastActionButton(
                                onClick = { onUpdateWidgetAppearance(wOpacity, wScrim, wScale, wOffsetX, wOffsetY) },
                                prominent = true,
                                modifier = Modifier.weight(1.4f),
                            ) {
                                Text("应用并刷新小组件")
                            }
                        }

                        GlasmioGroupedList {
                            WIDGET_NAMES.forEach { name ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(name, style = GlasmioTheme.typography.bodySmall, color = colors.content)
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "footer-spacer") { Spacer(Modifier.height(8.dp)) }
    }

    GlasmioAlertDialog(
        visible = showRemoveBgConfirm,
        onDismissRequest = { showRemoveBgConfirm = false },
        title = "移除自定义背景？",
        message = "将清除当前自定义图片/短视频并恢复默认 Liquid Glass 环境渐变。如只想还原缩放与不透明度，请使用「重置调节参数」。",
        buttons = listOf(
            GlasmioAlertButtonSpec("取消", { showRemoveBgConfirm = false }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("确认移除", {
                showRemoveBgConfirm = false
                onResetAppBackground()
            }, GlasmioAlertButtonRole.Destructive),
        ),
    )
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinish: (() -> Unit)? = null,
) {
    val colors = GlasmioTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = GlasmioTheme.typography.bodyMedium, color = colors.content)
            Text(valueText, style = GlasmioTheme.typography.labelLarge, color = colors.accent, fontWeight = FontWeight.SemiBold)
        }
        GlasmioSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinish,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
