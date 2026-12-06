# 无界翻译 UnboundTranslate

屏幕即时翻译工具，三端同源：**选中/截取屏幕 → OCR 识别 → 免费翻译 → 译文就地覆盖原文**。

三端共用同一套翻译协议、同一套文本过滤规则、同一套擦除算法，所以译文效果和可用的翻译服务保持一致。

---

## 三端对照

| | 油猴脚本 | Android | Windows |
|---|---|---|---|
| 目录 | `油猴脚本/` | `Android/` | `Windows/` |
| 技术栈 | JavaScript (UserScript) | Kotlin + Gradle | C# + WPF (.NET 8) |
| 运行环境 | 浏览器（Tampermonkey） | Android 8.0+ (API 26) | Windows 10 19041+ / 11 |
| 触发方式 | 点段落 / 划词 | 悬浮球 / 状态栏开关 | 全局热键 `Ctrl+Alt+T` |
| 截屏 | 不需要（直接读 DOM） | MediaProjection（授权一次） | GDI（零授权） |
| OCR | 不需要（读文本节点） | ML Kit 中文（26 MB 模型） | `Windows.Media.Ocr`（系统内置 0 MB） |
| 常驻方式 | 页面脚本 | 前台服务 + 通知 | 托盘图标，无通知 |
| 产物 | 单文件 `无界翻译.js` | `无界翻译.apk`（48 MB） | 单文件 `无界翻译.exe`（75 MB） |

**为什么 Windows 端最"干净"**：GDI 截屏不需要授权，系统自带 OCR 不需要模型文件，托盘图标不需要常驻通知——没有模型、没有通知栏、不需要任何权限申请。

---

## 目录结构

```
无界翻译/
├── README.md                本文件：三端总说明
├── 油猴脚本/
│   └── 无界翻译.js           整页批量翻译 + 段落模式 + 划词翻译
├── Android/                 Kotlin 工程（Gradle）
│   ├── app/src/main/java/com/screentrans/
│   ├── settings.gradle      阿里云 maven 镜像
│   ├── dist/
│   │   └── 无界翻译.apk      已构建产物（48 MB）
│   └── README.md            Android 端详细说明
└── Windows/                 C# WPF 工程
    ├── ScreenTrans.csproj   自包含单文件发布配置
    ├── Services/            截屏 / OCR / 擦除 / 翻译 / 热键 / 托盘
    ├── dist/
    │   └── 无界翻译.exe      已构建产物（75 MB，双击即用）
    └── README.md            Windows 端详细说明
```

各端详细说明见各自目录下的 `README.md`。

---

## 快速开始

### 油猴脚本

1. 浏览器安装 [Tampermonkey](https://www.tampermonkey.net/)
2. 新建脚本，粘贴 `油猴脚本/无界翻译.js` 全部内容，保存
3. 打开任意网页，点段落即翻、选中文字出气泡

### Android

**直接用现成的**：安装 `Android/dist/无界翻译.apk`（48 MB，已构建好）。

**自己构建**：

```sh
cd Android
sh gradlew clean assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

**在 Android 设备上构建时必须用 `sh gradlew`**（`/storage/emulated/0` 是 FUSE 挂载，`chmod +x` 不生效）；在 PC 上正常 `./gradlew` 即可。

使用步骤：授予悬浮窗权限 → 授权录屏（只需一次）→ 开启悬浮按钮 → 点「译」。

### Windows

```bat
cd Windows
dotnet publish -c Release
```

需要 .NET 8 SDK 和 Windows 10 19041+。产物是**自包含单文件**，目标机器不需要装 .NET。

也可以直接双击 `Windows/dist/无界翻译.exe` 使用。

使用步骤：启动 → 确认热键（默认 `Ctrl+Alt+T`）→ 按热键 → 拖框选区 → 译文置顶显示。
左键按住可拖动译文块，右键关闭，`Esc` 关闭。

---

## 翻译服务

三端都支持同样的三个免费接口，默认用 Edge：

| 服务 | 特点 |
|---|---|
| **Edge**（默认） | Microsoft 免费接口，稳定，支持批量 |
| Google | 免费接口，**容易 429 限流** |
| MyMemory | 匿名额度小，适合短文本 |

目标语言：简中 / 繁中 / 英 / 日 / 韩 / 俄（各端可选范围略有差异）。

---

## 共用逻辑

以下规则三端实现一致（分别对应 `Translator` / `TextPipeline` / `Ocr` / `Inpainter`）：

- **噪声过滤**：状态栏数字、纯符号、单字符碎片自动丢弃
- **行合并**：y 间距接近 + 左边界对齐 + 字号相近 → 多行合成一段再翻译
- **目标语言跳过**：已是目标语言的内容不发请求
- **原文擦除**：取框外围一圈像素的中位色填充，得到"没有原文、其余不变"的底图
- **文字取色**：取框内与背景反差最大的像素平均色，让译文颜色和原文一致

---

## 已知限制

### 通用

- Google 服务容易 429，默认用 Edge
- 长文本译文可能盖住相邻内容，字号会自动缩小但不做避让

### 油猴脚本

- 只处理能读到的 DOM 文本，图片/Canvas 里的文字翻不了

### Android

- 录屏会话可能被系统回收（Android 14 / ColorOS 对长时间录屏有限制），中断后需重新授权
- Android 13+ 通知权限没做运行时申请，前台服务通知可能不显示（不影响功能）

### Windows

- 目前只截**主显示器**
- 已实现选框翻译，全屏模式待做
- WPF 不支持 `PublishTrimmed`，体积下限约 75 MB（已开单文件压缩）

---

## 版本

| 端 | 版本 |
|---|---|
| 油猴脚本 | 0.6.2 |
| Android | 1.0 |
| Windows | 1.0.0 |
