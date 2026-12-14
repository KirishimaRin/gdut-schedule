package edu.gdut.schedule.data

import android.content.Context
import android.content.SharedPreferences
import edu.gdut.schedule.domain.CourseOccurrence
import edu.gdut.schedule.domain.ExamDomain
import edu.gdut.schedule.domain.ExamRecord
import edu.gdut.schedule.domain.GradeDomain
import edu.gdut.schedule.domain.GradeRecord
import edu.gdut.schedule.domain.ScheduleDomain
import edu.gdut.schedule.domain.WeekAnchor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Coroutine-native GDUT educational system HTTP client.
 * Reuses session cookies captured by LoginActivity's WebView without ever storing credentials.
 */
object GdutEduClient {
    const val BASE_URL = "https://jxfw.gdut.edu.cn"
    private const val API_PREFIX = "$BASE_URL/xsgrkbcx!getKbRq.action?xnxqdm="
    private const val WEEK_PAGE_PREFIX = "$BASE_URL/xsgrkbcx!getXsgrbkList.action?xnxqdm="
    private const val EXAM_API = "$BASE_URL/xsksap!getDataList.action"
    private const val GRADE_API = "$BASE_URL/xskccjxx!getDataList.action"
    private const val GRADE_DETAIL_API = "$BASE_URL/xscjsq!getCjDataList.action"
    private const val MAX_RESPONSE_CHARS = 10_000_000
    const val SESSION_EXPIRED_MESSAGE = "登录已过期，获取最新数据请重新登录"

