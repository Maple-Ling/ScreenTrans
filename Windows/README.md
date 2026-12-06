# 无界翻译 · Windows

屏幕即时翻译（Windows 桌面版）。按热键 → 截屏 → 系统 OCR → 翻译 → 在原位置替换成译文。

和 Android 版共用同一套翻译协议、同一套擦除算法、同样的文本过滤规则。

## 为什么 Win 端能做得又小又干净

| 环节 | Android | Windows |
|---|---|---|
| 截屏 | MediaProjection，**每次要授权** | GDI，**零授权** |
| OCR | ML Kit，**26MB 模型** | `Windows.Media.Ocr`，**系统内置 0MB** |
| 常驻方式 | 前台服务 + 通知栏 | 托盘图标，无通知 |
| 浮窗 | 悬浮球 | 全局热键 |

所以 Win 端没有模型文件、没有常驻通知、不需要任何权限申请。

## 编译

需要 **.NET 8 SDK**（https://dotnet.microsoft.com/download/dotnet/8.0）和 **Windows 10 19041 / 11**。

```bat
cd 无界翻译\Windows
dotnet publish -c Release
```

产物：

```
bin\Release\net8.0-windows10.0.19041.0\win-x64\publish\ScreenTrans.exe
```

**自包含单文件**，约 75MB，拷走双击就能用，目标机器不需要装 .NET。
已构建好的产物在 `dist\无界翻译.exe`（由构建输出的 `ScreenTrans.exe` 改名而来），可直接使用。

调试运行时用：

```bat
dotnet run
```

## 第一次使用

1. 启动 `无界翻译.exe`，会弹出设置窗口
2. 确认「翻译热键」（默认 `Ctrl + Alt + T`）
3. 选翻译服务和目标语言
4. 关掉窗口 → 程序缩到托盘，热键仍然有效
5. 在任何界面按热键 → 译文就地替换原文
6. 按 `Esc` 或点任意位置关闭译文

托盘右键有：翻译屏幕 / 设置 / 退出。

## OCR 语言包

`Windows.Media.Ocr` 依赖系统语言包。如果启动时提示「没有可用的 OCR 语言包」：

`设置 → 时间和语言 → 语言和区域 → 中文(简体) → 语言选项 → 可选功能 → 光学字符识别`

英文同理。装完**重启程序**。

## 目录结构

```
Windows/
├── ScreenTrans.csproj        自包含单文件发布配置
├── app.manifest              PerMonitorV2 DPI 感知（多显示器/缩放必需）
├── app.ico
├── App.xaml(.cs)             启动、热键、托盘、翻译主流程
├── MainWindow.xaml(.cs)      设置页
├── SelectionWindow.xaml(.cs) 框选界面
├── OverlayWindow.xaml(.cs)   覆盖层（截图 + 原位译文，可拖动）
├── Settings.cs               设置持久化 + 热键常量
├── dist/无界翻译.exe          已构建的单文件产物
└── Services/
    ├── ScreenCapture.cs      GDI 截屏
    ├── OcrService.cs         Windows.Media.Ocr 封装
    ├── TextPipeline.cs       噪声过滤 / 行合并 / 目标语言判定
    ├── Inpainter.cs          原文擦除 + 文字取色
    ├── Translator.cs         Edge / Google / MyMemory
    ├── HotkeyService.cs      RegisterHotKey 全局热键
    ├── TrayService.cs        托盘菜单
    └── Log.cs                异常日志（%APPDATA%\ScreenTrans\log.txt）
```

## 已知限制

1. **多显示器**：目前只截主显示器。
2. **高 DPI**：已做 PerMonitorV2 感知。
3. **全屏翻译**：设置里预留了 `Mode`，当前只实现了选框模式。
4. **WPF 不支持 PublishTrimmed**，所以体积下限就是 75MB 左右（已开单文件压缩）。想要更小只能改用 WinForms 或原生 C++。

## 与 Android 版的功能对照

| 功能 | Android | Windows |
|---|---|---|
| 全屏翻译 | ✅ | ⬜ 待做 |
| 选框翻译 | ✅ | ✅ |
| 原文擦除替换 | ✅ | ✅ |
| 译文块拖动 | ❌ | ✅ |
| 多翻译服务 | ✅ | ✅ |
| 目标语言 | ✅ | ✅ |
| 全局热键 | ❌ | ✅ |
| 开机自启 | ❌ | ✅ |
| 常驻通知 | 需要 | 不需要 |
