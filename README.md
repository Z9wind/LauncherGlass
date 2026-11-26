# Launcher Glass（僞）

适配一加平板pro上ColorOS桌面（`com.android.launcher`）的液态玻璃 LSPosed 模块。

>  本项目由 AI 辅助制作

<img width="8192" height="3864" alt="44e1199fe940814d0a3dc9e0f8f515b3" src="https://github.com/user-attachments/assets/9d4ec57d-fd7a-4ff3-90b6-d2c4193d7412" />

> 预览桌面壁纸来源于X @BBpuppie https://x.com/BBpuppie

把桌面上三个"透明白色"控件换成液态玻璃：

- 文件夹背景 `com.android.launcher3.folder.FolderRoundImageView`
- 任务栏 / 顶部横条 `com.android.launcher3.ShortcutAndWidgetContainer`
- 分页指示器 `com.android.launcher.pageindicators.OplusPageIndicator`

## 原理

沿用 [WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) 的 AGSL 管线：

```
壁纸采样 → 饱和度 1.6~1.7 → 8~9dp 模糊 → 圆角 SDF 折射
        → 顶部高光 → 1dp 镜面描边 → 半透明底色
```

直接替换 View 的 `background` / `ImageView` 的 `src`，
由 `Instrumentation.callActivityOnResume` 触发安装，`OnGlobalLayoutListener` 补装新实例。

背板取系统壁纸（`WallpaperManager`），按屏幕 CENTER_CROP 映射。
伪液态，非实时内容采样。←做不到（）

## 版本

| 版本 | versionCode | 说明 |
|---|---|---|
| v0.2.4 | 24 | 原参数：模糊 9dp，折射 18dp，饱和度 1.6 |
| v0.2.4-highlight | 24 | 调亮：模糊 8dp，折射 24dp，饱和度 1.7，高光更强 |

> 0.2.5 / 0.2.6 针对分屏/小窗白闪的修复没有解决问题，已回退，以 0.2.4 为准。

v0.2.5 修复：分屏 / 小窗 / 旋转导致窗口尺寸变化时，桌面控件会重建，
之前要等最多 250ms 才重新套上玻璃，中间会闪一下原白底；
现在窗口尺寸一变就立即重扫，节流降到 80ms。

v0.2.6 修复：上一步仍有 1 帧空窗。现在 hook 了 `View.dispatchAttachedToWindow`，
目标控件一附加就套上玻璃，第一次绘制就是玻璃，不再出现白底那一帧。

两个版本包名相同，只做高光亮度的区别。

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
3. 重启桌面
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

- 只采样壁纸
- 仅适配静态壁纸
- 「桌面下方按钮」切换为搜索/小布助手时，系统的白色自绘覆盖层无法从 drawable 层清除

## 致谢

- [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) — 玻璃管线与安装器骨架的来源，本仓库基于它的 fork
- [sjtt2/HeyBox-LiquidGlass](https://github.com/sjtt2/HeyBox-LiquidGlass)
- [tiann/KernelSU](https://github.com/tiann/KernelSU)
- [libxposed/api](https://github.com/libxposed/api)

## License

MIT
