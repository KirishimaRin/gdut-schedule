# 广工课表（GDUT Schedule）

面向广东工业大学（GDUT）学生的本地优先（Local-First）纯原生 Android 课表、考试、事项 DDL 与成绩管理 App，基于 **Kotlin + Jetpack Compose + Glasmio Liquid Glass** 重构，零后端依赖。

**当前版本**：`v4.0.0`（`versionCode 56`，`minSdk 31 / Android 12+`，`targetSdk 36`，Release 包体约 **5.7 MB**）

---

## v4.0 架构亮点

- **纯原生 Jetpack Compose + Glasmio 0.1.6 Liquid Glass**：告别旧版 WebView 混合壳，按悬浮控制层（实时 AGSL 液态玻璃折射）与滚动内容层（零重采样磨砂超椭圆卡片）分层渲染，保障高刷顺滑体验。
- **极致瘦身与内存隔离**：
  - 通过 `FastIconResolver` 同步矢量图标解析并剔除 72 MB 冗余 `.sfc` 分片，Release APK 压缩至 **~5.7 MB**；
  - `LoginActivity` 独立运行于 `:login` 进程并在认证完成后自动回收，主进程不加载 Chromium WebView，大幅降低常驻内存。
- **端到端安全加固**：
  - 应用内更新仅信任 GitHub 官方源，强制校验 APK **SHA-256 + 包名 + 签名证书指纹**，并用进程级一次性 nonce 防止外部伪造安装触发；
  - 原子文件存储替代旧版 `localStorage`，登录凭据仅在广工官方统一认证页提交，本地零密码留存。

---

## 核心功能

### 1. 课表、自定义课程与一键调课
- **跟手滑动周课表**：基于 `HorizontalPager` 左右跟手切周次，自动零帧直达真实当前周，周次条标注「本周」圆点并提供「一键回本周」胶囊，支持智能折叠空周末。
- **精准广工作息侧栏**：逐节显示 45 分钟起止时间（`1-2` 08:30–10:05、`3-4` 10:25–12:00、`5` 13:50–14:35、`6-7` 14:40–16:15、`8-9` 16:30–18:05、`10-12` 18:30–20:55）及今日当前时刻红线，高亮「上课中 / 下节课」焦点。
- **点击空格速加课 & 一键调课**：点击空白节次自动预填日期与对应大课节次；点开任意课程卡片支持重叠课程切换、一键复制教室信息、以及**原位「调课设置」**（自动隐藏原课次并移至新日期/节次/教室，带冲突检测并联动小组件与提醒）。
- **跨学期自由切换**：点击顶栏学期名可切换近 4 学年春秋学期同步课表与考试。

### 2. 日程（考试安排 + 事项 DDL）
- **考试安排**：同步官方考试并支持添加/编辑本地自定义考试，自动倒计时排序并映射到周课表，支持一键复制考场信息与原生日期/时段选择器。
- **事项 DDL**：支持关联课程、原生日期/时间选择、`7天 / 3天 / 1天 / 当天` 09:00 静默早间提醒 + 临近 2 小时响铃冲刺提醒，以及一键「上岛盯办」。

### 3. 成绩单、GPA 趋势与卷面明细
- 分页拉取全学期成绩并关联查卷接口，支持 **未评教提前查分兜底与分项加权推算**。
- 顶部提供 **多学期 GPA 趋势折线图**、**全学期关键词搜索**、**全部 / 必修 / 选修** 独立 GPA 实时统计、90+/80+/<60 分数色阶及 `FlowRow` 彩色图例卷面分项条。

### 4. 超级岛 / 流体云通知、系统日历与 7 款原生桌面小组件
- 适配小米 HyperOS、OPPO/一加/真我 ColorOS 16、vivo/iQOO OriginOS 与 Android 16 实况通知，内置权限向导与测试发岛工具。
- 支持一键同步至系统日历（自动去重原生提醒）及标准 `.ics` 日历导出。
- 保留全部 **7 款原生桌面小组件**（2×2 今日课表、2×2 待办 DDL、2×4 今明课表、2×4 三栏、3×4 全景课表、4×4 周课表网格、4×4 每日概览），支持桌面直接打卡完成 DDL 并双向同步。

### 5. 个性化外观
- 支持相册图片或 10 秒内短视频作为全 App 液态玻璃背景（切后台/息屏自动暂停视频解码），内置**实时壁纸与磨砂卡片迷你预览窗**，支持独立「重置调节参数」与带二次确认的「移除背景」。

---

## 本地开发与打包

### 环境要求
- **JDK 21**
- **Android SDK**（`compileSdk 37.1`、`targetSdk 36`、`minSdk 31`）
- 在项目根目录配置 `local.properties`（指定 `sdk.dir`）

### 常用 Gradle 命令

```bash
# 运行全部 Kotlin 领域层单元测试
./gradlew :android:testDebugUnitTest

# 构建 Debug APK
./gradlew :android:assembleDebug

# 构建 R8 压缩与签名 Release APK（产物位于 android/build/outputs/apk/release/android-release.apk）
./gradlew :android:assembleRelease
```

Windows PowerShell 下请使用 `.\gradlew.bat`。

### 正式发布签名环境变量（可选）
未设置以下变量时，本地 / PR 构建的 `release` 会自动回退使用本地 debug keystore 以便直接安装测试；正式发布可设置：
- `GDUT_RELEASE_KEYSTORE`：密钥库文件路径
- `GDUT_RELEASE_STOREPASS`：密钥库密码
- `GDUT_RELEASE_ALIAS`：密钥别名（默认 `release`）
- `GDUT_RELEASE_KEYPASS`：密钥密码（默认同 `GDUT_RELEASE_STOREPASS`）
- `GDUT_REQUIRE_RELEASE_SIGNING=true`：强制要求正式签名（缺少密钥时构建直接失败）

---

## 隐私与免责声明

- **本地优先**：课表、考试、DDL、成绩与个性化设置全部保存在用户本机，可随时在「我的 → 清除全部本地数据」中一键清空。
- **无密码留存**：账号密码仅在学校官方统一认证页面提交，App 不读取、不保存账号密码，仅复用当前教务会话向 `https://jxfw.gdut.edu.cn` 发起个人数据请求（`usesCleartextTraffic="false"`）。
- **免责声明**：本项目仅供个人学习交流与客户端交互优化演示使用，请勿用于高频请求或任何商业用途。
