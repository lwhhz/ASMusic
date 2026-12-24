# ASMusic Material 3 Expressive 前端重做说明

本文记录 Expressive 前端的设计来源、隔离边界、页面与组件、运行时接线、验证方式和已知缺口。设计输入来自仓库外的 `Android-MD3-Knowledge` 知识库，以及下列公开研究与案例（只借鉴原则和模式，不复刻界面与素材）：

- Google Design 的 Material 3 Expressive 研究：强调情绪表达、层级焦点、形状与色彩个性，以及有物理感的动效。
- Material Design 官方 *Building with M3 Expressive*：按钮组、加载指示器、悬浮工具栏、波浪进度等组件及其使用边界。
- Android Developers 的 Jetcaster Expressive 案例：媒体类应用的自适应布局、边到边内容与 Expressive 组件组合。
- Pocket Casts 与 Material 团队的合作研究：播放类应用把主要操作做大、把次级操作收进上下文工具栏的可用性结论。
- 知识库中的 Offbeat、Brewday、PrismGallery 样本：主题取色、动效降级和列表/网格节奏。

## 1. 设计概念：唱片台（Record Deck）

1. **少而稳的四个一级页**：今天、发现、音乐库、我的。旧版“新碟”并入发现，收听统计归入“我的”，避免功能并列过多。
2. **内容先行，操作为辅**：首页首先是每日精选/今日歌曲/推荐歌单/新碟；播放主按钮只在播放器放大，列表和卡片保持轻量。
3. **播放上下文常驻**：底部迷你播放器 + 可展开的全屏播放器 + 播放队列底部弹层 + 全屏原生日志歌词，互相可往返。
4. **颜色有纪律**：卡片与列表使用主题色；只有全屏播放器顶部渐变使用封面取色，避免整屏花哨。
5. **动效表达状态而不是装饰**：播放中才启用封面呼吸和波浪进度；暂停、非播放或“减少动态”时退回普通线性进度与静态内容。

## 2. 隔离边界

**发布与分支策略（当前口径）**：Expressive 是官方正式分发版本，由独立 `expressive` 分支维护与发布；`main` 保留旧 classic 液态玻璃版本作为历史归档。classic 已不再作为发布目标或并排比较对象，不将 expressive 的改动合并进 classic 发布分支。日常发布默认构建 `assembleExpressiveRelease`。2026-12-24 起，原 `experiment/material-shapes` 分支上的评论区修复、MaterialShapes 前端与播放页改版已整体合入 `expressive`（合并提交 `0e213cf`），正式成为 Expressive 发行代码的一部分；实验分支与合入前备份保留用于追溯与回退。

计划最初考虑独立 Git worktree，但仓库当时存在大量未提交改动，实际改为**同一工作区内用模块、构建变体、包名和数据空间隔离**，旧液态玻璃页面源码未修改：

| 边界 | 实现 |
| --- | --- |
| UI 模块 | 新增 `:expressive-ui`，只依赖 Compose BOM 2026.12.00、Material3 1.5.0、material-icons-extended、activity-compose；不依赖 `:app`、`:backdrop`、`:androidApp`，不导入 `com.kyant.*`、Haze、`com.github.kyant` |
| 边界检查 | `:expressive-ui:verifyExpressiveBoundary` 扫描源码 import 与模块 build 文件，并挂到 `check` |
| 构建变体 | `androidApp` 增加 `ui` flavor 维度：`classic` 与 `expressive`；Expressive 使用 `com.asmusic.app.expressive`、`1.4.0-pre.3-expressive`，minSdk 24（Material3 1.5.0 要求），classic 保持 23 |
| 桌面入口 | `androidApp/src/expressive/AndroidManifest.xml` 移除旧 `MainActivity`，以 `ExpressiveActivity` 作为 launcher，应用名 `ASMusic Expressive`，使用独立自适应图标 |
| 数据空间 | 独立 applicationId 带来独立沙盒；Expressive 新增 SharedPreferences `expressive_ui_preferences` 只存主题模式、动态取色、动效模式，其余偏好经端口读写旧设置 |
| 宿主解耦 | 新增 `AppHost` 接口与注册表；`MainActivity`、`MusicBridgeImpl`、`MusicRuntime` 不再直接引用 `MainActivity.instance`；`PlaybackService` 通过 `getLaunchIntentForPackage(packageName)` 找当前变体入口；FileProvider authority 改为 `${applicationId}.fileprovider` |
| 真实数据接线 | 只有 `androidApp/src/expressive/.../LegacyMusicAdapter.kt` 接触旧 `MusicBridge`；`:expressive-ui` 只认识 `MusicPorts` 接口 |

## 3. 模块与页面结构

```
expressive-ui/src/main/java/com/asmusic/expressive/ui/
├─ port/        MusicPorts.kt（端口契约）、FakeMusicPorts.kt（预览/测试假数据）
├─ design/      Theme.kt（品牌色/动态色、MotionScheme、减少动态）、CompositionLocals.kt
├─ components/  Components.kt（封面、分段按钮、播放键、列表行、空/错/加载态、悬浮工具条等）
├─ screens/     Home / Discover / Library / Profile / Search / DetailScreens /
│               PlayerScreen / Settings / Accounts / Stats / SelfCheck
├─ AppController.kt  导航、队列/播放控制、反馈消息
└─ ExpressiveApp.kt  应用壳、导航栏/导航轨、迷你播放器、全屏播放层

androidApp/src/expressive/java/com/kyant/backdrop/catalog/expressive/
├─ ExpressiveActivity.kt   注册宿主、初始化运行时、系统减少动态、挂载 ExpressiveApp
└─ LegacyMusicAdapter.kt   将 MusicBridge / MusicState 映射为 MusicPorts
```

页面与路由：

- **今天**：未登录时保留登录引导卡；登录后展示“每日精选”整卡 Hero（合成歌单，可点“查看歌单”进入完整歌单，也可播放/随机）、热门推荐（公开推荐歌单网格）、新碟上架（专辑网格）、排行榜（横滑）、你的歌单（横滑）与心动池 Banner（合成歌单，可播放或进入详情）。移除独立“今日歌曲”列表，避免与每日精选重复展示同一批歌曲；所有封面卡均可进入歌单或专辑详情。
- **发现**：ButtonGroup 分段切换“新碟 / 专辑 / 榜单”，双列封面网格，点击进入专辑或歌单详情。
- **音乐库**：ButtonGroup 分段“歌单 / 最近 / 本地 / 下载”；喜欢音乐卡片、本地权限引导与本地搜索。
- **我的**：账号卡、累计/今日/连续指标、本周目标进度、账号与登录、收听统计、诊断与修复、设置、版本信息。
- **搜索**：输入框带提交与清空按钮、历史 FlowRow 芯片可单删/清空、歌曲/歌手横滑/专辑双列结果、平台告警。
- **详情**：歌单、专辑、歌手、本地歌单、喜欢详情共用封面 Hero + 播放全部/随机/下载 + 曲目列表；歌手页额外展示专辑网格。
- **全屏播放器**：封面呼吸（仅播放且非减少动态）、封面取色顶部渐变、喜欢、可拖进度条/无障碍自定义动作、模式/上下一首/84dp 播放键/队列、`HorizontalFloatingToolbar`（喜欢/歌词/下载/分享海报）。
- **歌词与队列**：全屏逐行歌词（高亮、字号、翻译、点击行跳转、底部进度与控制；歌词源带逐字时间轴时，当前行随播放进度逐字点亮，可在设置中关闭“逐字高亮”）；紧凑窗口的队列是 `ModalBottomSheet`，展开窗口的队列直接替换右侧播放面板作为二级页（返回箭头/系统返回回到播放面板）；两者都支持拖拽柄上下重排（拖到列表可视区域上下边缘时自动滚动并继续换位）、上/下移无障碍按钮、点击切歌、切换播放模式。原生歌词顶部“沉浸”按钮进入 AMLL 沉浸歌词，分享歌词海报走旧桥生成并调起系统分享。
- **AMLL 沉浸歌词**：`:expressive-ui` 内自包含 `AmllImmersiveLyrics`，复用主工程离线 `assets/amll` 页面但只通过独立端口与本地 `WebViewAssetLoader` 取封面/接收进度回调；不做任何 `com.kyant.*` 引用。原生歌词是默认路径，AMLL 只在显式进入时挂载，隐藏系统栏并在退出时恢复；离开即停止加载并销毁唯一 WebView；打开时会等待歌词替换完成后重新推送 `amllSetTime`/`amllSetPlaying`，暂停进入也定位到当前行；封面按 1024px 上限解码并以 JPEG 92 缓存为同源资源，供流体采样与静态模糊背景共用；减少动态时使用静态封面背景。行数据带逐字时间轴时向 AMLL 传入 `w` 字词区间。
- **设置 / 账号 / 统计 / 自检**：主题与动态取色、动效模式、音质、歌词字号/翻译/逐字高亮、周目标、缓存统计与确认清理、自检与修复、三平台二维码登录（2 秒轮询）、24 小时柱状图与 Top 榜。

自适应：宽度 `< 600dp` 使用底部 NavigationBar，播放器仍为全屏覆盖层；`>= 600dp` 使用左侧 NavigationRail，展开播放器时在右侧以常驻面板显示（`>= 840dp` 时面板宽 420dp，否则为窗口宽度 42% 且不小于 280dp），内容列表与迷你播放器保持可见；面板内的队列作为二级页替换播放器，不弹全屏底部弹层。详情页在 `>= 600dp` 采用左侧封面/信息/操作与右侧曲目列表双栏（`>= 840dp` 左栏 360dp，主操作“播放全部”为整行主按钮，“随机/下载”为次按钮行），`< 600dp` 保持封面与三枚操作按钮同一行。`>= 720dp` 的 `PlayerScreen` 仍保留封面/控制双栏，以适配竖屏平板等宽而高的场景。一级返回手势由 `PredictiveBackHandler` 接管，按手势进度对内容做轻微缩放与透明度预览，减少动态时关闭预览。所有一级内容通过 `WindowInsets.safeDrawing` 避开状态栏与手势区。

## 4. Expressive 组件使用

