# SuperLiquid — 液态玻璃底栏

LSPosed 模块（libxposed API 版本 102），在支持的应用中把底栏替换为 iOS 26 风格的液态玻璃底栏。模块界面支持 Material、Miuix、LiquidGlass 三种主题。

原项目：[liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) · [下载与更新日志](https://github.com/DONGDERS/SuperLiquid/releases)

## 安装

1. 安装 APK，在 LSPosed 中启用模块，并把目标应用加入作用域。
2. 重启目标应用；部分系统需要重启设备后模块才会生效。

## 支持的 App

| App | 包名 | 本机版本（versionCode） | 类型 |
|---|---|---|---|
| 微信 | `com.tencent.mm` | 8.0.80 (3220) | 标准玻璃 |
| QQ | `com.tencent.mobileqq` | 9.2.10 (11310) | 标准玻璃 |
| Bilibili | `tv.danmaku.bili` | 9.22.0 (9220300) | 左右双玻璃 |
| 小黑盒 | `com.max.xiaoheihe` | 1.3.404 (1159) | 左右双玻璃 |
| 酷狗音乐 | `com.kugou.android` | 20.9.2 (20929) | 标准玻璃 |
| QQ 音乐 | `com.tencent.qqmusic` | 21.0.5.8 (7758) | 底栏和迷你播放器玻璃 |
| 网易云音乐 | `com.netease.cloudmusic` | 9.6.40 (9006040) | 底栏和迷你播放器玻璃 |
| 淘宝 | `com.taobao.taobao` | 10.70.1 (870) | 标准玻璃 |
| 拼多多 | `com.xunmeng.pinduoduo` | 8.34.0 (83400) | 标准玻璃 |
| 铁路 12306 | `com.MobileTicket` | 5.9.6.8 (280) | 标准玻璃 |
| 支付宝 | `com.eg.android.AlipayGphone` | 12.12.60.8100 (212511) | 标准玻璃 |
| 小红书 | `com.xingin.xhs` | 9.57.0 (9570805) | 左右双玻璃 |
| Steam | `com.valvesoftware.android.steam.community` | 3.10.14 (11248354) | 标准玻璃 |
| 闲鱼 | `com.taobao.idlefish` | 7.27.90 (516) | 左右双玻璃 |
| X | `com.twitter.android` | 12.49.0-prod.01 (312490001) | 左右双玻璃 |

类型说明：标准玻璃为整条底栏；左右双玻璃把底栏和加号按钮分成两块分别渲染；底栏和迷你播放器玻璃在底栏之外还覆盖宿主的迷你播放器。

## 使用配置

以下选项都在模块界面中：

- 「性能」页选择「标准」或「极致」。「极致」使用 Glasmio（第三方液态玻璃渲染库）实现，挂载失败时自动回退到标准实现；单个 App 的配置页可以覆盖全局模式。
- 「界面风格」页切换模块界面主题。模块界面主题与宿主底栏的性能模式互不相关。
- 应用配置的「性能」下方可覆盖全局底栏选中颜色，清除后跟随全局或宿主。选中标签使用所选颜色，图标按原图的透明轮廓和明暗染色，不限纯色图标。微信、QQ 等已识别的自绘图标在原绘制过程中染色，不替换动画帧。
- 「主题配置」可选取并裁剪管理器背景，也可调节界面底色透明度。背景图片保存在应用私有存储中；使用自定义背景时暂停背景光效，关闭后恢复原有光效设置。

宿主配置通过 LSPosed Modern API 的 Remote Files 下发，不写入公共下载目录。升级后先打开一次 SuperLiquid，把已有设置发布给宿主；此后宿主回到前台时及在前台每约 2 秒检查更新，不需要主 App 保持运行。宿主回传原生 Tab 目录仍使用独立的目录 Provider，因为 Remote Files 在宿主侧只读。

## 玻璃热预览（开发者）

在模块界面「开发者功能」中开启，把下面的模板改成实际包名、Activity 类名和资源 ID，保存到 `Download/superliquid/glass-preview/preview.json`。编辑后回到 SuperLiquid 导入，再切到目标页面；预览规则与宿主配置一同通过 LSPosed 下发。不弹出目录授权，不用重新编译或结束宿主进程。默认关闭；文件缺失、无效或被系统存储策略禁止读取时不挂载。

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

### 环境准备

- 安装 JDK 21，并将 `JAVA_HOME` 指向该 JDK。
- 在 Android Studio 的 **SDK Manager** 中安装 Android SDK Platform **37.2** 和 Android SDK Build-Tools **36.0.0**，将 `ANDROID_HOME` 指向 SDK 目录。
- 安装与 [`build.gradle.kts`](build.gradle.kts) 中 Android Gradle Plugin 版本兼容的 Gradle，并将 `gradle` 加入 `PATH`。本仓库使用系统安装的 Gradle。

### 本地构建

```bash
git clone https://github.com/DONGDERS/SuperLiquid.git
cd SuperLiquid
gradle testDebugUnitTest assembleDebug
```

调试产物位于 `app/build/outputs/apk/debug/app-debug.apk`。
执行 `gradle assembleRelease` 可生成 `app/build/outputs/apk/release/app-release-unsigned.apk`。
用于 LSPosed 的正式模块包还需要写入 APK 根目录的 `META-INF/xposed`、检查 APK 对齐并完成签名。可用下面的签名构建一步完成。

### 使用 GitHub Actions 构建

1. Fork 本仓库，打开 Fork 的 **Actions** 页面并启用工作流。
2. 选择 **build → Run workflow**，选中要构建的分支。运行成功后，在该次运行页面的 **Artifacts** 区域下载 `app-debug`。
3. 如需可安装的签名模块包，先在 Fork 的 **Settings → Secrets and variables → Actions** 中设置 `KEYSTORE_BASE64`（自有 keystore 的 Base64 内容）、`KEYSTORE_PASSWORD`、`KEY_ALIAS` 和 `KEY_PASSWORD`，再运行 **release** 工作流。
4. 从 **Artifacts** 下载 `SuperLiquid-release`，解压得到 `SuperLiquid-release.apk` 和 `sha256.txt`。在解压目录执行 `sha256sum SuperLiquid-release.apk`，与 `sha256.txt` 中的值比较。覆盖安装需要使用与设备上现有 APK 相同的签名密钥。

工作流配置见 [`build.yml`](.github/workflows/build.yml) 和 [`release.yml`](.github/workflows/release.yml)。

## License

MIT（继承自原项目 [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass)）。

致谢：[NEORUAA/Glasmio](https://github.com/NEORUAA/Glasmio)、[sjtt2/HeyBox-LiquidGlass](https://github.com/sjtt2/HeyBox-LiquidGlass)、[tiann/KernelSU](https://github.com/tiann/KernelSU)。Glasmio 使用 Apache-2.0，相关许可见 [随附文件](app/src/main/assets/licenses/glasmio-0.1.4)。
