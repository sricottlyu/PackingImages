[简体中文](#简体中文) | [English](#english)

---

<a id="简体中文"></a>

# PackingImages（作业图片打包工具）

一款轻量、纯净的安卓原生工具应用，专为手写作业拍照后快速按序合成为标准纸张尺寸文档并转发提交而设计。

## 核心特性

- **按序多选与页码标注**：调用系统相册多选照片，在系统支持时保留点选顺序，每页以简洁的 `1/5` 格式清晰标示页码。
- **直观调整与大图检查**：支持长按卡片拖拽调整页序、单页九十度顺逆时针旋转（自动识别相机方向信息）、删除与一键撤销、随时追加照片，以及双击或双指缩放检查手写字迹。
- **居中留白排版**：每张照片占一页，自动根据旋转后的横竖比例匹配竖版或横版标准四号纸张尺寸，四周预留均衡白边并保持原比例居中放大。
- **三档体积与画质控制**：提供“标准”、“高清”、“原图”三档画质，采用零第三方文档库依赖的纯原生流式直嵌引擎，字迹清晰且文件体积可控，多页打包不占运行内存。
- **私有缓存优先**：生成后的文档默认仅暂存在应用私有缓存目录，不自动污染手机相册与公共下载目录。
- **一键转发与按需保存**：支持调用安卓原生系统分享面板直接转发至即时通讯或电脑互传软件，也可按需手动一键保存至手机下载目录。
- **透明缓存管理**：独立缓存管理页支持查看历史暂存文档及占用空间、快捷重发或保存、勾选删除与一键清空，并默认支持启动时自动清理超过七天的旧缓存。

## 环境要求与构建方式

- 安卓系统版本：安卓 8.0 及以上（最低接口级别 26，目标接口级别 35）
- 开发构建环境：Java 开发工具包 21 与安卓软件开发工具包 35

在项目根目录执行以下命令即可运行单元测试并构建安装包：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

若已在本地配置未纳入版本控制的 `keystore.properties` 签名文件，可执行以下命令构建混淆瘦身后的正式签名版安装包：

```powershell
.\gradlew.bat assembleRelease
```

## 开源许可

本项目基于仓库根目录下的许可证文件开源发布。

---

<a id="english"></a>

# PackingImages

A lightweight, clean native Android utility app designed for quickly packing photographed handwritten assignments into standardized A4 PDF documents in order and forwarding them for submission.

## Key Features

- **Ordered Multi-Selection & Page Numbering**: Picks multiple photos via the system gallery while preserving tap order on supported devices, labeling each page concisely as `1/5`.
- **Intuitive Editing & Zoom Inspection**: Supports long-press drag-and-drop reordering, 90-degree clockwise and counterclockwise per-page rotation (with automatic EXIF orientation handling), deletion with one-tap undo, appending extra photos, and pinch-to-zoom full-screen inspection.
- **Centered A4 Layout with Safe Margins**: Places one photo per page, automatically matching portrait or landscape A4 orientation to the rotated photo, scaling proportionally to the maximum size within uniform 24pt four-side white margins.
- **Three Quality & File-Size Presets**: Offers Standard, High, and Original presets powered by a zero-dependency streaming JPEG-to-PDF 1.4 engine for sharp handwriting, predictable file sizes, and minimal peak memory usage.
- **Private Cache First**: Stores generated PDFs exclusively in the app's private cache directory by default, never cluttering the public Gallery or Downloads folder automatically.
- **One-Tap Sharing & Manual Saving**: Launches the native Android system share sheet to forward files directly to messaging or desktop-transfer apps, alongside an explicit button to save to `Download/PackingImages/` on demand.
- **Transparent Cache Management**: Dedicated cache manager to inspect cached files and total disk usage, re-share or save historical items, delete selected entries or clear all, plus a toggleable 7-day automatic startup cleanup.

## Requirements & Building

- Android OS: Android 8.0 or higher (`minSdk = 26`, `targetSdk = 35`)
- Build Toolchain: JDK 21 and Android SDK Platform 35

Run unit tests and assemble a debug APK from the project root:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

When a local untracked `keystore.properties` file is configured, assemble a minified, signed release APK with:

```powershell
.\gradlew.bat assembleRelease
```

## License

Released under the license provided in the repository root `LICENSE` file.