- `ButtonGroup` + `toggleableItem`：设置分段、发现分段、音乐库分段、音质/主题/目标等。
- `LinearWavyProgressIndicator`：仅在播放中且未减少动态时用于进度；其他情况 `LinearProgressIndicator`。
- `HorizontalFloatingToolbar`：播放器次级操作收纳。
- `ContainedLoadingIndicator`（`LoadingBlock`）、大圆角 Surface 卡片、强调字重 typography、Material `MotionScheme.expressive()/standard()`。
- `AnimatedContent` / `AnimatedVisibility` / `Crossfade`：播放/暂停图标、全屏播放层与页面切换，时长和是否启用受 `LocalReduceMotion` 控制。

## 5. 运行时映射要点

- `PlayerPort` 用 `snapshotFlow` 观察 `MusicState` 的当前曲、播放状态、队列、播放模式、喜欢、登录、账号与下载集合；进度单独合并 `positionMs/durationMs`。播放、切歌、拖动、队列重排、喜欢、音质均转发旧桥。
- `CatalogPort` 并行拉取每日推荐、心动池、个人歌单、新碟、公开热门歌单与榜单；搜索调用 `searchMulti` 并保留各平台错误为 warning；网易云专辑/歌手使用直连接口，QQ/酷狗走 `albumDetail`/`artistDetail`。每日精选与心动池在映射层生成稳定键 `daily:wy` / `heart:wy` 的合成歌单，`playlistDetail` 对这两类歌单返回完整曲目。
- `LibraryPort` 区分个人歌单、本地歌单与本地/下载/最近/喜欢曲目；本地权限通过 `suspendCancellableCoroutine` 包装旧回调；下载前过滤本地条目。
- `LyricsPort` 对网易云走 `lyricResult`，其余平台走 `lyricFor`，空结果给出“这首歌暂时没有歌词”；映射到 `LyricLineUi` 时保留 `LyricWord` 的逐字时间轴（`timeMs/durationMs/text`），无逐字数据的行 `words` 为空并自动退回整行高亮。
- `AccountsPort` 创建二维码、轮询状态、登出；统计与自检直接映射旧 `PlayStats` / 自检结果。
- `SettingsPort` 读取旧设置与新 Expressive 偏好并合并为 `UiPreferences`；旧 `setAudioCacheLimitMb` 的 512–20480 MB 限制决定选项为 512MB/1GB/2GB/4GB。
- 系统“移除动画”（`ANIMATOR_DURATION_SCALE == 0`）在 `ExpressiveActivity.onResume` 重新读取，与旧 `motionReduced`、新动效偏好共同决定是否降级。

## 6. 验证

已执行的自动化与构建验证：

```bash
./gradlew :expressive-ui:testDebugUnitTest          # 26/26 通过：AppController 7 + LyricsIndex/MotionPolicy 6 + Robolectric Compose 13
./gradlew :expressive-ui:verifyExpressiveBoundary   # 通过
./gradlew :expressive-ui:compileDebugAndroidTestKotlin  # 通过（设备测试 APK 可编译）
./gradlew :expressive-ui:ktlintCheck                # 通过
./gradlew ktlintCheck                               # 全仓通过
./gradlew :androidApp:testClassicDebugUnitTest      # 通过
./gradlew :androidApp:testExpressiveDebugUnitTest   # 通过（LegacyMusicMappingTest 8 项）
./gradlew :androidApp:assembleClassicDebug          # 通过
./gradlew :androidApp:assembleExpressiveDebug       # 通过
./gradlew :androidApp:assembleClassicRelease        # 通过
./gradlew :androidApp:assembleExpressiveRelease     # 通过
./gradlew :baselineprofile:assembleNonMinifiedRelease  # 通过
```

自动化测试覆盖说明：

- 纯 JVM：控制器状态归约/路由返回/队列重排/模式循环、歌词二分索引（含重复时间戳与万行时间线）、逐字歌词活动词索引与文本一致性降级、减少动态策略（波浪/封面呼吸/AMLL 流体背景）以及 `MotionPolicy` 组合。
- 适配器映射（`androidApp/src/testExpressive/.../LegacyMusicMappingTest.kt`，8 项）：网易云/QQ/酷狗/本地同 ID 的稳定键不互撞并可回建旧 `Song`、每日精选/心动池合成歌单可点击且稳定键唯一、下载标记合并、本地歌单封面回退与 stableKey、播放模式往返、队列索引越界钳制、加载部分失败保留上游错误或回退文案、逐字歌词字段保留。
- `ExpressiveAppRobolectricTest`（Robolectric 4.16.1 + Compose UI Test，固定 411×891dp/560dpi）：四个一级页切换、播放/暂停、打开播放器、队列重排与播放模式切换、拖拽柄语义节点存在、搜索提交与历史、输入 350ms 防抖自动搜索且不污染历史、设置主题/减少动态持久化、首页网络错误与重试；首页存在“每日精选”且不存在“今日歌曲”，点击“查看歌单”进入完整歌单并显示“歌曲 · 6”与“播放全部”；`w700dp` 导航改左侧 Rail、详情页左封面右曲目双栏（断言标题位于曲目表左侧）、`w840dp` 展开 Rail 下打开播放器且列表仍可见，并在侧栏打开队列进入二级页、关闭后回到“正在播放”；`ar-rXA-ldrtl` 伪 RTL 导航与页面；`fontScale = 2.0` 下首页主卡与播放器可操作；封面/取色失败回退主题色。
- `src/androidTest/.../ExpressiveAppTest.kt` 保留了等价的设备 Compose 交互用例（供非 MIUI 设备或 CI 运行）。当前真机为 MIUI，`connectedDebugAndroidTest` 启动测试 Activity 时被系统后台启动策略阻塞（测试进程存活但 Activity 未进入前台）；因此本机以 Robolectric 结果为准，设备组未标记为通过。

真机走查（Xiaomi 23013RK75C，Android 17 / API 37，1440×3200，560dpi）覆盖：

- 冷启动首页、未登录引导卡、新碟真实网络数据、封面加载与占位渐变；
- 发现分页（新碟/榜单）与榜单详情 100 首真实数据、详情页标题与列表；
- 点歌播放、队列自动切歌、迷你播放器、全屏播放器、暂停/继续、上一首/下一首；
- 全屏歌词真实时间轴高亮、歌词页内队列弹层、迷你播放器的立即切歌、分享歌词海报调起系统分享；
- 音乐库各分段、本地权限引导、未登录空态；
- 我的概览（真实收听统计 2 次/3 分钟/1 天、目标 3/700）、设置、浅色主题切换、动态取色、缓存统计与确认框、自检与修复（18 项正常 / 5 项提醒 / 0 项异常）、统计 24 小时柱状图；
- 账号页网易云二维码创建与轮询；
- 搜索输入 “Jay” 后提交，返回 20 首跨平台真实结果；本轮另验证输入停顿后自动搜索（搜索页输入防抖）、队列第一项通过拖拽柄下滑一位后序号从 1 变为 2，返回键依次关闭队列弹层、收起播放器并退至桌面；
- 宽屏/自适应由 `w700dp`、`w840dp` Robolectric 用例覆盖常驻侧栏播放器、详情双栏与侧栏队列；
- 平板真机走查（OnePlus OPD2409，Android 17 / API 37，2400×3392 @420dpi）：横屏 `w1292dp×h914dp` 与竖屏 `w914dp×h1292dp` 均验证 Rail、首页、专辑详情双栏（横屏左栏 360dp、竖屏未展开播放器时左栏 264dp）、右侧 420dp 播放面板和面板内队列替换视图；真机发现并修复详情操作区在大屏下“下载”图标单独掉到第二行的问题（现为整行主按钮 + 随机/下载次按钮行），并修复侧栏队列仍弹底部大弹层的问题；队列拖到列表底部边缘可自动滚动到末尾并把第 1 首拖到第 14 位，向上拖回也触发反向自动滚动，测试后队列顺序已恢复；歌词页显示随播放进度的当前行高亮，AMLL 沉浸面板使用真实封面背景并正常退出；
- 亮色主题状态栏/导航栏图标：`ExpressiveApp` 把主题明暗回调给宿主 `ExpressiveActivity`，通过 `WindowCompat.getInsetsController` 设置 `isAppearanceLightStatusBars`/`isAppearanceLightNavigationBars`，亮色下图标为深色、深色下恢复浅色；平板真实登录态截图确认状态栏时间与系统图标为黑色。
- 宽屏信息密度：发现页与音乐库按窗口宽度使用 2/3/4/5 列自适应卡片网格（<600dp 2 列、<900dp 3 列、<1100dp 4 列、更宽 5 列），分段控件与喜欢卡片限宽 640dp。平板亮色真实数据截图确认发现页一屏可见 8 张封面、音乐库一屏可见 5 张歌单封面，不再出现超大卡片。
- 首页重做与去重：删除独立“今日歌曲”列表，每日精选作为同一份合成歌单只出现一次；每日精选、心动池、热门推荐、新碟上架、排行榜与个人歌单均可进入完整详情。平板真机（OnePlus OPD2409，横屏亮色，未登录公开数据）核对：Hero “查看歌单”进入 31 首完整歌单，热门推荐首卡进入 35 首完整歌单，新碟首张进入 16 首专辑详情，飙升榜进入 100 首榜单详情，个人歌单进入 93 首详情；5 列网格与横滑区填充宽屏。同时把详情页封面解码档位统一为 512px，修复大尺寸详情封面在部分网易云封面 URL 上只显示占位渐变的问题。
- 性能基线（Expressive 官方分发，OnePlus OPD2409 横屏，清空 gfxinfo 后四次同坐标滑动，今天页已加载信息流）：

| 指标 | expressive 实测 |
|---|---|
| 冷启动 `am start -W TotalTime`（3 次，ms） | 825 / 829 / 882，中位 829 |
| 滑动帧 50 / 90 / 95 / 99 分位（`dumpsys gfxinfo`） | 10 / 12 / 21 / 93ms |
| Janky frames | 20 / 367（5.45%），无超过 700ms 的卡死帧 |
| 结束后 `TOTAL PSS` | 261,501 KB |

