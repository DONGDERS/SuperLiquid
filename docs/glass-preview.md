# 玻璃热预览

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
