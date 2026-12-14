package edu.gdut.schedule.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import edu.gdut.schedule.domain.GradeDomain
import edu.gdut.schedule.domain.GradeNatureFilter
import edu.gdut.schedule.domain.GradeRecord
import edu.gdut.schedule.domain.GradeSortOrder
import edu.gdut.schedule.domain.SemesterGradeGroup
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import java.util.Locale

private val SPLIT_COLORS = mapOf(
    "usual" to Color(0xFF3B82F6),
    "lab" to Color(0xFF10B981),
    "mid" to Color(0xFFF59E0B),
    "final" to Color(0xFF8B5CF6),
)

private val FILTER_ITEMS = listOf(
    GradeNatureFilter.ALL to "全部",
    GradeNatureFilter.REQUIRED to "必修",
    GradeNatureFilter.ELECTIVE to "选修",
)

private val SORT_ITEMS = listOf(
    GradeSortOrder.DEFAULT to "默认顺序",
    GradeSortOrder.SCORE_DESC to "分数 高→低",
    GradeSortOrder.SCORE_ASC to "分数 低→高",
)

private const val ALL_TERMS_KEY = "__ALL__"

@Composable
fun GradesScreen(
    uiState: AppUiState,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onSelectFilter: (GradeNatureFilter) -> Unit,
    onSelectSort: (GradeSortOrder) -> Unit,
) {
    val colors = GlasmioTheme.colors
    val isDark = colors.isDark
    val uiOpacity = uiState.store.backgroundSettings.uiOpacity
    val summary = uiState.gradeSummary

    var selectedTermKey by remember(summary.semesters) {
        mutableStateOf(summary.semesters.firstOrNull()?.key ?: ALL_TERMS_KEY)
    }
    var searchQuery by remember { mutableStateOf("") }

    val activeTerm = remember(summary.semesters, selectedTermKey) {
        if (selectedTermKey == ALL_TERMS_KEY) null
        else summary.semesters.firstOrNull { it.key == selectedTermKey }
            ?: summary.semesters.firstOrNull()
    }

    val trendPoints = remember(summary.semesters) {
        summary.semesters
            .filter { it.gpa != null }
            .sortedBy { it.sortKey }
            .takeLast(8)
    }

    val displayedGrades = remember(summary.semesters, activeTerm, selectedTermKey, uiState.gradeSort, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val raw = if (selectedTermKey == ALL_TERMS_KEY || q.isNotEmpty()) {
            summary.semesters.flatMap { it.grades }
        } else {
            activeTerm?.grades.orEmpty()
        }
        val filtered = if (q.isEmpty()) raw else raw.filter { g ->
            g.course.lowercase(Locale.ROOT).contains(q) ||
                g.teacher.lowercase(Locale.ROOT).contains(q) ||
                g.courseCode.lowercase(Locale.ROOT).contains(q) ||
                g.termName.lowercase(Locale.ROOT).contains(q)
        }
        GradeDomain.sortSemesterGrades(filtered, uiState.gradeSort)
    }

    val showTermBadgeOnCards = selectedTermKey == ALL_TERMS_KEY || searchQuery.isNotBlank()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header", contentType = "header") {
            val subText = if (summary.courseCount > 0) {
                "${summary.courseCount} 门已出分 · 累计 GPA ${GradeDomain.formatGradeGpa(summary.cumulative.gpa)}"
            } else {
                "支持全学期查分与卷面分项明细"
            }
            HeroPageHeader(
                title = "成绩单",
                subtitle = subText,
                hasCustomWallpaper = uiState.hasCustomBackground,
            ) {
                GlasmioIconButton(onClick = { if (uiState.authenticated) onRefresh() else onLogin() }) {
                    SpinningRefreshIcon(isSyncing = uiState.isSyncing, contentDescription = "刷新成绩")
                }
            }
        }

        item(key = "filter", contentType = "segment") {
            GlasmioSegmentedControl(
                items = FILTER_ITEMS,
                selected = uiState.gradeFilter,
                onSelected = onSelectFilter,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(key = "hero-gpa", contentType = "hero") {
            FrostedContentCard(cornerRadius = 26.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = when (uiState.gradeFilter) {
                            GradeNatureFilter.ALL -> "累计加权绩点"
                            GradeNatureFilter.REQUIRED -> "必修加权绩点"
                            GradeNatureFilter.ELECTIVE -> "选修加权绩点"
                        },
                        style = GlasmioTheme.typography.labelMedium,
                        color = colors.secondaryContent,
                    )
                    Text(
                        text = GradeDomain.formatGradeGpa(summary.cumulative.gpa),
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.content,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatColumn("计入绩点学分", GradeDomain.formatGradeCredit(summary.cumulative.credits), Modifier.weight(1f))
                        StatColumn("课程数", "${summary.courseCount}", Modifier.weight(1f))
                        StatColumn("含卷面明细", "${summary.detailCount}", Modifier.weight(1f))
                    }
                }
            }
        }

        if (trendPoints.size >= 2) {
            item(key = "gpa-trend", contentType = "chart") {
                GpaTrendChartCard(
                    points = trendPoints,
                    uiOpacity = uiOpacity,
                )
            }
        }

        if (summary.semesters.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(if (uiState.authenticated) "暂无符合筛选条件的成绩" else "登录教务系统查询全学期成绩", style = GlasmioTheme.typography.titleMedium, color = colors.content)
                        Text("自动分页拉取历年成绩并关联查卷明细，支持未评教提前查分兜底。", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                        FastActionButton(
                            onClick = { if (uiState.authenticated) onRefresh() else onLogin() },
                            prominent = true,
                        ) {
                            Text(if (uiState.authenticated) "立即同步" else "前往登录")
                        }
                    }
                }
            }
        } else {
            // Instant course search bar
            item(key = "search", contentType = "search") {
                FrostedContentCard(cornerRadius = 18.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SfIcon("magnifyingglass", "搜索", size = 16.dp, tint = colors.secondaryContent)
                        GlasmioTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "搜索课程名、教师或课程号…",
                            modifier = Modifier.weight(1f),
                        )
                        if (searchQuery.isNotEmpty()) {
                            Text(
                                text = "清空",
                                fontSize = 12.sp,
                                color = colors.accent,
                                modifier = Modifier
                                    .clickable { searchQuery = "" }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Semester selector strip (with "全部学期" option first)
            item(key = "semester-tabs", contentType = "tabs") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = ALL_TERMS_KEY) {
                        val selected = selectedTermKey == ALL_TERMS_KEY
                        Box(
                            modifier = Modifier
                                .clip(ContinuousRoundedRectangle(999.dp))
                                .background(
                                    if (selected) colors.accent
                                    else if (isDark) Color(0x991A202E) else Color(0xCCF0F4FA)
                                )
                                .clickable { selectedTermKey = ALL_TERMS_KEY }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = "全部学期",
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else colors.content,
                                maxLines = 1,
                            )
                        }
                    }
                    items(summary.semesters, key = { it.key }) { term ->
                        val selected = selectedTermKey == term.key
                        Box(
                            modifier = Modifier
                                .clip(ContinuousRoundedRectangle(999.dp))
                                .background(
                                    if (selected) colors.accent
                                    else if (isDark) Color(0x991A202E) else Color(0xCCF0F4FA)
                                )
                                .clickable { selectedTermKey = term.key }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = term.name.replace(" 学年 ", " "),
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else colors.content,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            item(key = "sort", contentType = "segment") {
                GlasmioSegmentedControl(
                    items = SORT_ITEMS,
                    selected = uiState.gradeSort,
                    onSelected = onSelectSort,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (activeTerm != null && searchQuery.isBlank()) {
                item(key = "term-summary-${activeTerm.key}", contentType = "term-summary") {
                    FrostedContentCard(cornerRadius = 20.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(activeTerm.name, style = GlasmioTheme.typography.titleMedium, color = colors.content, fontWeight = FontWeight.SemiBold)
                                Text("共 ${activeTerm.courseCount} 门 · ${GradeDomain.formatGradeCredit(activeTerm.totalCredits)} 学分", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(GradeDomain.formatGradeGpa(activeTerm.gpa), style = GlasmioTheme.typography.headlineSmall, color = colors.accent, fontWeight = FontWeight.Bold)
                                Text("学期 GPA", style = GlasmioTheme.typography.labelSmall, color = colors.secondaryContent)
                            }
                        }
                    }
                }
            } else if (searchQuery.isNotBlank()) {
                item(key = "search-count") {
                    Text(
                        text = "全学期匹配结果 (${displayedGrades.size} 门)",
                        style = GlasmioTheme.typography.labelMedium,
                        color = colors.secondaryContent,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            if (displayedGrades.isEmpty()) {
                item(key = "no-match") {
                    FrostedContentCard(cornerRadius = 20.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "未找到匹配的课程成绩",
                            style = GlasmioTheme.typography.bodyMedium,
                            color = colors.secondaryContent,
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = displayedGrades,
                    key = { idx, g -> "${g.termCode}-${g.courseCode}-${g.course}-${g.studyMode}-$idx" },
                    contentType = { _, _ -> "grade" },
                ) { _, grade ->
                    GradeCardItem(
                        grade = grade,
                        uiOpacity = uiOpacity,
                        showTermBadge = showTermBadgeOnCards,
                    )
                }
            }
        }
    }
}

@Composable
private fun GpaTrendChartCard(
    points: List<SemesterGradeGroup>,
    uiOpacity: Int,
) {
    val colors = GlasmioTheme.colors
    val accent = colors.accent
    val gridColor = colors.separator.copy(alpha = 0.25f)
    val values = remember(points) { points.map { (it.gpa ?: 0.0).toFloat() } }
    val minVal = remember(values) { ((values.minOrNull() ?: 0f) - 0.35f).coerceAtLeast(0f) }
    val maxVal = remember(values) { ((values.maxOrNull() ?: 4.0f) + 0.25f).coerceAtLeast(minVal + 0.5f) }

    FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("学期 GPA 趋势", style = GlasmioTheme.typography.titleSmall, color = colors.content, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "最高 ${String.format(Locale.US, "%.2f", values.maxOrNull() ?: 0f)}",
                    style = GlasmioTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // Values row above chart
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                points.forEach { term ->
                    Text(
                        text = String.format(Locale.US, "%.2f", term.gpa ?: 0.0),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                val n = values.size
                if (n < 2) return@Canvas
                val span = (maxVal - minVal).coerceAtLeast(0.1f)
                val stepX = size.width / (n - 1).toFloat()

                // 3 subtle horizontal reference lines
                for (i in 0..2) {
                    val y = size.height * (i / 2f)
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }

                val coords = values.mapIndexed { idx, v ->
                    val x = idx * stepX
                    val ratio = ((v - minVal) / span).coerceIn(0f, 1f)
                    val y = size.height * (1f - ratio)
                    Offset(x, y)
                }

                val fillPath = Path().apply {
                    moveTo(coords.first().x, size.height)
                    coords.forEach { lineTo(it.x, it.y) }
                    lineTo(coords.last().x, size.height)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(accent.copy(alpha = 0.28f), accent.copy(alpha = 0.02f))
                    ),
                )

                val strokePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        val prev = coords[i - 1]
                        val cur = coords[i]
                        val midX = (prev.x + cur.x) / 2f
                        cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                    }
                }
                drawPath(
                    path = strokePath,
                    color = accent,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )

                coords.forEach { pt ->
                    drawCircle(color = Color.White, radius = 4.2.dp.toPx(), center = pt)
                    drawCircle(color = accent, radius = 2.8.dp.toPx(), center = pt)
                }
            }

            // Short semester labels under chart
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                points.forEach { term ->
                    val shortLabel = remember(term.code, term.label) {
                        if (term.code.length == 6) {
                            val yr = term.code.substring(2, 4)
                            val suffix = if (term.code.endsWith("01")) "秋" else "春"
                            "$yr$suffix"
                        } else term.label.take(4)
                    }
                    Text(
                        text = shortLabel,
                        fontSize = 10.sp,
                        color = colors.secondaryContent,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatColumn(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = GlasmioTheme.colors
    Column(modifier = modifier) {
        Text(value, style = GlasmioTheme.typography.titleLarge, color = colors.content, fontWeight = FontWeight.Bold)
        Text(label, style = GlasmioTheme.typography.labelSmall, color = colors.secondaryContent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GradeCardItem(
    grade: GradeRecord,
    uiOpacity: Int,
    showTermBadge: Boolean,
) {
    val colors = GlasmioTheme.colors
    val nature = remember(grade) { GradeDomain.gradeNature(grade) }
    val natureLabel = when (nature) {
        "required" -> "必修"
        "elective" -> "选修"
        else -> grade.studyMode.ifEmpty { "" }
    }
    val ineffective = remember(grade) { !GradeDomain.isGradeEffective(grade) }
    val scoreNum = remember(grade.score) { grade.score.toDoubleOrNull() }
    val scoreColor = when {
        grade.gpa != null && grade.gpa == 0.0 -> colors.destructive
        scoreNum != null && scoreNum < 60.0 -> colors.destructive
        (scoreNum != null && scoreNum >= 90.0) || grade.score == "优秀" -> Color(0xFF10B981)
        (scoreNum != null && scoreNum >= 80.0) || grade.score == "良好" -> colors.accent
        else -> colors.content
    }

    FrostedContentCard(cornerRadius = 20.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(grade.course, style = GlasmioTheme.typography.titleMedium, color = colors.content, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (showTermBadge && grade.termName.isNotEmpty()) {
                            StatusPill(
                                grade.termName.replace(" 学年 ", " "),
                                colors.secondaryContent.copy(alpha = 0.14f),
                                colors.secondaryContent,
                            )
                        }
                        if (natureLabel.isNotEmpty()) {
                            StatusPill(
                                natureLabel,
                                if (nature == "required") colors.accent.copy(alpha = 0.14f) else Color(0x2210B981),
                                if (nature == "required") colors.accent else Color(0xFF059669),
                            )
                        }
                        if (grade.creditText.isNotEmpty()) {
                            Text("${grade.creditText} 学分", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                        }
                        if (grade.scoreSource == "apply") {
                            StatusPill("查卷补回", Color(0x24F59E0B), Color(0xFFD97706))
                        } else if (grade.scoreSource == "estimated") {
                            StatusPill("分项推算", Color(0x248B5CF6), Color(0xFF7C3AED))
                        }
                        if (ineffective) {
                            StatusPill("未生效", colors.secondaryContent.copy(alpha = 0.15f), colors.secondaryContent)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = grade.score.ifEmpty { "待出分" },
                        style = GlasmioTheme.typography.headlineSmall,
                        color = scoreColor,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (grade.gpaText.isNotEmpty()) {
                            "${if (grade.gpaEstimated) "参考" else ""}绩点 ${grade.gpaText}"
                        } else "不计绩点",
                        style = GlasmioTheme.typography.labelSmall,
                        color = colors.secondaryContent,
                    )
                }
            }

            if (grade.splits.isNotEmpty()) {
                val totalWeight = grade.splits.sumOf { (it.ratio ?: 0.0).coerceAtLeast(0.0) }
                if (totalWeight > 0.0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(ContinuousRoundedRectangle(999.dp)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        grade.splits.forEach { sp ->
                            val w = ((sp.ratio ?: 0.0) / totalWeight).toFloat().coerceAtLeast(0.05f)
                            Box(
                                Modifier
                                    .weight(w)
                                    .height(6.dp)
                                    .background(SPLIT_COLORS[sp.key] ?: colors.accent)
                            )
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    grade.splits.forEach { sp ->
                        val ratioStr = sp.ratio?.let { " (${it.toInt()}%)" }.orEmpty()
                        val dotColor = SPLIT_COLORS[sp.key] ?: colors.accent
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = "${sp.label} ${sp.score}$ratioStr",
                                fontSize = 11.sp,
                                color = colors.secondaryContent,
                            )
                        }
                    }
                }
            }

            if (grade.teacher.isNotEmpty() || grade.publishedAt.isNotEmpty()) {
                Text(
                    text = listOf(
                        if (grade.teacher.isNotEmpty()) "录入：${grade.teacher}" else "",
                        grade.publishedAt,
                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                    fontSize = 11.sp,
                    color = colors.secondaryContent.copy(alpha = 0.85f),
                )
            }
        }
    }
}