classic 已废弃，不再作为性能或体验对照基线。
- 横屏/宽屏 NavigationRail 布局；
- “减少动态”下播放器显示普通进度条、封面不呼吸，歌词滚动改为直接跳转；
- 独立应用包安装与冷启动；
- AMLL 沉浸歌词：播放中从原生歌词“沉浸”进入，离线 bundle 渲染日文原文+中文翻译并定位当前行；暂停在 1:37 打开时准确居中“だけど僕らもう未来なんて、ない”；返回退出后系统状态栏/手势栏恢复；连续进出两次无崩溃；
- 200% 字体真机抽查：首轮发现每日精选卡封面右侧按钮被挤压成竖排“随机”及歌手名过度截断，已改为大字体下封面/标题纵向排布、按钮 FlowRow 换行、元数据可折两行；复测按钮与标题完整可读（系统 `font_scale` 已恢复 1.0）。

## 7. 已知缺口与后续

1. **自适应范围（已确认不做折叠屏）**：已实现并测试 `<600dp` 底部导航、`>=600dp` 左侧 NavigationRail、`>=600dp` 展开播放器常驻右侧面板（列表保持可见）、`>=600dp` 详情页左右双栏、`>=720dp` 全屏播放器双栏、宽屏面板内队列二级页；已在 OnePlus OPD2409 平板横竖屏真机走查并通过 700dp/840dp Robolectric 配置。经确认本轮不适配折叠手机/铰链姿态。
2. **无障碍与预测性返回范围（已确认不做 TalkBack 走查）**：核心可点击控件保留中文 `contentDescription` 或文本语义，Compose 语义测试已定位按钮；一级页面返回已改用 `PredictiveBackHandler` 并按手势进度做缩放/淡化预览，播放器全屏层仍用 `BackHandler` 收起、弹层走系统默认返回；未在真机手势导航中逐帧观察预测性返回动画。RTL 仅用 `ar-rXA-ldrtl` 伪语言验证导航/页面不崩，未逐页检查镜像细节。TalkBack 完整流程按要求不执行。
3. **性能基线首轮已量化，场景仍可扩展**：上表已记录 Expressive 在平板上的冷启动、信息流滑动帧与内存基线；歌单长列表滚动、播放器展开/收起的逐项 P90 与内存尚未单独脚本化采集，后续迭代可补充。
4. **登录态深度流程**：Expressive 与 classic 均已在平板登录真实账号；已用真实账号数据走查今天页、发现页与音乐库的歌单/封面展示。登录后的心动池同步、喜欢同步、下载与本地权限实际音乐写入仍建议逐项完整走查；适配器字段映射已由 `LegacyMusicMappingTest` 覆盖。classic 已废弃，不再作为对照对象。
5. **设备 Compose 测试执行环境**：按当前决定跳过 `:expressive-ui:connectedDebugAndroidTest`（无其他可用设备）；`androidTest` 用例保留并可编译，供后续 CI/模拟器执行，本机自动化以 Robolectric Compose 用例为准。
6. **搜索与重排交互细节**：搜索已实现输入 350ms 防抖自动查询，并用 `requestId` 丢弃过期响应（显式提交仍立即触发并写入历史，自动搜索不污染历史）；队列已支持专属拖拽柄直接上下拖动重排、拖到可视区域上下边缘自动滚动、稳定键避免换序重建打断手势，并保留上/下移按钮。
7. **AMLL 背景观感**：封面改为 1024px 上限、JPEG 92 同源缓存，供流体采样与静态模糊背景共用；已用真实网络封面在平板进入/退出沉浸歌词验证。减少动态走静态封面路径、完整动效走流体路径的逻辑仍由单测覆盖；不同封面在低亮度/高对比场景下的主观观感可继续抽查。
8. **逐字歌词 / 旧文档**：`LyricLineUi` 已保留旧歌词仓库 yrc/KRC 解析出的逐字时间轴，原生歌词当前行按 `LyricsIndex.activeWordIndex` 逐字点亮（文本拼接不一致时回退整行），AMLL 通过 `w` 字段接收同一份时间轴；设置页新增“逐字高亮”开关，无逐字数据的歌曲自动退化为整行高亮。真机验证了当前行歌词与 AMLL 渲染，另需用带明确 yrc 的主流歌曲逐字核对视觉节奏。`docs/` 中历史任务书记录保持原样，README、CONTRIBUTING、CI 和 `scripts/build-android.*` 已更新为显式变体命令，其中 Expressive 发布命令与独立 `expressive` 分支策略为当前正式分发口径（`main` 仅归档 classic）。
## 8. 首页深化：发现页转型、心动模式、封面配色与评论区（2026-12-24）

本轮按知识库 `Android-MD3-Knowledge` 的 M3 Expressive 规范补齐首页内容密度与播放页互动，四项改动均已落到 Expressive 与真实网易云适配层。

### 8.1 内容调研与发现页转型
- 网易云首页的信息层级为：每日推荐、心动模式、私人雷达/歌手推荐、热门推荐歌单、新碟上架、排行榜与个人歌单。上一轮首页已覆盖每日精选、热门推荐、新碟、榜单与个人歌单，原发现页只有“新碟/专辑/榜单”三段，与首页重复，故转型为**分类歌单广场**。
- 分类为：全部、华语、流行、摇滚、民谣、电子、说唱、爵士、古典、轻音乐、影视原声、游戏、动漫、欧美、日语、韩语、粤语；顶部 `FilterChip` 横向滚动，网格按 `responsiveGridColumns` 自适应 2/3/4/5 列，支持分页“加载更多「分类」歌单”直至全部展示。
- 数据源：`https://music.163.com/api/playlist/list?cat=<分类>&limit=<n>&offset=<n>&order=hot`（公开 GET，Referer/浏览器 UA，返回 `playlists[].id/name/coverImgUrl/playCount/trackCount/creator.nickname` 与 `total`）；封面归一化为 `?param=400y400`。实测 `全部` 679、`流行` 2583、`华语` 1955 条；点击任意歌单进入 `AppRoute.PlaylistDetail` 查看完整曲目。

### 8.2 心动模式与首页并排双卡
- 官方心动模式依据“我喜欢的音乐（红心歌单）+ 当前播放歌曲”推荐，特点是**已喜欢的老歌与算法推荐的新歌交替**；该功能依赖网易云登录，未登录时点击会提示“需要登录网易云才能使用心动模式”并跳转账号页。
- 首页旧 `DailyHero` 与底部 `HeartPoolBanner` 已替换为 `HeroPair`：左卡“今日推荐 / 每日精选”，右卡“官方推荐 / 心动模式”，使用 `Row(height(IntrinsicSize.Min))` 等高并排；字体缩放 ≥1.5 时纵向堆叠，避免大字体挤压。
- 心动卡主按钮调用 `controller.ports.player.enterHeartMode(true)`，进行中显示“心动模式进行中”；“心动歌单”可进入未播放的完整合成歌单，“试听歌单”播放合成歌单；`fillHeartStream` 按官方逻辑在 `nextRecommended()` 与 `nextLikedOldSong()` 间交替，`heartPoolSongs()` 合并心动接口与红心歌单并去重，最多 12 首。

### 8.3 外观：封面配色（全局 / 仅播放页）
- 设置 → 外观 → “封面配色”提供“关闭 / 全局 / 仅播放页”，持久化于 Expressive 偏好 `cover_color_mode`。
- `Theme.kt` 的纯 Kotlin `coverDerivedColorScheme(base, palette)` 由封面主色衍生 primary/onPrimary/primaryContainer/secondary/tertiary/表面层次与 outline，保留 error 色与明暗基底；`ExpressiveTheme` 新增 `colorSchemeOverride`。
- 全局模式：`ExpressiveApp` 监听 `state.player.current?.coverUrl` 与模式，经 `ports.artwork.palette(url)` 取色后覆盖整个 `AppShell`（首页、发现、音乐库、我的、设置及评论 Sheet 同步变色）。
- 仅播放页模式：`PlayerScreen` 外层取色并嵌套 `MaterialTheme` 包裹 `PlayerScreenContent`（含 AMLL 沉浸歌词、全屏歌词与停靠队列）；AppShell 保持默认主题。

### 8.4 歌曲评论区与播放页工具栏
- 播放页底部 `HorizontalFloatingToolbar` 原来的第二个喜欢按钮替换为 `ChatBubbleOutline` 评论按钮（`contentDescription = "查看评论"`），顶部标题行原有喜欢按钮保留；工具栏顺序为：评论、歌词、下载、分享。
- 新增 `CommentsSheet.kt`（`ModalBottomSheet`）：评论总数、推荐/最热/最新排序、分页加载 20 条、点赞/取消点赞、楼中楼回复与父评论引用（被回复用户/内容）、发表评论（140 字上限）、删除自己的评论（确认弹窗）、未登录时底部“登录网易云音乐后参与评论 / 去登录”、加载/空态/错误重试。
- 接口：评论列表 `/weapi/v1/resource/comments/R_SO_4_$id`；点赞 `/weapi/v1/comment/like|unlike`（失败回退旧 `/api/comment/like`）；发表 `/weapi/resource/comments/add`；删除 `/weapi/resource/comments/delete`；楼中楼使用新版 `/weapi/resource/comment/floor/get`，参数 `parentCommentId`、`threadId=R_SO_4_$id`、`limit`、`time`——旧 `/weapi/comment/floor` 已返回 404 “接口未找到”。`parseCommentPage` 兼容 `data.total` / `data.totalCount`、空列表成功响应与错误响应，并读取 `showFloorComment.replyCount` 回退。
- 真机只读验证了评论列表、总数（例如 1470 / 9800 / 21 条）、推荐/最热/最新切换、空楼中楼状态；为避免向真实账号发布内容，发表/删除/点赞写接口未在真机实际提交，逻辑由单测与接口解析覆盖。

