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

## 构建

请使用 GitHub Actions 构建，详见 [AGENTS.md](AGENTS.md)。

## License

MIT（继承自原项目 [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass)）。

致谢：[NEORUAA/Glasmio](https://github.com/NEORUAA/Glasmio)、[sjtt2/HeyBox-LiquidGlass](https://github.com/sjtt2/HeyBox-LiquidGlass)、[tiann/KernelSU](https://github.com/tiann/KernelSU)。Glasmio 使用 Apache-2.0，相关许可见 [随附文件](app/src/main/assets/licenses/glasmio-0.1.4)。

该项目由GLM(以前使用)与GPT强力驱动
