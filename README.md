<p align="center">
  <img src="docs/icon.png" width="128" height="128" alt="Cirrus Icon" />
</p>

<h1 align="center">Cirrus</h1>

<p align="center">
  <strong>一款采用液态玻璃光学质感与 Go 核心的原生 Android / 平板音乐客户端</strong><br/>
  Jetpack Compose · Material 3 · AGSL / OpenGL ES Liquid Glass · Media3 · Go Core
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Core-Go%20(gomobile)-00ADD8?logo=go&logoColor=white" alt="Go Core" />
  <img src="https://img.shields.io/badge/License-AGPL--3.0-blue" alt="AGPL-3.0" />
</p>

---

## 界面预览（Android 15 平板实测）

| 平板首页 · 5 列网格 + 液态玻璃浮条 | 全屏播放页 · 双栏歌词 + 流动背景 |
| :---: | :---: |
| ![Tablet Home](docs/screenshots/tablet-home-liquid-glass.png) | ![Now Playing](docs/screenshots/tablet-now-playing.png) |

<p align="center">
  <img src="docs/screenshots/liquid-glass-closeup.png" width="85%" alt="Liquid Glass Close-up" />
  <br/>
  <sub>Android 13+ AGSL RuntimeShader 实时斯涅尔透镜折射与 RGB 色散效果</sub>
</p>

---

## 核心特性

- **液态玻璃光学引擎（Liquid Glass）**
  - **Android 13+（API 33+）**：基于 AGSL `RuntimeShader` 实现圆角矩形 SDF、斯涅尔定律边缘透镜折射、RGB 色散与四层高光照明。
  - **Android 8–12（API 26–32）**：提供 OpenGL ES 实时折射回退与轻量级光学玻璃模式，兼顾老设备与平板流畅度。
- **自适应多形态布局**
  - 手机竖屏采用双浮岛胶囊交互；平板横屏（`≥ 840dp`）自动切换为桌面级左侧导航栏、5 列歌单网格与双栏播放/歌词界面。
- **沉浸式播放体验**
  - 动态提取专辑封面调色板驱动流体极光背景，支持双语逐行歌词、FlowStage 律动舞台、10 段均衡器与 Media3 无缝播放。
- **Go 核心模块（`go-core/`）**
  - 通过 `gomobile` 将 Go 核心封装为 `app/libs/cloudycore.aar`，开箱即可直接 Gradle 构建，也支持自行重新编译。

---

## 目录结构

```text
Cirrus/
├── app/                     # Android 客户端源码（Kotlin + Jetpack Compose）
│   └── libs/cloudycore.aar  # 预编译 Go Core AAR（支持直接构建）
├── go-core/                 # Go 核心源码（gomobile 模块）
├── docs/                    # 图标与实测截图
├── LICENSE                  # AGPL-3.0 开源协议
└── build.gradle.kts
```

---

## 快速构建

### 环境要求
- JDK 17
- Android SDK（`compileSdk = 35`，`minSdk = 26`）

### 构建 APK

```bash
git clone https://github.com/zxc5318/Cirrus.git
cd Cirrus

# 构建 Debug APK
./gradlew :app:assembleDebug

# 构建 Release APK
./gradlew :app:assembleRelease
```

> 如需重新编译 Go 核心，进入 `go-core/` 使用 `gomobile bind` 重新生成 `cloudycore.aar` 并覆盖 `app/libs/cloudycore.aar`。

---

## 致谢与声明

- 本项目基于 [nya-owo/cloudy](https://github.com/nya-owo/cloudy) 的设计理念与架构衍生移植，谨向原项目作者及社区致谢。
- 本项目为非官方第三方客户端，与网易云音乐官方无任何关联，仅供学习与技术交流。
- 本项目遵循 **[GNU AGPL-3.0](LICENSE)** 协议开源。
