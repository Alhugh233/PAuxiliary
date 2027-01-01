# PAuxiliary

**简体中文** | [English](README.en.md) | [日本語](README.ja.md)

PAuxiliary 是适用于 [Pixiv](https://play.google.com/store/apps/details?id=jp.pxv.android) (jp.pxv.android) 的 LSPosed 辅助模块。

> **注意**：本模块基于 Vibe Coding 开发，代码质量参差不齐，请谨慎使用。

### 功能

- **热门排序无限试用** — 热门度排序搜索的 7 天试用永不过期；高级版账号保留 Pixiv 原有逻辑，不受该 hook 影响。

- **去广告** — 默认开启，可在模块设置中关闭。隐藏 Pixiv 的列表信息流、作品详情、浮层和插屏广告。通过 DexKit 按结构定位广告启用判断，不依赖固定混淆类名，也不修改全局远程配置。

- **PID 查询** — 主搜索页顶栏新增「PID」分段，进入独立 PID 搜索页。输入 PID 后点击一次「搜索」，会同时查询插画/漫画、小说、用户、漫画系列和小说系列，结果以卡片展示，点击卡片进入对应详情页。作品卡片显示预览图；用户卡片显示头像、账号、简介、作品数/小说数/关注数，高级版账号带 Premium 标记。另有「直接打开」按钮，弹窗选择插画/漫画、小说、用户、漫画系列、小说系列后直接跳转。搜索结果页不会添加 PID 分段。

- **浏览记录解锁** — 非高级版也可以打开 Pixiv 原生的浏览记录入口。默认开启，可在模块设置中关闭；列表内容仍取决于 Pixiv 服务端返回。

- **本地浏览记录** — 浏览记录页顶部新增「Pixiv 官方 / 本地」切换。本地页复用 Pixiv 原生历史列表（原生历史 adapter 与原生 item 布局）；浏览记录写入 MMKV，作品元数据按需通过 App API 补全。本地模式支持长按单个作品「删除此记录」，确认后删除并同步写入删除标记。非高级版默认进入本地页。
两个顶栏只切换数据来源：服务端历史 / 本地 MMKV；列表 UI 仍然是 Pixiv 原生历史页。

- **GitHub 云同步** — 模块设置中可配置 GitHub 仓库、分支、文件路径和 Token，把本地浏览记录双向合并到仓库内的 JSON 文件。支持手动同步、启动/打开浏览记录页/新增记录后自动同步、每 6 小时定时同步。Token 使用 Android Keystore 加密，仅保存在本机，不会写入同步内容。

- **封面特殊标签** — 在插画封面左下角显示 `R18`、`R18G`、`AI` 标签，方便快速识别。默认开启，可在模块设置中关闭。

- **R18/R18G 模糊** — 对 R18/R18G 的插画封面和作品详情预览图进行模糊处理，模糊半径可调（5–50dp，默认 24dp）。默认开启，可在模块设置中分别关闭封面模糊和详情模糊。Android 12 及以上使用 `RenderEffect` 实时模糊；Android 11 及以下使用降低透明度与深色滤镜兜底。

- **模块设置** — 侧边栏新增「模块设置」入口，打开模块自己的全屏 Compose Material 3 Expressive 设置页，包含「配置」和「关于」两个 Tab：
  - 可开关：去广告、封面特殊标签、封面模糊、详情预览模糊、M3E 弹窗、浏览记录解锁
  - 可调：模糊半径
  - 始终开启：PID 搜索、模块设置入口、作品详情弹窗、试用绕过

- **趋势标签长按** — 在搜索页长按趋势标签，弹出操作菜单：搜索该标签、跳转到示例作品、查看作品信息。普通点击仍保持原搜索行为。

- **M3E 弹窗** — 默认关闭。开启后把 Pixiv 自带的标题/正文/按钮提示框和列表菜单替换为 Material 3 Expressive 风格，列表菜单使用底部 Sheet。更改开关后需重启 Pixiv 生效；自定义 View、Spinner 和溢出菜单暂保持原生。

- **作品详情查看** — 长按作品 → 菜单新增「查看详情」。弹窗显示作品名称、作者名称、作品 PID、用户 PID，支持长按复制。

- **显示设置** — 侧边栏保留「显示设置」选项，点击打开网页版浏览与显示设置。

- **多语言** — 跟随 Pixiv 当前语言，内置 English / 简体中文 / 日本語。

### 截图与演示

#### 界面

<table>
<tr>
<td><img src="images/pid-search.png" width="260" alt="PID 搜索与直接打开"></td>
<td><img src="images/module-settings-entry.png" width="260" alt="模块设置入口"></td>
</tr>
<tr>
<td><img src="images/r18-blur.png" width="260" alt="R18 封面模糊与标签"></td>
<td><img src="images/trial-bypass.png" width="260" alt="热门排序试用"></td>
</tr>
</table>

#### GIF 演示

**PID 全类型搜索与直接打开**

<img src="images/pid-search-demo.gif" width="300" alt="PID 搜索演示">

**M3E 弹窗与作品详情**

<img src="images/m3e-dialogs-demo.gif" width="300" alt="M3E 弹窗与作品详情演示">

**趋势标签长按跳转作品**

<img src="images/trend-tag-demo.gif" width="300" alt="趋势标签长按演示">

### 工作原理

| 功能 | Hook 目标 | 搜索方式 |
|---|---|---|
| 试用天数 | `su3.q()` | DexKit: `86400000L` 数字 + `SharedPreferences.getLong` 调用 + `long()` 方法签名多重条件 |
| 去广告 | 列表 / 详情 / 浮层 / 自服务广告与插屏广告的启用判断 | DexKit 用 `AccountManager` 字段 + `"isPremium"` 定位 Premium 状态类，再按「单字段持有该状态类 + 无参布尔方法」定位广告 gate 并返回 `false`；回退类名同样先校验结构 |
| PID 查询 | 主搜索页 `SegmentedLayout` 顶栏 | 直接类名 + DexKit fallback；Hook `setOnSelectSegmentListener`，追加第 4 个分段并注入 PID 页面 |
| 全类型 PID 搜索 | `app-api.pixiv.net` App API | 使用宿主 `AccountManager` 的 `net.pixiv` token 查询 illust/novel/user/series |
| 封面标签 / 封面模糊 | `ThumbnailView.d(bk7, boolean, Integer)`、排行榜 `fb4.a()` | DexKit 定位 bind 方法与作品模型；字段读取失败时用 `toString` 兜底 |
| 详情预览模糊 | `DetailImageViewHolder.bind`、`DetailUgoiraViewHolder.bind` | 直接类名；读取作品模型 `xRestrict` 后对预览 View 应用模糊 |
| 趋势标签长按 | 搜索页趋势标签点击回调 | DexKit 用 `"TrendTag(tag="` / `"SearchIllustAtTrendTag"` 定位数据类与回调；Hook `AbstractComposeView` 判断长按 |
| M3E 弹窗 | Dialog builder `create()` / `show()` | DexKit 定位参数类、builder 和 Dialog 类；`create()` 读取标题、正文、按钮和菜单项，`show()` 时替换为 Compose M3E 弹窗 |
| 浏览记录解锁 | 侧边栏导航 item 点击 | 定位 `ef6.p(MenuItem)`；非 Premium 且开关开启时直接启动 `BrowsingHistoryActivity` |
| 本地浏览记录 | `BrowsingHistoryActivity` 浏览记录页 | Hook `onCreate` 注入 Compose M3E 双段切换；本地模式直接复用宿主原生历史 adapter，记录合并进 MMKV，并通过 App API 映射为 Pixiv 原生插画/小说模型 |
| GitHub 云同步 | `api.github.com` Contents API | GET/PUT + `sha` 条件更新；拉取→按 `contentType+workId` 合并→上传；冲突重新拉取重试；Token 存 Android Keystore |
| 模块设置 | `MainActivity` 侧边栏 | 查找 `NavigationView`，添加菜单项并打开 Compose 全屏 Dialog |
| 显示设置 | `MainActivity` 侧边栏 | 查找 `NavigationView`，添加菜单项并打开网页设置 |
| 查看详情 | 对话框 builder 的 `create()` | DexKit: `"layout_inflater"` → builder 参数类 → `addInvoke` → builder → `create()` |

可定位的类优先使用直接类名；混淆类优先使用 DexKit 字节码搜索，失败后回退到 6.208.0 的直接类名/字段。

### GitHub 云同步

- 仓库需要事先创建，Token 需要 Contents 读写权限（经典 Token 勾选 `repo`，细粒度 Token 授予 Contents: Read and write）
- 默认分支 `main`，默认文件 `pauxv/history-v1.json`
- 合并规则：按 `contentType + workId` 去重，保留 `createdAt` 较新的记录，最多 300 条；删除记录通过 tombstone 同步，避免远端复活
- 远端文件存在但不是本模块归档时拒绝覆盖；上传使用远端 `sha` 做条件更新，冲突会重新拉取并再合并一次
- Token 使用 Android Keystore AES-GCM 加密，保存在独立 prefs 中，不进入同步载荷

### 构建

```bash
./gradlew assembleDebug
```

需要：

- `compileSdk 37.1` / `buildTools 37.0.0`
- AGP `9.5.3` / Gradle `9.8.2` / Kotlin `2.4.21`
- JDK 21
- Compose BOM `2026.11.01` / Material3 `1.5.0`

CI 使用 `assembleRelease` 构建，并直接上传未压缩的 APK。

### 安装

1. 安装 APK
2. 在 LSPosed 中启用模块，作用域选择 `jp.pxv.android`（或使用静态作用域）
3. 强制停止 Pixiv

### 支持版本

- Pixiv: 基于 **6.208.0** 开发与测试；混淆类/字段变化时依赖 DexKit 定位
- Android: **9.0+**（API 28+）；真正的 GPU 模糊需要 Android 12+（API 31+）
- LSPosed API: **102**
- 本地历史使用 MMKV 2.x；需要 64 位 Pixiv 进程，32 位进程会回退读取旧 SQLite 记录。

### 第三方开源

- [libxposed](https://github.com/libxposed/api) — Apache-2.0
- [DexKit](https://github.com/LuckyPray/DexKit) — Apache-2.0（`Core/` 目录为 LGPL-3.0）
- [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) — Apache-2.0
- [MMKV](https://github.com/Tencent/MMKV) — BSD-3-Clause
- AndroidX / Jetpack Compose / Material Components — Apache-2.0

完整声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

### 许可证

[Apache-2.0](LICENSE)
