# SuperLiquid — 液态玻璃底栏

LSPosed 模块（libxposed API 102），为支持的应用提供 iOS 26 风格液态玻璃底栏。主控支持 Material、Miuix 和 LiquidGlass 主题。

原项目：[liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) · [下载与更新日志](https://github.com/DONGDERS/SuperLiquid/releases)

## 支持的 App

| App | 包名 | 版本 | 类型 |
|---|---|---|---|
| 微信 | `com.tencent.mm` | 8.0.72+ (3085+) | 标准玻璃 |
| QQ | `com.tencent.mobileqq` | 9.2.85+ (13860+) | 标准玻璃 |
| **Bilibili** | `tv.danmaku.bili` | 9.13.0 (9130500+) | 左右双玻璃 |
| **小黑盒** | `com.max.xiaoheihe` | 1.3.396 (1135) | 左右双玻璃 |
| **酷狗音乐** | `com.kugou.android` | 20.5.3 (20539) | 标准玻璃 |
| **QQ 音乐** | `com.tencent.qqmusic` | 21.0.5.8 (7758) | 底栏和迷你播放器玻璃 |
| **网易云音乐** | `com.netease.cloudmusic` | 9.6.40 (9006040) | 底栏和迷你播放器玻璃 |
| **淘宝** | `com.taobao.taobao` | 10.62.20 (849) | 标准玻璃 |
| **拼多多** | `com.xunmeng.pinduoduo` | 7.96.0 (79600) | 标准玻璃 |
| **铁路 12306** | `com.MobileTicket` | 5.9.6.8 (280) | 标准玻璃 |
| **支付宝** | `com.eg.android.AlipayGphone` | 12.12.20 | 标准玻璃 |
| **小红书** | `com.xingin.xhs` | 9.56.0 | 左右双玻璃 |
| **Steam** | `com.valvesoftware.android.steam.community` | 3.10.14 | 标准玻璃 |

## 使用配置

- 在「设置 → 性能」选择「标准」或「极致」。「极致」使用 Glasmio 实现；未能挂载时回退到标准实现。也可以在应用配置里覆盖全局模式。
- 在「设置 → 界面风格」切换主控主题。主控主题与宿主底栏性能模式相互独立。

## 玻璃热预览（开发者）

在「设置 → 开发者功能」开启「玻璃热预览」，授权 `Download/superliquid/glass-preview/` 文件夹，将下面的模板改成实际包名、页面类名和资源 ID，保存为 `preview.json`。每次目标 Activity 进入前台时重读文件，不用重新编译或结束宿主进程。修改文件后，退出目标页面再进入，或者切到后台再切回。默认关闭，文件缺失或无效时不挂载，不执行脚本。

```json
{
  "enabled": true,
  "package": "com.tencent.qqmusic",
  "activity": "com.tencent.qqmusic.activity.AppStarterActivity",
  "target_id": "replace_with_target_id",
  "sample_id": "replace_with_sample_id",
  "background_id": "replace_with_background_id",
  "renderer": "standard",
  "appearance": "follow"
}
```

- 只对已支持且已加入 LSPosed 作用域的 App 生效，一次预览一个 Activity 的一个组件。ID 填资源名末段，不填 `R.id.` 或 `包名:id/`。
- 目标须为原生 `FrameLayout`，宽高均不能是 `wrap_content`；采样须为覆盖目标同一屏幕区域的独立 `ViewGroup`，不能包含目标或在目标内部。此功能不用于采样 WebView 或视频预览等独立合成画面。
- `background_id` 可省略；若填写，须为目标内部不处理交互的直接子 View。玻璃首帧成功后才隐藏它；离页、换绑或渲染失败会恢复。不修改宿主控件的布局参数。
- `renderer` 可选 `standard` 或 `extreme`；`appearance` 可选 `follow`、`light`、`dark` 或 `adaptive`。在 `LiquidGlass` 标签下搜索 `glass preview` 可查看首帧和挂载拒绝原因。

## 构建

### 依赖

- JDK 21
- Android SDK Platform 37、Build-Tools 36.0.0
- Gradle 9.x（AGP 9.x 所需；仓库未附带 wrapper，使用系统安装的 `gradle`）

### 本地构建

```bash
# 调试包
gradle assembleDebug

# 单元测试 + release 包
gradle testDebugUnitTest assembleRelease
```

产物在 `app/build/outputs/apk/`，其中 release 包未签名。

### 签名

release 包需要：注入 `META-INF/xposed`（LSPosed 入口只从 APK 根目录识别）→ 按 16 KiB 页对齐重新打包 → `apksigner` 签名。顺序不能颠倒，先签名再注入会使 v2 签名失效，重新打包也会破坏已有签名。

签名材料通过环境变量或仓库 Secrets 提供：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。可参考 `.github/workflows/release.yml` 的完整步骤。

### CI

- `.github/workflows/build.yml`：push、pull_request、手动触发，运行单元测试并构建 debug 包，产物为 artifact `app-debug`。
- `.github/workflows/release.yml`：推送到 `main` 或手动触发，构建并签名 release 包。

### 版本号

修改 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`。`versionCode` 每次发版递增。

## License

MIT（继承自原项目 [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass)）。

致谢：[NEORUAA/Glasmio](https://github.com/NEORUAA/Glasmio)、[sjtt2/HeyBox-LiquidGlass](https://github.com/sjtt2/HeyBox-LiquidGlass)、[tiann/KernelSU](https://github.com/tiann/KernelSU)。Glasmio 使用 Apache-2.0，相关许可见 [随附文件](app/src/main/assets/licenses/glasmio-0.1.4)。

该项目由GLM(以前使用)与GPT强力驱动