### 8.5 本轮验证
- 自动化：`ktlintCheck`、`verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（含新增 `CoverColorSchemeTest` 3 项与首页/发现/评论/设置 UI 测试）、`:androidApp:testExpressiveDebugUnitTest`（含新增 `NeteaseCommentParseTest` 4 项）通过；`:androidApp:assembleExpressiveDebug` 与 Release 构建通过。
- 平板真机（OnePlus OPD2409，Android 17 / API 37，2400×3392 @420dpi）：首页今日推荐/心动模式双卡并排；登录态点击“开启心动”成功播放并提示“已开启心动模式：红心老歌与新歌交替推荐”；发现页分类切换（华语）与进入歌单详情（28 首）正常；播放页右下工具栏仅顶部一个喜欢图标、底部评论入口可打开评论区；设置“全局”时首页/我的/评论 Sheet 随封面变为暖黄配色，“仅播放页”时首页恢复中性主题而右侧播放面板仍保持封面暖黄配色。

### 8.6 下一轮待办（用户已指定）
- 下载音质选择弹窗、已下载歌曲删除、下载与本地歌曲的在线封面/歌词适配；本轮不扩展实现。

## 9. 正式版界面：评论区 UI 打磨与 MaterialShapes 融入（2026-12-24）

本节改动最初在独立实验分支 `experiment/material-shapes` 上迭代，先修复评论区 UI，再把 M3 Expressive 的 `MaterialShapes` 融入封面、播放器控件、底部迷你播放栏、当前曲目、播放动效与各类小组件；只改表现层，不覆盖既有功能、不新增功能。上一轮的下载/本地歌曲等待办按用户要求本轮跳过。第九轮收尾后已整体转正合入 `expressive` 正式分支（见 9.16），本节的“实验”措辞仅保留为过程记录。

### 9.1 实验前备份与回退
- 备份提交：`56634f6`（`checkpoint: Expressive 前端实验前快照（2026-12-24，评论区修复与 MaterialShapes 之前）`），包含接手时全部未提交工作树、`expressive-ui` 模块、文档与测试。
- 备份分支 `backup/expressive-pre-shapes-20261224` 与标签 `backup-expressive-pre-shapes-20261224` 均指向 `56634f6`。
- 完整回退（保留实验现场）：在项目根目录执行 `git stash push -u -m "material-shapes-experiment"`，再 `git switch backup/expressive-pre-shapes-20261224`；恢复实验：`git switch experiment/material-shapes` 后 `git stash pop`。
- 单文件回退：`git restore --source=56634f6 -- <file>`；实验新增的 `design/ExpressiveShapes.kt` 在彻底回退时需手动删除。

### 9.2 评论区 UI 修复
- 修复评论正文尾随换行导致的行高不一致（展示前 `trim()`）；评论行改为左侧头像 + 昵称/时间 + 正文/引用 + 回复/删除，右侧独立点赞列（心形始终有“赞”或数量，避免点击跳动）；压缩上下留白提高平板同屏条数；排序分段控件限宽 420dp 居中。
- 楼中楼：空态/错误态用 `fillParentMaxHeight` 居中；页头显示“回复 @用户 · N 条回复”；仅在点击具体回复时出现“回复 @xxx / 取消回复”，并聚焦输入框；与顶楼内容重复的引用块隐藏（`hideQuote`）；删除回复同步维护 `repliesTotal` 与父评论 `replyCount`。
- 保留分页、140 字上限、点赞、发布、删除、登录态分支与既有测试依赖的文本/描述（“关闭评论”“发送评论”“最热”“最新”“写评论…”等）。

### 9.3 MaterialShapes 体系与落地
- 新增 `design/ExpressiveShapes.kt`：按角色维护封面/小封面/头像/标记/卡片/胶囊/光环形状池，按稳定 key 的哈希确定性选形，保证同一首歌在列表、迷你栏、播放页轮廓一致；提供 `RoundedPolygon.toExpressiveShape()`、`MorphShape`、`rememberMorphShape`、`PlaybackShapeGlyph`（Circle↔Cookie4Sided 循环形变 + 慢速旋转，减少动态/暂停时静止）。
- 共享组件 `Components.kt`：`CoverArt` 支持任意 `Shape`；`ExpressivePlayButton` 在 Circle↔Cookie4Sided 间随播放状态弹簧形变；新增 `ShapedIconButton`（48dp 触控目标 + 语义）；`SectionHeader` 加形状标记；`TrackRow` 当前曲目用 Slanted 选中底、播放形变标记、小封面形状；`PlaylistCard` 封面形状与标题字重；`PageTitle` 增加 Slanted 装饰条；加载/错误/空态与 `LightPill` 使用形状徽章。
- 页面接入：首页双卡（Arch/Slanted 封面、形状标记、Cookie 规则下的形状化图标）、播放页（形状封面 + 旋转光环、Heart 喜欢按钮、播放模式/上一首/下一首/队列形状按钮、Slanted 装饰条、歌词页与队列拖拽高亮）、底部迷你栏（封面/播放入口/下一首/播放中形变标记）、详情页（封面/头像形状 + 光环）、搜索（历史 chip 形状、歌手头像）、我的/统计/音乐库/账号（头像形状、指标图标、柱状图不规则形状条、SoftBurst 喜欢徽章）、评论区（头像形状与点赞胶囊）。
- 关键取舍：`MaterialShapes` 多边形在大宽高比容器上会深度切角，`Surface(shape=...)` 还会把命中测试裁到轮廓内，实测平板上每日精选卡左下“播放 31 首”与右上“查看歌单”点不到。为此新增无裁剪的 `ShapedPanel`（只绘制形状背景、不裁内容与命中区域），文本密集/含按钮的大卡片改用非对称圆角容器 `ExpressiveShapes.container(key)` / `playerBarShape`，把 Cookie/Puffy/Slanted/Heart/SoftBurst 等形状留给封面、头像、图标、徽章、指示器与动效，兼顾大胆轮廓与可读、可点。

### 9.4 本轮验证
- `:expressive-ui:compileDebugKotlin`、`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest`（32 项，含 700dp/840dp 宽屏用例）、`:androidApp:assembleExpressiveDebug` 通过；调试过程中用一次性几何探针确认 Cookie9 等在 16%/86% 位置会落在轮廓外，修复后删除探针。
- 真机（OnePlus OPD2409，横屏 2400×3392 @420dpi，`5acc91d4`）走查：首页双卡按钮可点、播放 31 首正常开始并切换封面主色；底部迷你栏形状封面/形变播放按钮/下一首可点，播放中显示波浪进度与形变标记；右侧播放页封面 + 旋转光环、喜欢按钮、五枚形状控制按钮与形变暂停图标显示正常，无崩溃；音乐库/我的页面卡片带非对称圆角与形状封面、指标徽章；评论区列表密度、头像形状与输入框显示正常（输入框保留圆角胶囊以避免宽高比拉伸下轮廓怪异）。

### 9.5 二次修正：大宽高比遮罩自适应与评论面板贴底
- 问题：`MaterialShapes.Arch`/`Slanted` 直接作为首页顶部两张横向封面与当前选中歌曲整行的蒙版，在大宽高比下被等比缩放成压扁拱形/斜四边形，视觉变形明显；评论区打开时底部悬空且四角变圆。
- 首页双卡封面：`CoverArt` 改用 `ExpressiveShapes.heroMediaShape`（自适应圆角矩形，圆角按短边 24% 计算并限制在 18–28dp），保留大幅面可读性；MaterialShapes 改为贴在封面右上角的独立小贴纸——每日精选 `Cookie6Sided` + 音符、心动模式 `SoftBurst` + 红心，不再被拉伸。
- 选中歌曲行：`TrackRow` 选中底改用 `ExpressiveShapes.selectedRowBackgroundShape`（自适应圆角矩形，圆角随行高在 14–22dp 间自适应），保留行内 `PlaybackShapeGlyph` 形变播放标记与形状小封面，MaterialShapes 仍承担状态与封面识别。
- 评论区悬空根因：上一轮把 `Modifier.fillMaxHeight(0.94f)` 传给了 `ModalBottomSheet` 自身，Material3 的 sheet surface 从对话框窗口顶部锚定，因此只占 94% 高度并在屏幕底部留下 6% 透明条（约 48dp），看起来像悬浮圆角卡片。现从 `ModalBottomSheet` 移除高度 `modifier`，显式 `contentWindowInsets = { WindowInsets(0, 0, 0, 0) }`，由内部 `Column` 承担 `fillMaxHeight(0.92f)` 与 `imePadding()`/`navigationBarsPadding()`；面板 surface 完整贴住屏幕底边并在导航栏区域保持背景连续，内容不被系统栏遮挡。
- 新增 `AdaptiveRoundedRectShape` 与 `AdaptiveRoundedRectShapeTest`（宽幅圆角仅随高度变化、夹取区间、不超过短边一半 3 项），`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest`（35 项）、`:androidApp:assembleExpressiveDebug` 通过。真机复测：首页两张卡片为圆角矩形封面 + Cookie/SoftBurst 徽章，选中歌曲行为圆角矩形高亮且播放形变标记正常；评论区连续关闭/返回/重新打开两次，面板底边始终贴底、输入框完整可见，无悬空与圆角跳变。实验前备份 `56634f6` 与 `backup/expressive-pre-shapes-20261224` 分支/tag 仍保留，可随时回退。

### 9.6 第三轮修正：无阴影高对比迷你栏、底部滚动歌词与形状校准
- 知识库依据：`01-Foundations/elevation.md` 强调层级可通过不同颜色角色而非阴影表达（重叠容器使用对比色角色）；`01-Foundations/color-system.md` 的 `inverseSurface`/`inverseOnSurface` 角色族用于浮层/高对比反向配色；`01-Foundations/shape-system.md` 避免在拉长容器里强行套非圆角 MaterialShapes。
- 底部迷你播放栏：移除 `ShapedPanel` 的 `shadowElevation = 2.dp`；改用 `inverseSurface` 背景 + `inverseOnSurface` 内容 + `inversePrimary` 强调色（播放/暂停按钮填充 `inversePrimary`、图标用 `inverseSurface`；下一首按钮用半透明 `inverseOnSurface` 容器；波浪进度条使用 `inversePrimary` 与半透明轨道）。`ExpressivePlayButton` 增加可选 `containerColor`/`contentColor` 参数；去阴影后仍以强对比色角色与页面背景清晰分离。
- 底部播放栏滚动歌词：新增 `components/MiniLyricTicker.kt`，由 `MiniPlayerBar` 复用 `LyricsPort` 按曲目加载歌词、`LyricsIndex.currentLine` 随播放进度取当前行；当前歌词按行垂直滑入切换，超长行使用 `basicMarquee` 横向滚动两遍，并在下方显示翻译；减少动态模式下改为静态单行截断。无歌词或未加载时回退显示歌手名；小标题保留歌名。新增 `UiPreferences.showMiniLyrics`（默认开启，持久化到 expressive 首选项），设置页歌词区新增“底部播放栏歌词”开关，并复用已有“显示翻译”开关（更新说明为播放页与底部播放栏同步生效）；开关在真机实时切换验证通过，均保留可回退默认开启状态。
- 播放页：封面后方旋转光环原偏移 `x/y = size * 0.035` 导致旋转中心不同心，现移除偏移、尺寸改为 `size * 1.08` 并与封面同心，旋转稳定居中；喜欢按钮的 `MaterialShapes.Heart` 改为偏正方形的 `Cookie4Sided`（选中用 primary 填充与白心图标），并用注释说明图标承担心形语义而非按钮外轮廓；同时去掉歌手行前的 Slanted 变形短条。
- 四个主页面（今天/发现/音乐库/我的）共用 `PageTitle`：去掉副标题左侧的 Slanted 装饰条与包裹 Row，副标题直接跟随标题左对齐，避免小尺寸 Slanted 被压扁变形。
- 验证：`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest`（36 项，新增迷你栏歌词/译文显示、进度换行、设置开关与语义点击测试）、`:androidApp:assembleExpressiveDebug` 通过；真机走查首页/我的标题无装饰形变、底部栏无阴影且黑底粉调强对比、歌词与译文随曲目显示、两枚歌词开关实时生效、播放页光环居中与喜欢方块形状选中态正常。实验前备份与回退路径保持不变。

### 9.7 第四轮修正：主题色迷你栏、歌词位置与进度条、等高首页卡、播放页手势与控件呼吸
- 知识库依据：`01-Foundations/elevation.md` 与 `color-system.md` 的“用颜色角色而非阴影表达层级”原则——上一轮 `inverseSurface` 纯黑对比过重，本轮改为深浅主题下的深色主题角色：亮色用 `primary` 底 + `onPrimary` 内容，暗色用 `primaryContainer` 底 + `onPrimaryContainer` 内容；仍保持 `ShapedPanel` 零阴影（`shadowElevation` 默认 0），用色彩分离保证可读性。
- 底部迷你播放栏：歌词从歌名下方移出，放到歌名/歌手信息块与控件组之间的空白区域，紧贴控件组左侧右对齐（`MiniLyricTicker(alignEnd = true)`，宽屏与手机紧凑布局均生效）；翻译继续显示在歌词下方并受“显示翻译/底部播放栏歌词”两个开关实时控制。控件组补齐“上一首”（Cookie6Sided）+ 形变播放/暂停按钮 + “下一首”（Cookie4Sided），保留“上一首/播放/暂停/下一首”语义。进度条替换原波浪/线性进度为自定义 `MiniPlayerProgressBar`：在栏内水平/底部内缩的 7dp 胶囊（`RoundedCornerShape(percent = 50)`），轨道色与播放器底色完全一致，已播放部分用 `lerp(barColor, onBar, 0.28f)` 稍亮，并带可访问的 `播放进度` 语义。
- 首页等高：`HeroPair` 中 `HeartModeCard` 去掉原先 `padding(top = 14.dp)` 的错落偏移，两张卡片在 `IntrinsicSize.Min` 行内同为 `weight(1f).fillMaxHeight()`；真机确认“每日精选/心动模式”顶底边对齐。
- 播放页防误关与手势：`AppController.selectTab` 改为只切换 tab 与清空 `backStack`，不再重置 `playerExpanded/queueExpanded`，宽屏侧边栏切换页面时播放页保持打开；关闭方式保留收起箭头、系统返回，并新增从顶部栏下滑关闭的手势（`detectVerticalDragGestures` 累计下拉，取消/未达 88dp 阈值时 `spring` 回弹，超过阈值调用 `closePlayer()`，整页随拖动位移并轻微淡出）。底部迷你栏新增向上拖动打开播放页（60dp 阈值、拖动时上移/微放大反馈，未达阈值回弹），打开/关闭过渡改为 `slideInVertically/slideOutVertically` 从底部整页滑入滑出 + 淡入淡出，减少动态模式下仍为 0 时长淡入淡出。
- 播放页控件呼吸：播放中且未开启减少动态时，播放模式/上一首/形变播放键/下一首/队列/喜欢按钮通过 `rememberInfiniteTransition` 共享 1800ms 往返呼吸相位，各自以不同相位、小幅 `sin` 缩放（`graphicsLayer` 仅图层失效，不触发整页重组）；播放键背后增加随呼吸扩散渐隐的圆形光环；暂停或减少动态时无动画、无光环。
- 验证：`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest`（37 项，新增 `AppControllerTest.selectingTabDoesNotCloseExpandedPlayer`，并扩展迷你栏测试覆盖“下一首/上一首”切换及原有歌词/译文/开关语义）、`:androidApp:assembleExpressiveDebug` 通过。新真机 `e91fb0f`（1440×3200 @560dpi，Android 真机）安装走查：首页两卡等高；迷你栏深主题色无阴影、胶囊进度与已播亮色可见，歌词与译文位于歌名与控件组之间并右对齐，上一首/播放/下一首三键可用；播放页顶部下滑可关闭回首页，迷你栏上滑可打开播放页；封面光环同心；播放页控件呼吸动效连续抓帧测得播放键尺寸在 258–266px 间随相位变化；喜欢按钮为偏方 Cookie4Sided。实验前备份 commit `56634f6`、分支 `backup/expressive-pre-shapes-20261224` 与同名 tag 保持不变，可随时回退。

### 9.8 第五轮重做：播放页 8 组重做与长按封面流星收藏
计划文档：`docs/ASMusic-Player-Redesign-Plan.md`。本轮先在实验分支建立新回退点：commit `b12dc20`（`checkpoint: 播放页重做前 Expressive 实验现场快照（2026-12-24）`），分支/标签 `backup/expressive-pre-player-redesign-20261224` 指向同一提交；旧回退点 `56634f6` / `backup/expressive-pre-shapes-20261224` 保持不动。回退时可 `git switch backup/expressive-pre-player-redesign-20261224`（或 `git restore --source=b12dc20 -- <file>` 单文件回退）。

- 去呼吸与去光环：删除播放页控件组的 `rememberInfiniteTransition` 呼吸动画与播放键光环（仅保留封面本身的轻微呼吸）；删除播放页封面后方的旋转光环；删除 `DetailScreens.kt` 详情头图（歌单/专辑/歌手共用）封面背后错位下移的 `haloShape` 底形，真机歌单详情确认封面为独立形状、无错位底形。
- 底栏调深与三件套同行：底部控制行拆为左侧 `Cookie7Sided` 播放模式、中间 56dp 胶囊底栏（评论/歌词/下载/分享四按钮）、右侧 `Cookie9Sided` 播放队列，三者同高、间距 8dp、互不合并，右上角不再放列表按钮；胶囊底栏容器改为更深的主题色（亮色 `lerp(secondaryContainer, primary, 0.20)`、暗色 `lerp(secondaryContainer, primaryContainer, 0.35)`），零阴影，左右形状按钮用 `primaryContainer/onPrimaryContainer`。
- 巨大翻页控件：新增 `screens/PlayerControls.kt` 的 `PlayerStage`：左侧 `Cookie4Sided` 上一首、右侧 `Cookie6Sided` 下一首，尺寸 `min(maxWidth*0.42, 196dp)`，分别向屏幕外偏移 `shapeSize/3`、只露出 2/3；图标向屏幕内偏移 `shapeSize/6`，位于“可见区域与屏幕边缘”的水平中心。中间歌名/歌手·专辑居中放在两侧形状之间的文本车道（`padding = 可见宽度 + 10dp`），最多 2 行歌名 + 1 行支持信息并省略，真机长标题“沉溺（你让我…”换行后未侵入两侧形状。
- 播放进度胶囊：新增 `PlaybackCapsule` 替换原独立进度条与播放键：72dp 高、28dp 圆角的圆角矩形长条，底 `primary`、已播部分 `lerp(primary, onPrimary, 0.26f)`、图标 `onPrimary`；点按切换播放/暂停；长按 500ms 后放大 1.04 并隐藏播放/暂停图标，显示 4dp 竖向滑块，上方弹出 `inverseSurface/inverseOnSurface` 圆角气泡显示“当前 / 总时长”，拖动松手调用 `seekToFraction`；保留播放/暂停语义、进度范围语义及“快进/快退百分之十”无障碍动作。
- 顶栏红心：右上角原列表入口替换为 `ShapedIconButton` 红心（`Cookie4Sided` 偏方形轮廓，选中填充 `primary` + 实心红心图标，语义“喜欢/取消喜欢”）；原评论、歌词、下载、分享与队列逻辑保持可用。
- 长按封面流星收藏：新增 `screens/CoverMeteor.kt`（`CoverMeteorState` 状态机 + `CoverMeteorOverlay` 画布，位于播放页渐变背景之后、封面与控件之前绘制，因此流星从封面背后向四周射出）。未喜欢时，长按封面 500ms 进入蓄力，1.5s 内封面逐渐放大（最多 +12%）并从封面边缘 360° 持续发射且发射频率随蓄力平方增长（`4 + 84·c²` 条/秒，上限 220 颗），蓄满时触发双冲击波 + 88 颗流星爆发、封面弹一下并完成收藏（`toggleLike` 并提示“已加入我喜欢的音乐”）；提前松手取消蓄力并弹簧收回、不收藏；已喜欢时只提示“《曲名》已在喜欢的音乐中”，不取消喜欢；切歌和重置时清空粒子。流星颜色改为高饱和主题色 + 封面彩色取色（带色相偏移的蓝/青/金/粉/薄荷与主题 tertiary），亮头白芯 + 多段渐变拖尾；减少动态模式长按直接完成收藏、不播放连续动画。
- 顺带修复：首页“每日精选/心动模式”两卡标题被右侧“查看歌单/心动歌单”按钮挤压成“每日…”的问题——把链接按钮移到顶部标签行、标题独占下一行（两卡仍等高并排）；真机确认完整显示“每日精选”“心动模式”。清理 `PlayerScreen.kt`、`DetailScreens.kt`、`HomeScreen.kt` 中因重做产生的无用 import。
- 自动化：新增 `CoverMeteorStateTest` 5 项（蓄力粒子随进度增长且封顶、爆发冲击波/88 粒子及淡出停止、重置清空、无封面边界不生成、流星配色高饱和且互不重复）；`ExpressiveAppRobolectricTest` 新增 1 项，覆盖新播放页巨大上一首/下一首点击切歌、顶部唯一红心喜欢/取消喜欢、“播放模式：列表循环→单曲循环”切换、进度胶囊范围语义与“快进百分之十”动作；`ExpressiveAppRobolectricTest` 原有 17 项（含 700dp/840dp 宽屏、200% 字体、RTL、评论、首页双卡）继续通过。`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest`（共 43 项）、`:androidApp:assembleExpressiveDebug` 通过。
- 真机走查（`e91fb0f`，1440×3200 @560dpi）：首页两卡完整标题且等高；进入歌单详情无错位底形；迷你栏上滑打开播放页、顶部栏下滑关闭；巨大上一首/下一首点击切换正常（含两行长标题不越界）；底栏循环模式按钮切换后图标变化并提示“单曲循环”、队列面板显示“300 首 · 单曲循环”；底栏评论打开评论 Sheet、歌词打开全屏歌词、下载提示入队、分享提示正在准备歌词分享图，均能正常返回；长按封面蓄力/满蓄力彩色流星爆发、红心变实心并提示“已加入我的喜欢的音乐”，已喜欢长按仅提示不取消，短按未蓄满松手不收藏；长按播放胶囊放大隐藏图标并显示“当前 / 总时长”气泡、拖动松手正常（前轮已验）。真机停留在播放页（悬溺已取消喜欢、歌曲播放中）。

### 9.9 第六轮：律动封面、随机 Morph、自选封面形状与一体化播放容器
计划文档：`docs/ASMusic-Rhythm-Shapes-Plan.md`。本轮回退点：commit `c33c817`，分支/标签 `backup/expressive-pre-rhythm-shapes-20261224`；更早的 `b12dc20`、`56634f6` 备份保持不变。知识库依据：`01-Foundations/spacing.md`（8dp 基线、16dp 结构间距）、`color-system.md`（动态装饰只用主题色角色）、`shape-system.md`（大容器不直接拉伸 MaterialShapes，形变用原生 `androidx.graphics.shapes.Morph` + Compose spring）、`motion.md` 与 Material3 容器转换/Compose `SharedTransitionLayout` 官方调研结论（单一可交互进度驱动连续容器）。

- 封面律动与同形波纹：新增 `design/MusicPulse.kt`，播放且非减少动态时由帧时钟驱动 0.56s 的纯视觉节拍（奇偶拍 1/0.72 accent），暂停或减少动态归零；封面在既有呼吸上叠加最多 +2% 的节拍缩放；`screens/CoverRhythm.kt` 用当前封面 Shape 的 Outline Path 在封面后方绘制 3 圈错相的 `primary/tertiary` 主题色描边波纹，随节拍扩散并渐隐，暂停/减少动态时静止。
- 主题色流星与红心：`CoverMeteor` 改为仅使用主题 `primary/secondary/tertiary` 派生的 12 色亮/中/暗色板，不再混入封面取色；播放页右上红心选中/未选中分别用 `primary/onPrimary` 与 `primaryContainer/onPrimaryContainer` 并随播放页主题（含封面取色模式）经 `animateColorAsState` 过渡。
- 上一首/下一首随机原生 Morph：形状池取 Cookie4/6/7/9/12、PuffyDiamond、Slanted、Sunny；切歌时用 `Random` 重选一对互不相同且避开上一对的形状，`rememberMorphingShape` 用 AndroidX `Morph` + Material3 `toPath` + 原生 spring 形变（减少动态直接切换）；两侧控件与封面共享同一呼吸/节拍相位。
- 自选播放页封面形状：新增 `PlayerCoverShapeOption` 9 项（自动跟随歌曲 + 8 个 MaterialShapes），`UiPreferences.playerCoverShape` 持久化到 SharedPreferences（`player_cover_shape`），`LegacyMusicAdapter`/`FakeMusicPorts`/`AppController` 全链路接线；播放页顶栏右侧新增跟随当前形状的形状态按钮，打开三列九宫格 `PlayerCoverShapeSheet`，选中后封面与波纹、流星边界同步变形并落盘，重启与切歌保持。
- 播放胶囊间距：`PlaybackCapsule` 与底栏之间按知识库结构间距由 2dp 调为 16dp；新增通用 `components/SeekCapsule.kt` 供播放页与迷你栏复用（点按切线、长按放大隐藏图标/显示滑块+上方时长气泡、拖动松手 seek，保留进度范围与快进/快退无障碍语义）。
- 一体化播放容器：新增 `design/PlayerSheetState.kt` 与 `ExpressivePlayerSheet.kt`。手机端首页+迷你栏+导航栏常驻，单一 `progress`（0=迷你栏、1=全屏）驱动 overlay 容器几何：迷你栏矩形连续插值到全屏、圆角 28/28/12/28→0、底栏主题色→播放页 `surface`（由播放页回传，兼容封面取色主题）；内容层用同一圆角路径裁剪并在 `[0.38,0.88]` 淡入由 0.94→1 缩放，迷你栏在 `[0,0.16]` 交叉淡出，起止帧重合。迷你栏上滑/播放页全屏任意位置（歌词、评论、队列等模态开启时除外）下滑、顶部箭头、系统返回全部写同一状态；展开阈值 0.24、收起阈值 0.82，drag 在 draw/graphicsLayer lambda 中读取避免逐帧重组；宽屏保留原侧栏逻辑。
- 迷你栏进度胶囊：旧 `MiniPlayerProgressBar` 替换为 `SeekCapsule`（24dp 高、最大圆角、轨道与迷你底栏同色、已播更亮、无图标、语义“播放进度”），长按放大 1.08 倍显示手柄与上方溢出气泡，点按只切换播放不打开播放页。
- 自动化：新增 `MusicPulseAndSheetTest` 5 项（节拍信封/时钟、skipPair 随机互异且避开上一对、封面形状选项 9 项与解析、sheet 拖动 clamp 与减少动态 settle）；`ExpressiveAppRobolectricTest` 追加 3 项（迷你进度点按切换不展开播放页、形状面板选择写偏好并关闭、收起按钮动画回首页且播放继续），原有 43 项（含宽屏、字体、RTL、评论、首页）继续通过；`CoverMeteorStateTest` 更新主题色断言。`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（共 51 项，0 失败）、`:androidApp:assembleExpressiveDebug` 全部通过。
- 真机走查（`e91fb0f`，1440×3200 @560dpi）：首页与迷你栏正常；迷你进度点按切换且不误开播放页；长按出现 1:57/3:41 气泡与手柄、1.08 倍缩放完全落在迷你栏内不溢出面板；迷你栏上滑容器连续生长中段与全屏展开；播放页全屏下滑容器收缩裁剪回首页；顶栏箭头收起；形状面板选择 PuffyDiamond 后封面与波纹同步变形并落盘 `player_cover_shape=puffy_diamond`，重启/切歌保持且翻页 shape 随机变化；红心、主题色波纹与节拍律动正常。截图见会话 `shots/v8-*.png`、`v9-home.png`、`v9-mini-scrub.png`、`v9-after-scrub.png`。

