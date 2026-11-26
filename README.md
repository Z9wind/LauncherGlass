# Launcher Glass（僞）

ColorOS / OPPO 桌面（`com.android.launcher`）的液态玻璃 LSPosed 模块。

把桌面上三个"透明白色"控件换成液态玻璃：

- 文件夹背景 `com.android.launcher3.folder.FolderRoundImageView`
- 任务栏 / 顶部横条 `com.android.launcher3.ShortcutAndWidgetContainer`（只认矮横条）
- 分页指示器 / 桌面下方按钮 `com.android.launcher.pageindicators.OplusPageIndicator`

## 原理

沿用 [WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) 的 AGSL 管线：

```
壁纸采样 → 饱和度 1.6~1.7 → 8~9dp 模糊 → 圆角 SDF 折射
        → 顶部高光 → 1dp 镜面描边 → 半透明底色
```

不 hook 绘制路径：直接替换 View 的 `background` / `ImageView` 的 `src`，
由 `Instrumentation.callActivityOnResume` 触发安装，`OnGlobalLayoutListener` 补装新实例。

背板取系统壁纸（`WallpaperManager`），按屏幕 CENTER_CROP 映射。
这是"壁纸层玻璃"，不是实时内容采样——玻璃下方若压着图标不会被扭曲。

## 版本

| 版本 | versionCode | 说明 |
|---|---|---|
| v0.2.3 | 23 | 原参数：模糊 9dp，折射 18dp，饱和度 1.6 |
| v0.2.4 | 24 | 调亮：模糊 8dp，折射 24dp，饱和度 1.7，高光更强 |

两个版本包名相同，同时只能装一个。

## 构建

无需 Gradle / Android Studio：

```bash
./setup-tools.sh   # 下载 android.jar / build-tools 34 / libxposed api 102
./build.sh
```

产物：`LauncherGlass-v<version>.apk`（自动生成 debug 签名）。

> 注意：build-tools 自带的 `aapt2` 只有 x86_64 版。在 arm64 手机上构建时
> `build.sh` 改用系统 `aapt`（`apt install aapt`），`zipalign` 缺失时跳过对齐。

## 安装

1. 安装 APK
2. LSPosed 启用模块，作用域勾选「桌面」
3. 强制停止桌面或重启手机
4. 日志：`logcat -s LauncherGlass`

## 参数

在桌面自身的 SharedPreferences 里（`/data/data/com.android.launcher/shared_prefs/launcher_liquid_glass.xml`）：

| 键 | 默认 | 含义 |
|---|---|---|
| `enabled` | true | 总开关 |
| `blurDp` | 8 | 模糊半径 |
| `refractionDp` | 24 | 边缘折射高度 |
| `saturation` | 1.7 | 饱和度 |
| `dayWashAlpha` | 0x40 | 日间底色透明度 |
| `nightWashAlpha` | 0x38 | 夜间底色透明度 |

## 已知限制

- 只采样壁纸，不采样玻璃下方的实时图标/widget
- 动态壁纸、壁纸滚动未适配
- 「桌面下方按钮」切换为搜索/小布助手时，系统的白色自绘覆盖层无法从 drawable 层清除

## 致谢

- [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) — 玻璃管线与安装器骨架的来源，本仓库基于它的 fork
- [sjtt2/HeyBox-LiquidGlass](https://github.com/sjtt2/HeyBox-LiquidGlass)
- [tiann/KernelSU](https://github.com/tiann/KernelSU)
- [libxposed/api](https://github.com/libxposed/api)

## License

MIT