    private val DEFAULT_WEEK_REGEX = Regex("""var\s+val\s*=\s*''\s*\|\|\s*'(\d{1,2})'""")
    private val SEMESTER_REGEX = Regex("""^\d{6}$""")
    private const val PREF_NAME = "gdut_auth_cookie_store"
    private const val KEY_COOKIE = "jxfw_cookie"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var cachedCookie: String = ""

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    prefs = sp
                    cachedCookie = sp.getString(KEY_COOKIE, "").orEmpty()
                }
            }
        }
    }

    fun setSessionCookie(cookieHeader: String) {
        val cleaned = cookieHeader.trim()
        cachedCookie = cleaned
        prefs?.edit()?.putString(KEY_COOKIE, cleaned)?.apply()
    }

    fun getSessionCookie(): String = cachedCookie

    fun hasSessionCookie(): Boolean = cachedCookie.isNotBlank()

    suspend fun clearSessionCookies() = withContext(Dispatchers.IO) {
        cachedCookie = ""
        prefs?.edit()?.remove(KEY_COOKIE)?.apply()
    }

    data class TimetableFetchResult(
        val semester: String,
        val courses: List<CourseOccurrence>,
        val anchor: WeekAnchor?,
        val currentWeek: Int?,
    )

    suspend fun fetchTimetable(semester: String): TimetableFetchResult = withContext(Dispatchers.IO) {
        val safeSem = if (SEMESTER_REGEX.matches(semester)) semester else ScheduleDomain.detectDefaultSemester()
        val (fullText, weekNumber) = coroutineScope {
            val fullDef = async { requestGet("$API_PREFIX$safeSem") }
            val weekDef = async { resolveCurrentWeek(safeSem) }
            fullDef.await() to weekDef.await()
        }
        val calendarText = requestGet("$API_PREFIX$safeSem&zc=$weekNumber")
        val merged = ScheduleDomain.mergeSemesterWithWeek(fullText, calendarText)
        val courses = ScheduleDomain.normalizeCourses(merged.records)
        val anchorMonday = ScheduleDomain.getWeekAnchor(merged.calendarRows)
        val effectiveWeek = if (merged.week > 0) merged.week else weekNumber
        val anchor = if (anchorMonday != null && effectiveWeek > 0) {
            WeekAnchor(effectiveWeek, anchorMonday)
        } else null
        val detectedWeek = ScheduleDomain.detectCurrentWeek(courses, LocalDate.now(), anchor)
            ?: effectiveWeek.takeIf { it > 0 }
        TimetableFetchResult(
            semester = safeSem,
            courses = courses,
            anchor = anchor,
            currentWeek = detectedWeek,
        )
    }

    suspend fun fetchExams(semester: String): List<ExamRecord> = withContext(Dispatchers.IO) {
        val safeSem = if (SEMESTER_REGEX.matches(semester)) semester else ScheduleDomain.detectDefaultSemester()
        val rows = JSONArray()
        var total = -1
        for (page in 1..20) {
            val response = requestPost(
                EXAM_API,
                "xnxqdm=$safeSem&page=$page&rows=50&sort=ksrq&order=asc",
            )
            val pageData = parseJsonObjectResponse(response)
            val reportedTotal = pageData.optInt("total", -1)
            if (reportedTotal >= 0) total = reportedTotal
            val pageRows = pageData.optJSONArray("rows")
            val pageCount = pageRows?.length() ?: 0
            for (i in 0 until pageCount) {
                rows.put(pageRows!!.get(i))
            }
            if (pageCount == 0) break
            if (total >= 0 && rows.length() >= total) break
            if (total < 0 && pageCount < 50) break
        }
        val wrapped = JSONObject().put("rows", rows).put("total", if (total >= 0) total else rows.length())
        ExamDomain.parseExamResponse(wrapped.toString())
    }

    suspend fun fetchGrades(): List<GradeRecord> = withContext(Dispatchers.IO) {
        val rows = JSONArray()
        var total = -1
        val queryCandidates = listOf("cjdm" to 500, "xnxqdm" to 500, "xf" to 500, "xf" to 50)
        var activeSort = queryCandidates[0].first
        var activePageSize = queryCandidates[0].second
        var mainError: Exception? = null

        try {
            for (page in 1..200) {
                val pageData: JSONObject = if (page == 1) {
                    var found: JSONObject? = null
                    var lastErr: Exception? = null
                    for ((sortKey, reqSize) in queryCandidates) {
                        try {
                            val response = requestPost(
                                GRADE_API,
                                "xnxqdm=&jhlxdm=&page=$page&rows=$reqSize&sort=$sortKey&order=desc",
                            )
                            val parsed = parseJsonObjectResponse(response)
                            if (parsed.optJSONArray("rows") == null) {
                                lastErr = IllegalStateException("成绩接口未返回 rows 列表")
                                continue
                            }
                            found = parsed
                            activeSort = sortKey
                            activePageSize = reqSize
                            break
                        } catch (e: Exception) {
                            lastErr = e
                            val msg = e.message.orEmpty()
                            if (msg.contains("登录") || msg.contains("过期") || msg.contains("认证")) throw e
                        }
                    }
                    found ?: throw (lastErr ?: IllegalStateException("成绩请求失败"))
                } else {
                    val response = requestPost(
                        GRADE_API,
                        "xnxqdm=&jhlxdm=&page=$page&rows=$activePageSize&sort=$activeSort&order=desc",
                    )
                    parseJsonObjectResponse(response)
                }

                val reportedTotal = pageData.optInt("total", -1)
                if (reportedTotal >= 0) total = reportedTotal
                val pageRows = pageData.optJSONArray("rows")
                val pageCount = pageRows?.length() ?: 0
                for (i in 0 until pageCount) rows.put(pageRows!!.get(i))
                if (pageCount == 0) break
                if (total >= 0 && rows.length() >= total) break
                if (total < 0 && pageCount < min(activePageSize, 50)) break
            }
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("登录") || msg.contains("过期") || msg.contains("认证")) throw e
            mainError = e
        }

        mergeGradeSplitDetails(rows)
        if (rows.length() == 0 && mainError != null) throw mainError

        val wrapped = JSONObject()
            .put("rows", rows)
            .put("total", max(if (total >= 0) total else rows.length(), rows.length()))
        GradeDomain.parseGradeResponse(wrapped.toString()).grades
    }

    private fun mergeGradeSplitDetails(gradeRows: JSONArray): Int {
        var addedCount = 0
        try {
            val detailRows = JSONArray()
            var total = -1
            var pageSize = 500
            for (page in 1..50) {
                val pageData: JSONObject = if (page == 1) {
                    var found: JSONObject? = null
                    for (reqSize in intArrayOf(500, 100)) {
                        try {
                            val response = requestPost(
                                GRADE_DETAIL_API,
                                "xnxqdm=&page=1&rows=$reqSize&sort=cjdm&order=desc",
                                "$BASE_URL/xscjsq!cjsqCjList.action",
                            )
                            val parsed = parseJsonObjectResponse(response)
                            if (parsed.optJSONArray("rows") != null) {
                                found = parsed
                                pageSize = reqSize
                                break
                            }
                        } catch (_: Exception) {
                        }
                    }
                    found ?: return 0
                } else {
                    val response = requestPost(
                        GRADE_DETAIL_API,
                        "xnxqdm=&page=$page&rows=$pageSize&sort=cjdm&order=desc",
                        "$BASE_URL/xscjsq!cjsqCjList.action",
                    )
                    parseJsonObjectResponse(response)
                }

                val reportedTotal = pageData.optInt("total", -1)
                if (reportedTotal >= 0) total = reportedTotal
                val pageRows = pageData.optJSONArray("rows")
                val pageCount = pageRows?.length() ?: 0
                for (i in 0 until pageCount) detailRows.put(pageRows!!.get(i))
                if (pageCount == 0) break
                if (total >= 0 && detailRows.length() >= total) break
                if (total < 0 && pageCount < min(pageSize, 50)) break
            }
            if (detailRows.length() == 0) return 0

            val byCode = HashMap<String, Int>()
            val byCourse = HashMap<String, Int>()
            for (i in 0 until detailRows.length()) {
                val detail = detailRows.optJSONObject(i) ?: continue
                val cjdm = detail.optString("cjdm", "").trim()
                if (cjdm.isNotEmpty() && cjdm !in byCode) byCode[cjdm] = i
                val fallback = "${detail.optString("xnxqdm", "").trim()}|${detail.optString("kcbh", "").trim()}|${detail.optString("kcmc", "").trim()}"
                if (fallback != "||" && fallback !in byCourse) byCourse[fallback] = i
            }

            val matched = HashSet<Int>()
            val splitKeys = arrayOf("cj1", "bl1", "cj2", "bl2", "cj3", "bl3", "cj4", "bl4", "lcjteaxm", "cjsj")
            val backfillKeys = arrayOf("xf", "zxs", "ksxzmc", "xnxqmc", "cjbzmc")
            val initialCount = gradeRows.length()

            for (i in 0 until initialCount) {
                val row = gradeRows.optJSONObject(i) ?: continue
                val cjdm = row.optString("cjdm", "").trim()
                val matchIdx = (if (cjdm.isNotEmpty()) byCode[cjdm] else null)
                    ?: byCourse["${row.optString("xnxqdm", "").trim()}|${row.optString("kcbh", "").trim()}|${row.optString("kcmc", "").trim()}"]
                    ?: continue
                matched.add(matchIdx)
                val match = detailRows.optJSONObject(matchIdx) ?: continue
                for (key in splitKeys + backfillKeys) {
                    val v = match.optString(key, "").trim()
                    if (v.isNotEmpty() && row.optString(key, "").trim().isEmpty()) {
                        row.put(key, v)
                    }
                }
                val mainScore = row.optString("zcj", "").trim()
                val detailScore = match.optString("zcj", "").trim()
                if (GradeDomain.isHiddenGradeScore(mainScore)) {
                    row.put("cjjd", "")
                    if (!GradeDomain.isHiddenGradeScore(detailScore)) {
                        row.put("zcj", detailScore)
                        row.put("_scoreSource", "apply")
                    }
                }
            }

            for (i in 0 until detailRows.length()) {
                if (i in matched) continue
                val detail = detailRows.optJSONObject(i) ?: continue
                if (detail.optString("kcmc", "").trim().isEmpty()) continue
                val clone = JSONObject(detail.toString())
                if (!GradeDomain.isHiddenGradeScore(clone.optString("zcj", ""))) {
                    clone.put("_scoreSource", "apply")
                }
                gradeRows.put(clone)
                addedCount += 1
            }
        } catch (_: Exception) {
        }
        return addedCount
    }

    private fun resolveCurrentWeek(semester: String): Int {
        try {
            val page = requestGet("$WEEK_PAGE_PREFIX$semester")
            val m = DEFAULT_WEEK_REGEX.find(page)
            if (m != null) return m.groupValues[1].toInt()
        } catch (_: Exception) {
        }
        val baseMon = ScheduleDomain.fallbackSemesterStartMonday(semester)
        val todayMon = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val diffDays = ChronoUnit.DAYS.between(baseMon, todayMon)
        val week = floor(diffDays / 7.0).toInt() + 1
        return week.coerceIn(1, 20)
    }

    private fun isHtmlResponse(response: String?): Boolean {
        val trimmed = response?.removePrefix("\uFEFF")?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("<")) return true
        val lower = trimmed.take(256).lowercase(Locale.ROOT)
        return lower.contains("<!doctype") || lower.contains("<html")
    }

    private fun parseJsonObjectResponse(response: String): JSONObject {
        if (isHtmlResponse(response)) throw IllegalStateException(SESSION_EXPIRED_MESSAGE)
        return try {
            JSONObject(response.removePrefix("\uFEFF").trim())
        } catch (_: Exception) {
            throw IllegalStateException(SESSION_EXPIRED_MESSAGE)
        }
    }

    private fun requestGet(address: String): String = request(address, "GET", null, null)

    private fun requestPost(address: String, body: String, referer: String? = null): String =
        request(address, "POST", body, referer)

    private fun request(address: String, initialMethod: String, initialBody: String?, referer: String?): String {
        var cookie = getSessionCookie()
        if (cookie.isEmpty()) throw IllegalStateException(SESSION_EXPIRED_MESSAGE)

        var currentUrl = address
        var method = initialMethod
        var currentBody = initialBody

        for (hop in 0 until 5) {
            val target = URL(currentUrl)
            if (!"https".equals(target.protocol, true) || !"jxfw.gdut.edu.cn".equals(target.host, true)) {
                throw IllegalStateException(SESSION_EXPIRED_MESSAGE)
            }
            val conn = target.openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.requestMethod = method
                conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
                conn.setRequestProperty("Cookie", cookie)
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                if (!referer.isNullOrEmpty()) conn.setRequestProperty("Referer", referer)
                conn.instanceFollowRedirects = false
                if (method == "POST") {
                    val payload = (currentBody ?: "").toByteArray(StandardCharsets.UTF_8)
                    conn.doOutput = true
                    conn.setFixedLengthStreamingMode(payload.size)
                    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    conn.outputStream.use { it.write(payload) }
                }

                val status = conn.responseCode
                val updatedCookie = mergeResponseCookies(cookie, conn)
                if (updatedCookie != cookie) {
                    cookie = updatedCookie
                    setSessionCookie(updatedCookie)
                }
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException(SESSION_EXPIRED_MESSAGE)
                    val resolved = URL(target, loc)
                    if (!"https".equals(resolved.protocol, true) || !"jxfw.gdut.edu.cn".equals(resolved.host, true)) {
                        throw IllegalStateException(SESSION_EXPIRED_MESSAGE)
                    }
                    currentUrl = resolved.toString()
                    if (status in listOf(301, 302, 303)) {
                        method = "GET"
                        currentBody = null
                    }
                    continue
                }

                val stream = if (status >= 400) conn.errorStream else conn.inputStream
                if (status >= 400 && stream == null) throw IllegalStateException("教务系统返回 HTTP $status")
                if (stream == null) throw IllegalStateException("教务系统返回空响应")

                val sb = StringBuilder()
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
                    val buf = CharArray(4096)
                    var read: Int
                    while (reader.read(buf).also { read = it } != -1) {
                        if (sb.length + read > MAX_RESPONSE_CHARS) {
                            throw IllegalStateException("教务系统返回数据过大")
                        }
                        sb.append(buf, 0, read)
                    }
                }
                val result = sb.toString()
                if (status >= 400) throw IllegalStateException("教务系统返回 HTTP $status")
                if (result.isEmpty()) throw IllegalStateException("教务系统返回空响应")
                if (result.contains("统一身份认证") || result.contains("login!welcome") || result.contains("authserver.gdut.edu.cn")) {
                    throw IllegalStateException(SESSION_EXPIRED_MESSAGE)
                }
                return result
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("教务系统重定向次数过多")
    }

    @JvmStatic
    fun mergeResponseCookies(existing: String?, conn: HttpURLConnection?): String {
        val fallback = existing ?: ""
        val headers = conn?.headerFields ?: return fallback
        val setCookies = headers.entries.firstOrNull { "Set-Cookie".equals(it.key, true) }?.value
            ?: return fallback
        val map = LinkedHashMap<String, String>()
        for (pair in fallback.split(";")) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = pair.substring(0, idx).trim()
                val v = pair.substring(idx + 1).trim()
                if (k.isNotEmpty()) map[k] = v
            }
        }
        for (header in setCookies) {
            if (header.isNullOrBlank()) continue
            val firstSegment = header.substringBefore(';').trim()
            val idx = firstSegment.indexOf('=')
            if (idx > 0) {
                val k = firstSegment.substring(0, idx).trim()
                val v = firstSegment.substring(idx + 1).trim()
                if (k.isNotEmpty()) {
                    if (v.isEmpty() || header.contains("Max-Age=0", ignoreCase = true)) {
                        map.remove(k)
                    } else {
                        map[k] = v
                    }
                }
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifEmpty { fallback }
    }
}