### 9.10 第七轮：真实音频律动、三层迷你进度、歌词页预测返回与官方按压反馈
计划文档：`docs/ASMusic-RealAudio-Lyrics-Back-Plan.md`。回退点：commit `8883425`，分支/标签 `backup/expressive-pre-real-audio-lyrics-20261224`。知识库依据：`01-Foundations/motion.md`（Expressive fast spatial `dampingRatio=0.6f, stiffness=800f`，按压缩放 0.96，减少动态降级 `snap()`）、`01-Foundations/interaction-states.md` 与 `02-Components/buttons.md`（pressed 状态层 10%、保留涟漪、预测性返回支持组件）。

- 真实音频驱动的非固定节拍律动：`androidApp` 侧新增 `LegacyAudioAnalyzer`，用 Media3 `AudioProcessor` 在解码后旁路采样 PCM，计算低频/中频/高频 RMS 能量，经 `AudioReactivePort` 送到 UI；`MusicPulse` 重写为平滑能量 + 自适应基线 + onset 起始点检测，波纹由 onset 事件队列不定时触发，封面/巨大翻页控件呼吸跟随真实能量；暂停、切歌或减少动态时归零。
- 迷你播放器三层结构与长按调时长：Layer 1 底层形状背景；Layer 2 进度按同一 shape 裁剪覆盖整个宽度的底层；Layer 3 放封面/信息/控件/歌词，正常状态无缝融合。长按整条迷你栏隐藏 Layer 3，在播放器外上方升起更大的时间气泡并横向拖动 scrub，松手 seek 后恢复；不再做整条放大，也移除了点进度暂停。
- 歌词页合并、模式记忆与预测性返回：新增 `screens/LyricsOverlay.kt`。全屏歌词作为自下而上弹簧进入的覆盖层，`PredictiveBackHandler` 把系统返回手势 progress 1:1 写入页面位移（`progress.snapTo(1f - event.progress)`），取消回弹、提交滑出后关闭，返回键走同一路径；`UiPreferences.lyricsImmersive` 持久化到 SharedPreferences（`lyrics_immersive`），顶栏“普通 / 沉浸”分段一点切换并在重进时保持；沉浸页保留同一退出/返回路径。播放页 `PlayerSheetState` 的返回进度也接入 `PredictiveBackHandler`，宽屏队列面板与侧栏各有独立返回处理。
- 沉浸歌词质感与黑白控件：顶栏改为黑到透明纵向渐变，底部加透明到黑渐变；新增与普通页同款的进度条 + 上一首/播放/下一首控件，固定黑白配色不跟随主题；`ExpressiveSeekBar` 开放 `progressColor/trackColor` 供两套配色复用；进入沉浸时隐藏系统栏并记录/恢复原浅色状态栏图标设置，首帧用组合时捕获的 status/navigation inset 锁定顶栏与底栏位置，避免 inset 归零导致图标压状态栏。
- 官方物理按压反馈：新增 `components/PressFeedback.kt`（`collectIsPressedAsState` + `spring(0.6f, 800f)` 缩放至 0.96，减少动态 snap；`ExpressiveIconButton` 保留 M3 默认 10% 状态层/涟漪）；接入顶栏图标、红心/形状按钮、巨大上一首/下一首、播放暂停胶囊、底部工具栏、歌词页顶栏与播放控件；`SeekCapsule` 点按时 0.96 弹簧缩放 + 10% 状态层，长按 scrub 放大与点按 toggle 行为保持不变。
- 自动化：`ExpressiveAppRobolectricTest` 新增 `lyricsModeSwitchPersistsAndKeepsTransportControls`（进入歌词、切换沉浸落盘、黑白同款控件存在、退出重进保持偏好、切回普通）；同时修复迷你栏根语义 `mergeDescendants = true` 使既有文本点击用例继续通过。`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（共 52 项，0 失败）、`:androidApp:assembleExpressiveDebug` 全部通过。
- 真机走查（`e91fb0f`，1440×3200 @560dpi）：真实播放歌曲时封面外出现不规律主题色波纹（`v10-player-1/3.png`），暂停静止；迷你栏三层进度满宽填充，长按隐藏第三层并在外部显示大气泡 `0:53 / 4:19`（`v10-scrub.png`）；播放页打开、普通/沉浸切换与落盘、退出重进保持、系统返回键关闭歌词均通过（`v11-*`、`v11b-*`）；沉浸页 inset 修复后顶栏位于状态栏下方、底部黑白控件与安全区正常（`v11b-immersive.png`、`v12-final-immersive-2.png`）；播放页播放胶囊长按进入 scrub 显示时间气泡与滑块（`v11b-press-capsule.png`）。首次切入沉浸 WebView 加载前有约 2–3 秒黑帧，加载完成后歌词与渐变正常。
- 已知验证限制：adb `input motionevent` 注入的边缘拖动未能触发系统预测返回手势，因此歌词页/播放页预测返回的“跟手中段与取消回弹”仅通过代码路径、单测与 `KEYCODE_BACK` 提交路径验证，未在真机录到预测返回跟手帧；宽屏队列面板返回分支仅代码实现，未在真机走查。

### 9.11 第八轮：律动门槛、翻页形状裁切、迷你栏慢速上滑卡死、歌手/专辑控件与评论图标对齐
回退点：commit `33b0db7`，分支/标签 `backup/expressive-pre-round8-20261224`。知识库参考：`02-Components/chips.md`（32dp 容器、18dp 图标、主题色角色）、`01-Foundations/icons.md`（同一套图标保持统一风格与视觉体量，允许不扭曲几何的光学修正）、`01-Foundations/interaction-states.md`。

- 真实音频律动更易触发：`MusicPulseState` 过门槛由 `baseline+0.115 / rise 0.06 / drive 0.34 / gap 0.14` 降到 `baseline+0.052 / rise 0.025 / drive 0.22 / gap 0.11`，基线自适应上下速率改为 1.1 / 0.4；`LegacyAudioAnalyzer` 把归一化上限从 -10 dB 放宽到 -4 dB（6 dB 余量）并下调低/中/高频增益（1.6 / 1.3 / 2.0），避免母带响度把 bass/level 顶到 1.0 饱和而压平能量上升。新增单测验证 0.28 的中等能量上升也能触发 ripple。
- 翻页 MaterialShapes 裁切修复：逐一计算 `skipShapePool` 的归一化边界均在 [0,1] 内（`Cookie4Sided`、`PuffyDiamond`、`Sunny` 等恰好触边），裁切来自 `PlayerStage` 外层 `BoxWithConstraints` 与内层 lane 的 `clipToBounds()` 把呼吸/律动/按压放大后的形状切片。移除两处裁剪，文字区左右安全距由 `visibleWidth + 10dp` 加到 `+16dp`。真机播放态确认 Cookie/Slanted/Puffy 等边缘完整，且标题、歌手/专辑控件不贴边。
- 迷你播放器慢速上滑卡死修复：根因是 `withTimeoutOrNull(longPressTimeoutMillis)` 包住了整个初始等待和拖拽循环；上滑持续时间超过长按超时后，拖拽循环在 `awaitPointerEvent` 处被超时取消，`beginDrag()` 留下的 `overlayActive=true` 与半开 progress 永远等不到 `openPlayer/settle`，此时 `playerExpanded` 仍为 false，系统返回也无法触发收起。重构为超时只保护滑前面的检测阶段，识别为垂直拖拽后立即跳出超时作用域再单独跑拖拽循环（并按 down 起点计入首段位移）；返回处理补兜底：`PlayerScreen` 的 sheet `PredictiveBackHandler` 在 `!playerExpanded` 时直接 `settle(0)`，`AppShell` 返回在残留 overlay 时优先收起。真机 `e91fb0f` 复测：650ms 按住后移动回弹/scrub 正常、1.5s 慢速上滑完整展开、普通快速上滑展开、系统返回正常收起。
- 播放页歌手/专辑控件：歌名下方纵向排列两枚 32dp 胶囊控件（18dp Person / Album 图标）。歌手使用 `primaryContainer` 底 + `onPrimaryContainer.copy(alpha=0.78f)` 淡色文字，专辑使用 `primary` 底 + `onPrimary` 深色文字，均带官方 0.96 按压反馈与涟漪。点击通过 `ArtistUi` / `PlaylistUi(kind=Album)` 构造 `ArtistDetail` / `AlbumDetail` 路由；手机形态先 `closePlayer()` 收起到迷你栏再跳转，宽屏 dock 保留播放页；本地歌曲保留展示但不可跳转。新增 Robolectric 用例覆盖歌手/专辑详情跳转与播放页收起。
- 评论图标视觉对齐：真机截图像素测量显示 `ChatBubbleOutline` 是底栏四个图标中唯一的描边版，且其指向尾部导致视觉重心比其余三个图标高约 4px（≈1.2dp）。按图标规范统一为同组填充风格 `Icons.Rounded.ChatBubble`，再对不对称气泡做不动几何的光学下移 `1.5dp`；复测暗像素重心：评论 156.3、字幕 155.3、下载 156.2、分享 157.1（同一基线，差 <2px）。
- 自动化：`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（54 项，0 失败，新增歌手/专辑跳转与低门槛律动两个用例）、`:androidApp:assembleExpressiveDebug` 全部通过。真机走查截图：`r8-fix-hold650.png`、`r8-fix-swipe1500.png`、`r8-playing-a/b/c.png`、`r8-player-natasha.png`、`r8-artist-page.png`、`r8-album-page3.png`、`r8-back-from-player.png`、`r8-quick-swipe-open.png`、`crop-toolbar-r8.png`。

