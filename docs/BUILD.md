# 构建与发布

## 依赖

- JDK 21
- Android SDK Platform 37、Build-Tools 36.0.0
- Gradle 9.x（AGP 9.x 所需；仓库未附带 wrapper，使用系统安装的 `gradle`）

## 本地构建

```bash
gradle testDebugUnitTest assembleRelease      # 单元测试 + release 包
```

产物在 `app/build/outputs/apk/`，其中 release 包未签名。

## 签名

release 工作流先根据应用与 Glasmio 源码中的引用裁剪 SFCompose 图标资源，保留官方目录声明的完整依赖（含变体与 RTL），并逐项核对保留资源的字节内容。随后按 16 KiB 页对齐重新打包 → 注入 `META-INF/xposed`（LSPosed 入口只从 APK 根目录识别）→ `apksigner` 签名。签名后检查 APK 大小不得超过 10,000,000 字节。顺序不能颠倒，先签名再注入会使 v2 签名失效，重新打包也会破坏已有签名。

CI 从仓库 Secrets 读取签名材料：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；本地签名用 `scripts/package.sh`，用法见脚本开头的注释。

## CI

一键构建只生成签名 Release APK，不支持单独出 Debug APK。

- `.github/workflows/release.yml`：推送到 `main` 或手动触发，运行单元测试并构建签名 Release APK，产物为 artifact `SuperLiquid-release`。

## 版本号

修改 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`，`versionCode` 每次发版递增。
