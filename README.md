# SuperLiquid — 液态玻璃底栏

LSPosed 模块（libxposed API 版本 102），在支持的应用中把底栏替换为 iOS 26 风格的液态玻璃底栏。模块界面支持 Material、Miuix、LiquidGlass 三种主题。

原项目：[liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) · [下载与更新日志](https://github.com/DONGDERS/SuperLiquid/releases)

## 安装

1. 安装 APK，在 LSPosed 中启用模块，并把目标应用加入作用域。
2. 重启目标应用；部分系统需要重启设备后模块才会生效。

## 支持的 App

| App | 包名 | 版本 | 类型 |
|---|---|---|---|
| 微信 | `com.tencent.mm` | 8.0.72+ (3085+) | 标准玻璃 |
| QQ | `com.tencent.mobileqq` | 9.2.85+ (13860+) | 标准玻璃 |
| Bilibili | `tv.danmaku.bili` | 9.13.0 (9130500+) | 左右双玻璃 |
| 小黑盒 | `com.max.xiaoheihe` | 1.3.396 (1135) | 左右双玻璃 |
| 酷狗音乐 | `com.kugou.android` | 20.5.3 (20539) | 标准玻璃 |
| QQ 音乐 | `com.tencent.qqmusic` | 21.0.5.8 (7758) | 底栏和迷你播放器玻璃 |
| 网易云音乐 | `com.netease.cloudmusic` | 9.6.40 (9006040) | 底栏和迷你播放器玻璃 |
| 淘宝 | `com.taobao.taobao` | 10.62.20 (849) | 标准玻璃 |
| 拼多多 | `com.xunmeng.pinduoduo` | 7.96.0 (79600) | 标准玻璃 |
| 铁路 12306 | `com.MobileTicket` | 5.9.6.8 (280) | 标准玻璃 |
| 支付宝 | `com.eg.android.AlipayGphone` | 12.12.20 | 标准玻璃 |
| 小红书 | `com.xingin.xhs` | 9.56.0 | 左右双玻璃 |
| Steam | `com.valvesoftware.android.steam.community` | 3.10.14 | 标准玻璃 |

类型说明：标准玻璃为整条底栏；左右双玻璃把底栏和加号按钮分成两块分别渲染；底栏和迷你播放器玻璃在底栏之外还覆盖宿主的迷你播放器。

## 使用配置

以下选项都在模块界面中：

- 「性能」页选择「标准」或「极致」。「极致」使用 Glasmio（第三方液态玻璃渲染库）实现，挂载失败时自动回退到标准实现；单个 App 的配置页可以覆盖全局模式。
- 「界面风格」页切换模块界面主题。模块界面主题与宿主底栏的性能模式互不相关。

## 玻璃热预览（开发者）

在模块界面「开发者功能」中开启，授权 `Download/superliquid/glass-preview/` 目录，把下面的模板改成实际包名、Activity 类名和资源 ID，保存为 `preview.json`。目标 Activity 每次回到前台都会重读该文件，不用重新编译，也不用结束宿主进程；改完文件后退出目标页面再进入，或者切到后台再切回。默认关闭，文件缺失或无效时不挂载。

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

- 仅对已支持且已加入 LSPosed 作用域的 App 生效，一次预览一个 Activity 的一个组件。ID 填资源名末段，不带 `R.id.` 或 `包名:id/`。
- `target_id` 是挂载玻璃的容器，须为原生 `FrameLayout`，宽高不能是 `wrap_content`；`sample_id` 是采样来源，须为覆盖同一屏幕区域的独立 `ViewGroup`，不能包含目标，也不能在目标内部。不支持对 WebView、视频等独立合成画面采样。
- `background_id` 可省略；填写时须为目标内部不处理触摸的直接子 View。玻璃首帧成功后隐藏它，离页、换绑或渲染失败时恢复，不修改宿主控件的布局参数。
- `renderer` 取 `standard` 或 `extreme`，对应界面的「标准」与「极致」；`appearance` 取 `follow`、`light`、`dark` 或 `adaptive`。首帧和挂载拒绝原因可用 `adb logcat -s LiquidGlass | grep 'glass preview'` 查看。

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

CI 从仓库 Secrets 读取签名材料：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；本地签名用 `scripts/package.sh`，用法见脚本开头的注释。

### CI

- `.github/workflows/build.yml`：push、pull_request、手动触发，运行单元测试并构建 debug 包，产物为 artifact `app-debug`。
- `.github/workflows/release.yml`：推送到 `main` 或手动触发，构建并签名 release 包。

### 版本号

修改 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`，`versionCode` 每次发版递增。

## License

MIT（继承自原项目 [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass)）。

致谢：[NEORUAA/Glasmio](https://github.com/NEORUAA/Glasmio)、[sjtt2/HeyBox-LiquidGlass](https://github.com/sjtt2/HeyBox-LiquidGlass)、[tiann/KernelSU](https://github.com/tiann/KernelSU)。Glasmio 使用 Apache-2.0，相关许可见 [随附文件](app/src/main/assets/licenses/glasmio-0.1.4)。