### 9.12 第九轮：悬浮底栏、发现页分段按钮、迷你栏长按修复与随机静态形状时间气泡

回退点：commit `c3e8b39`，分支/标签 `backup/expressive-pre-round9-20261224` / `expressive-round9-base-20261224`。知识库参考：`02-Components/navigation-bar.md`、`02-Components/button-group.md`、`01-Foundations/shape-system.md`（12dp/28dp 均属圆角十档合法值；马甲形变只用于交互状态/进行中/环境变化，不用于本处静态气泡）。

- 悬浮导航底栏：新增 `ExpressiveShapes.floatingNavigationBarShape`（`topStart/topEnd=12dp` 小圆角、`bottomEnd/bottomStart=28dp` 大圆角）。`AppNavigationBar` 改为 `Surface` 包裹的原 `NavigationBar`：`surfaceContainerHigh`、零阴影、`WindowInsets(0)`、外置 `padding(start/end=16dp, top=4dp, bottom=8dp)`，选中/未选/指示器角色与四项导航语义保持不变。迷你播放器 `playerBarShape` 左下角由 28dp 改为 12dp，与右下角一致。
- 发现页分类按钮组：`Components.kt` 新增 `ExpressiveScrollableSegmentedControl`（横向滚动 `Row` + `ToggleButton` + 全圆角 `ToggleButtonShapes`，高 40dp、水平内边距 18dp、间距 8dp、列表左右 16dp，选中 `primary/onPrimary`、未选 `surfaceContainerHigh/onSurfaceVariant`），`DiscoverScreen` 替换原 `LazyRow + FilterChip`，筛选逻辑与状态不变，视觉对齐音乐库分段按钮。
- 迷你播放器长按修复：重构 `SeekCapsule` 手势——向上滑打开播放页的识别只接受向上位移，长按后的水平/向下抖动阈值放宽到 `touchSlop * 2.5f`；长按等待超时后拖动以最后触点 x 为原点避免进度跳变；`scrubbing` 用 `try/finally` 保证取消/松手后一定恢复第三层。长按触发时第三层隐藏，第二层满宽进度条露出，播放器外上方出现时间气泡，横向拖动实时 seek。
- 随机静态 MaterialShape 时间气泡：新增 `components/ScrubTimeBubble.kt`（136×84dp、`inverseSurface/inverseOnSurface`、零阴影）；第一行当前时间用大号 `titleLargeEmphasized` + `tnum`，第二行“总长 M:SS”用小号 `labelMedium` 72% 不透明度。`ExpressiveShapes.bubblePool` 收录 Cookie4/6/7/9/12、PuffyDiamond、Slanted、Sunny，`randomBubbleShape(exclude)` 每次长按触发时随机选形并避开上一次；拖动全程不 morph。迷你播放器与播放页 `SeekCapsule` 共用该气泡。
- 悬浮底栏联动修复：`SnackbarHost` 底距按实际底部占用动态计算（前台页 `92dp` + 迷你栏 `72dp` + `12dp`），避免消息盖住迷你播放器控件；切换 Tab 或 push/pop 路由时主动 `dismiss` 当前 snackbar，防止上一页的瞬态消息覆盖新页面底部内容。
- 自动化：`ExpressiveAppRobolectricTest` 新增 `miniPlayerLongPressHidesLayerThreeAndShowsScrubBubble`（长按 700ms 出现“总长 3:34”且标题语义清除，拖到 75% 松手 seek 落在 45–65s）与 `playerCapsuleLongPressShowsScrubBubbleAndSeeks`（播放页胶囊长按出气泡、拖到 80% 松手 seek >150s）；`MusicPulseAndSheetTest` 新增 `randomBubbleShapeStaysInPoolAndAvoidsRepeatingPrevious`。`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（57 项，0 失败）、`:androidApp:assembleExpressiveDebug` 全部通过。
- 真机走查（`e91fb0f`，1440×3200 @560dpi）：首页底栏悬浮显示上 12dp 小圆角、下 28dp 大圆角，迷你播放器左右下角均为小圆角；发现页分类为可横向滚动的音乐库同款 pill 按钮组；迷你栏静止长按 1.4s 与长按带轻微抖动后拖动均稳定隐藏第三层、露出第二层进度条与播放器外气泡，多次长按气泡形状随机变化（Cookie / PuffyDiamond / Slanted）且拖动过程无形变，文字清晰未被异形裁切；播放页播放胶囊长按气泡正常（`1:46 / 总长 2:30`）并随拖动更新。截图：`r9new-home.png`、`r9new-discover.png`、`r9new-longpress.png`、`r9new-scrub.png`、`r9new-player.png`、`r9new-cap.png`、`r9new-capdrag.png`。

### 9.13 第九轮补充：气泡等比 MaterialShape 与主题色、迷你栏对齐悬浮底栏

回退点：仍为第九轮基线 `c3e8b39`（`backup/expressive-pre-round9-20261224`）；上一提交 `3798f03` 为补充前现场。

- 气泡等比不形变：`ScrubTimeBubble` 从 `136×84dp` 横向矩形改为 `112×112dp` 正方形画布，并去掉 `width/height` 参数改为单一 `size`。MaterialShapes 的归一化网格为 1:1，方形边界下 `toShape()` 的横纵缩放系数完全相同，因此任何随机形状都只等比缩放、不会被横向拉伸或纵向压扁；文案在正方形内居中排版，`水平内边距 18dp`。`SeekCapsule` 的 reserve 高度与越界偏移、迷你栏的气泡横向定位都改用统一的 `bubbleSize`。
- 气泡跟随主题色：`ScrubTimeBubble` 不再使用 `inverseSurface/inverseOnSurface`，亮色主题采用 `primary/onPrimary`，暗色主题采用 `primaryContainer/onPrimaryContainer`，与无阴影主题色播放器的角色体系一致；文字仍保持 `tnum` 等宽数字与两行层级。
- 迷你栏对齐悬浮底栏：`AppShell` 中迷你播放器外边距由 `horizontal 8dp / vertical 6dp` 改为与导航栏相同的 `start/end=16dp`，`MiniPlayerBar` 的 `ShapedPanel` 与内层内容行固定 `80dp` 高，与悬浮 `NavigationBar` 的 80dp 视觉高度、左右边界完全一致；中间间距 8dp（迷你栏底 4dp + 导航栏顶 4dp）。Snackbar 动态底距中迷你栏占用同步更新为 `88dp`。
- 长按不改变进度条高度：迷你栏第三层仅做透明度隐藏、第二层进度始终 `matchParentSize` 铺满 80dp 正常栏高；长按 scrub 不缩放、不加高。新增单测断言长按前后迷你栏高度一致。
- 自动化：`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（57 项，0 失败）、`:androidApp:assembleExpressiveDebug` 通过。
- 真机走查（`e91fb0f`）：UI 层级实测迷你播放器 `[56,2514][1384,2794]`、悬浮导航栏 `[56,2822][1384,3102]`，宽度均 1328px、高度均 280px（80dp），左右边界完全对齐；长按迷你栏第三层隐藏、第二层仍为 80dp 高，气泡为正方形主题色等比 MaterialShape（`1:46 / 总长 2:30`），拖动后位置跟随、形状不形变；播放页播放暂停胶囊长按同样显示主题色等比气泡（`1:01 / 总长 2:30`）。截图：`r10-home.png`、`r10-longpress.png`、`r10-longpress-drag.png`、`r10-player.png`、`r10-cap.png`、`r10-capdrag.png`。

