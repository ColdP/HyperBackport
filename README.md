<p align="center">
  <img src="artwork/icon.svg" alt="HyperBackport 图标" width="128">
</p>

<h1 align="center"><strong>HyperBackport</strong></h1>

<p align="center">在较早的 HyperOS 4 上使用部分 HyperOS 4.100 功能。</p>

<p align="center">
  <a href="https://github.com/ColdP/HyperBackport/releases">发布版本</a> |
  <a href="RELEASE_NOTES_4.0.100.1.md">更新说明</a> |
  <a href="https://github.com/ColdP/HyperBackport/issues">问题反馈</a> |
  <a href="https://github.com/ColdP/HyperChanger">HyperChanger</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/HyperOS-4-3166FA?style=flat-square" alt="HyperOS 4">
  <img src="https://img.shields.io/badge/Android-17-green?style=flat-square&amp;logo=android" alt="Android 17">
  <img src="https://img.shields.io/badge/Xposed_API-102-5023CE?style=flat-square" alt="Xposed API 102">
  <img src="https://img.shields.io/badge/License-AGPL--3.0-yellow?style=flat-square" alt="许可证">
</p>

## 项目简介

HyperBackport 是从 [HyperChanger](https://github.com/ColdP/HyperChanger) 独立出来的 Xposed 模块，面向小米 HyperOS 4（Android 17）。它将多应用音量调整、双卡信号堆叠、屏幕录制上岛和工具箱侧边栏柔光玻璃集中在同一页，方便按需启用。

> [!WARNING]
> **HyperBackport 是临时模块，随时可能被弃用。**
>
> 如果你已在 HyperChanger 中启用相同功能，请先关闭对应选项。建议将调好的柔光玻璃预设导出备份。

当前源码版本见 [app/build.gradle.kts](app/build.gradle.kts)，功能变更见 [4.0.100.1 发布说明](RELEASE_NOTES_4.0.100.1.md)。

## 功能

### 多应用音量与状态栏

- **多应用音量调整优化**　多个应用同时播放声音时，展开音量条即可分别调整各应用的音量。
- **隐藏原版多应用音量入口**　开启多应用音量调整优化后可选，需同时勾选「音质音效」作用域。
- **堆叠信号**　使用系统原生双卡信号样式。启用后，进入系统设置的「图标显示自定义」，在「双卡信号塔样式」中选择并排或堆叠。
- **屏幕录制上岛**　在超级岛中显示录屏状态，并支持在录制画面中隐藏超级岛。

### 工具箱侧边栏

为新版安全服务的侧边栏、视频工具箱和游戏工具箱恢复柔光玻璃材质。开启后，在「柔光玻璃参数」中选择参数来源。

| 参数来源 | 效果 |
| --- | --- |
| 自定义 | 单独调整玻璃模糊、折射率、边缘羽化等 15 项参数，并显示预设库入口。 |
| HyperLight SFG API | 跟随对应场景的参数。无法读取时保留系统原始参数。 |
| 系统默认 | 启用柔光玻璃，沿用系统提供的材质参数与模糊半径。 |

切换参数来源会保留已保存的自定义数值。

## 柔光玻璃预设

选择「自定义」后，点击「柔光玻璃预设」。内置 **澄光、薄纱、浮影、朦光、凝雾、云隐** 六套预设。

- **保存当前参数** 会将首页调好的数值存为用户预设。**新建预设** 从默认参数开始。
- 点按或长按预设打开操作面板。内置预设可以另存为，用户预设可以修改、重命名或删除。
- 选择「分享预设」可直接发送 JSON 文件。选择「导出」可保存 JSON，或生成二维码图片供保存与分享。
- 选择「导入预设」可读取 HyperChanger 的柔光玻璃 JSON 文件或二维码图片。导入成功后会自动应用 15 项侧边栏参数，保留当前开关状态。

## 兼容性与要求

需要 Root 权限和支持现代 Xposed API 102 的框架。主要适配 **HyperOS 4（Android 17）**，不同设备、系统构建及应用版本可能影响实际效果。

以下两项功能同时校验应用的版本名与版本码。若检测不通过，模块会提示当前版本与所需版本，并保持对应开关关闭。

| 功能 | 目标应用 | 版本名 | 版本码 |
| --- | --- | --- | --- |
| 屏幕录制上岛 | 屏幕录制 | `4.16.3.9.1` | `41603091` |
| 工具箱侧边栏柔光玻璃 | 安全服务 | `14.2.1-261211.0.1` | `40001421` |

## 模块作用域

按需勾选下列作用域。**无需勾选「系统框架」。**

| 应用 | 包名 | 相关功能 |
| --- | --- | --- |
| 系统界面 | `com.android.systemui` | 多应用音量、堆叠信号、屏幕录制上岛 |
| 系统界面插件 | `miui.systemui.plugin` | 音量面板、超级岛 |
| 设置 | `com.android.settings` | 双卡信号塔样式 |
| 音质音效 | `com.miui.misound` | 隐藏原版多应用音量入口 |
| 屏幕录制 | `com.miui.screenrecorder` | 屏幕录制上岛 |
| 安全服务 | `com.miui.securitycenter` | 工具箱侧边栏柔光玻璃 |

完整清单见 [scope.list](app/src/main/resources/META-INF/xposed/scope.list)。

## 安装与使用

1. 安装 HyperBackport，在框架管理器中激活模块并勾选相关作用域。
2. 打开模块，确认已连接框架，在首页开启所需功能。离线时修改的设置会保存在本机，连接后自动同步。
3. 点击左上角按钮，选择并重启受影响的作用域应用。右上角可进入设置，切换浅色、深色或跟随系统。

## 故障排除

功能未生效时，请先检查框架连接、作用域和目标应用版本。提交 [Issue](https://github.com/ColdP/HyperBackport/issues) 时请附上设备型号、系统版本、框架版本、目标应用版本、复现步骤和相关 Logcat 日志。上传前请移除个人信息。

## 从源码构建

使用 JDK 21 和 Android SDK 37，配置好本机 SDK 路径后，在项目根目录执行以下命令。

```powershell
.\gradlew.bat :app:assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 免责声明

HyperBackport 是社区开发的实验性模块。系统或应用更新可能导致界面异常、应用崩溃或功能失效。使用前请备份重要数据，并确认可以通过框架管理器或恢复环境停用模块。

## 许可证与致谢

本项目基于 [HyperChanger](https://github.com/ColdP/HyperChanger) 开发，沿用其模块界面、交互动画与相关功能实现。源码采用 [AGPL-3.0-or-later](LICENSE) 许可，修改说明见 [NOTICE](NOTICE)。
