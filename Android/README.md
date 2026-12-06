# 屏幕翻译 ScreenTrans · Android

手机屏幕即时翻译：点一下悬浮按钮 → 截屏 → ML Kit 离线识别 → 免费翻译 → 译文盖回原位。

## 架构（v2：常驻录屏会话）

v1 的做法是「点一次 → 申请一次录屏授权 → 截屏 → 服务退出」，结果有两个硬伤：
每次都要授权，而且授权 Activity 会把任务栈切回我们自己的界面，截到的是 App 自己。

v2 改成：

```
App 里点「授权录屏」（只做一次）
      ↓
ShotService 作为前台服务长期持有 MediaProjection 会话
      ↓
点悬浮按钮 → 直接发命令给服务 → 从常驻会话取一帧
      ↓
ML Kit 识别 → 翻译 → 覆盖层显示
```

**全程不启动任何 Activity**，所以不会再跳回 App 界面，也不用反复授权。

## 功能

| 功能 | 说明 |
|---|---|
| 悬浮按钮 | 单击翻译，长按回设置，可拖动 |
| 状态栏快捷开关 | `QSTile`，ColorOS / MIUI / 鸿蒙都支持 |
| 常驻录屏会话 | 一次授权，长期可用 |
| 全屏翻译 | 识别整屏文字，按坐标覆盖译文 |
| 选框翻译 | 拖框选择区域，只翻框内内容 |
| 翻译服务可选 | Edge（默认）/ Google / MyMemory |
| 目标语言可选 | 简中 / 繁中 / 英 / 日 / 韩 / 俄 |
| 噪声过滤 | 状态栏数字、纯符号、单字符碎片自动丢弃 |
| 行合并 | y 间距 + 左边界对齐 + 字号相近，多行合成一段再翻译 |
| 中文跳过 | 已是中文的内容不发请求 |
| 离线识别 | ML Kit bundled 中文模型，不依赖 Google Play 服务 |

## 目录结构

```
Android/
├── settings.gradle            # 阿里云 maven 镜像（Google Maven 直连 SSL 断）
├── build.gradle               # AGP 8.1.4 + Kotlin 1.9.22
├── gradlew / gradle/          # wrapper（gradle 分发包走腾讯镜像）
├── dist/无界翻译.apk          # 已构建产物（48 MB）
└── app/src/main/
    ├── AndroidManifest.xml
    ├── java/com/screentrans/
    │   ├── MainActivity.kt      设置页：权限、录屏授权、服务/语言/模式
    │   ├── FloatService.kt      悬浮按钮
    │   ├── ShotService.kt       常驻会话 + 截屏 + OCR + 翻译 + 覆盖显示
    │   ├── Ocr.kt               ML Kit 封装 + 噪声过滤 + 行合并
    │   ├── Translator.kt        Edge / Google / MyMemory
    │   ├── OverlayView.kt       译文绘制
    │   ├── SelectionView.kt     选框界面
    │   ├── QSTile.kt            状态栏快捷开关
    │   ├── CaptureActivity.kt   旧流程残留（当前未使用）
    │   └── Prefs.kt
    └── res/
```

## 直接安装

已构建好的 APK 在 `dist/无界翻译.apk`（48 MB），拷到手机安装即可，无需自己编译。

## 编译

```sh
cd 无界翻译/Android
sh gradlew clean assembleDebug
```

**在 Android 设备上构建时必须用 `sh gradlew`**：`/storage/emulated/0` 是 FUSE 挂载，`chmod +x` 不生效，`./gradlew` 会 Permission denied。在 PC 上正常 `./gradlew` 即可。

产物：`app/build/outputs/apk/debug/app-debug.apk`

构建完成后建议把产物拷到 `dist/` 并重命名为 `无界翻译.apk`，方便直接分发。

### 网络依赖

| 用途 | 地址 | 状态 |
|---|---|---|
| Maven 依赖（AGP / ML Kit） | `maven.aliyun.com` | ✅ |
| Gradle 分发包 | `mirrors.cloud.tencent.com` | ✅ |
| Android SDK 组件 | `dl.google.com` | ⚠️ 时通时断，装好一次即可 |

### JDK

必须 **JDK 17**（AGP 8.1.4 要求）。可在 `gradle.properties` 固定，避免每次导入工程重选：

```properties
org.gradle.java.home=/data/data/com.itsaky.androidide/files/home/jdk-17.0.9+9
```

## 使用步骤

1. 「授予悬浮窗权限」
2. 「授权录屏」← 只需一次
3. 「开启悬浮按钮」
4. 打开任意 App / 网页，点蓝色「译」
5. 全屏模式直接出译文；选框模式先拖框再点「翻译此区域」
6. 点任意处关闭译文

## 已知限制

1. **录屏会话可能被系统回收**：Android 14 / ColorOS 对长时间录屏有额外限制，会话结束时会有提示，回来重新点一次「授权录屏」即可。
2. **Android 13+ 通知权限**没做运行时申请，前台服务通知可能不显示，不影响功能。
3. **选框模式**只支持拖动移动和右下角缩放，没有多手柄。
4. **译文溢出**：长文本可能盖住相邻内容，字号会自动缩小但不做避让。
5. **Google 服务容易 429**，默认用 Edge。

## TODO

- [ ] 选框支持四角/四边缩放
- [ ] 译文自动避让，减少遮挡
- [ ] 会话意外中断后自动重新授权
- [ ] 窗口级翻译（只翻某个 App 而不是整屏）
- [ ] Win 端：C# + WPF + `Windows.Media.Ocr`