### 9.14 第九轮补充二：真浮动底栏、播放页气泡不占布局与 1:1 描边气泡

回退点：上一提交 `92b8dda`；第九轮基线备份 `backup/expressive-pre-round9-20261224`（`c3e8b39`）保持不动。

- 去掉底部大底：手机布局由 `Column { AppContent(weight); Mini; Nav }` 改为 `Box { AppContent(fillMaxSize); Column(Alignment.BottomCenter) { Mini; Nav } }`，页面内容真正铺满并滚动到悬浮播放器/底栏下方，圆角外侧、两栏之间与列表底部均可透出内容；宽屏仍保留原侧栏/底栏分离布局。新增 `design/ExpressiveLayout.kt` 的 `LocalBottomOverlayInset`，手机布局按实际悬浮占用（迷你栏 `88dp`、导航栏 `92dp`）注入，首页/发现/音乐库/我的/搜索/详情/设置/账号/统计/自检的列表 `contentPadding.bottom` 叠加该值，保证最后一条内容可完整滚出悬浮栏上方。
- 播放页气泡不再挤压布局：`PlaybackCapsule` 的 `SeekCapsule` 改为 `reserveBubbleSpace = false`，根高度从 `112+10+72=194dp` 恢复为胶囊自身 `72dp`；气泡从胶囊上方向外绘制并允许盖住歌手/专辑控件与文字，长按前后封面、翻页控件与底栏位置不变。
- 两侧气泡统一 1:1 与主题色描边：`ScrubTimeBubble` 增加 `wrapContentHeight(unbounded = true, align = Alignment.Top)`，避免父级固定高度（迷你栏 80dp、播放页胶囊 72dp）把 112dp 方形画布纵向压扁——此前迷你栏气泡因此实际渲染为 112×80dp 的拉伸形状；现在迷你栏与播放页气泡均以完整 112×112dp 正方形测量。两个气泡共享 2dp 描边：亮色主题为 `lerp(primary, onPrimary, 0.36)` 的亮主题色，暗色主题为 `primary`。
- 自动化：更新测试滚动点击辅助方法在 `performScrollTo` 后走语义点击，避免列表最后一行在视口底部被悬浮栏挡住时测试误触；`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（57 项，0 失败）、`:androidApp:assembleExpressiveDebug` 通过。
- 真机走查（`e91fb0f`）：首页卡片与热门封面真实滚动/显示在悬浮迷你栏与导航栏下方，圆角外及两栏间可见内容；迷你栏静止长按后第二层仍为 80dp 高，气泡洪泛填充测得 `372×372px`（含 2dp 描边后 `386×386px`，比例 1.0）并带亮主题色描边；播放页长按前后布局位置一致，气泡正方形带描边浮在胶囊上方并盖住歌手/专辑控件。截图：`r11-home.png`、`r11-longpress2.png`、`r11-player.png`、`r11-cap.png`。

### 9.15 第九轮补充三：播放页翻页控件与歌曲信息整组自动居中

- 问题：`PlaybackCapsule` 取消气泡预留高度后，手机端播放页 `weight(1f)` 封面区吸收全部剩余高度，`PlayerStage`（上一首/下一首 + 歌名/歌手/专辑整组）紧贴播放暂停胶囊上方。
- 修复：手机端播放页将封面与 `PlayerStage` 放入胶囊上方的同一个自适应区域。按可用高度与宽度计算封面尺寸（宽/高不够时自动缩小，最高 `340dp`），跳过控件与歌曲信息作为一个整体始终位于封面底部与播放暂停胶囊顶部之间的垂直中点：上下间距 `stageGap = (availableHeight - topGap - artSize - stageHeight) / 2`，`PlayerStage` 顶部偏移为 `topGap + artSize + stageGap`；封面距顶栏保留 `12dp`，胶囊与底栏布局保持不变。
- 验证：新增 Robolectric 用例 `playerStageIsCenteredBetweenCoverAndPlaybackCapsule` 断言该组到封面底部与胶囊顶部的上下间距一致且大于 `24px`。`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（58 项，0 失败）、`:androidApp:assembleExpressiveDebug` 通过。
- 真机走查（`e91fb0f`）：无障碍节点实测封面底部 `y=1538`、胶囊顶部 `y=2612`、上一首/下一首图标中心 `y=2075`（恰为中点 `2075`）；长按胶囊气泡浮出时布局位置不变。截图：`r12-home.png`、`r12-player.png`、`r12-cap.png`。

### 9.16 转正合入 `expressive` 正式分支

- 合入前在 `expressive` 当前提交 `8afc819` 建立备份分支 `backup/expressive-pre-promote-20261224` 与标签 `backup-expressive-pre-promote-20261224`，随时可整分支回退；`experiment/material-shapes` 保留在 `1f2cf2e` 作为过程现场。
- 在 `expressive` 上以 `--no-ff` 合入 `experiment/material-shapes`，生成合并提交 `0e213cf`（`merge: 将 MaterialShapes 实验 UI 转正为 expressive 正式界面`）；`main` 保持不动，仍作为 classic 归档。
- 转正后在同一代码上复验：`:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`（58 项，0 失败）、`:expressive-ui:compileDebugAndroidTestKotlin`、`:androidApp:testExpressiveDebugUnitTest`（195 项，0 失败）、`:androidApp:assembleExpressiveDebug` 与 `:androidApp:assembleExpressiveRelease` 全部通过，确认实验 UI 已是官方 `expressive` 分发代码的一部分。
