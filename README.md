<div align="center">

# 课间 · KeJian

**专为上海应用技术大学（SIT）同学打造的纯本地、无广告 Android 原生课表与校园助手**

![Version](https://img.shields.io/badge/Version-v1.0.0-174e4b)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-2e7d5b)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**[前往 Releases 下载安装包](https://github.com/zeder11/Kejian/releases) · [功能总览](#核心功能) · [隐私与免责声明](#隐私与免责声明)**

</div>

---

平时用手机查课表、考试安排、成绩和校园卡经常要打开浏览器登录并层层点进门户，于是抽空用 Kotlin + Jetpack Compose 写了一个轻量 Android 原生应用 **「课间」**——不靠后端服务器、不弹广告，所有课表、成绩、二课与一卡通记录都只留在你自己的手机本地。

## 界面预览

| 核心周课表与今日课表 | 三套桌面小组件（透明/动态取色） |
| :---: | :---: |
| ![核心周课表与离线体验](docs/screenshots/01-week-schedule.png) | ![三套桌面小组件](docs/screenshots/02-widgets.png) |

| 高清分享图 · `.ics` 导出与学期归档 | 提醒 · 成绩绩点 · 二课与校园卡 |
| :---: | :---: |
| ![长图分享与学期归档](docs/screenshots/03-share-archive.png) | ![提醒成绩校园卡与本地隐私](docs/screenshots/04-campus-privacy.png) |

## 核心功能

### 1. 课表、调休与日程待办
- **今日 / 周视图切换**：今日首页直接给出当前节次进度、下一节课时间和教室；周课表支持 5 天/7 天切换、当前周高亮、「今日列」与细微时刻线定位、淡色显示非本周空档课程。
- **法定节假日调休适配**：内置或手动配置补班/调休规则，今日课表、桌面小组件与课程提醒自动按调休后课表计算，不会在放假日误响闹钟。
- **课程待办与线上课**：支持课堂作业/实验待办、网课独立管理及每周汇总提醒。

### 2. 上应大校内数据本地同步（经由融合门户）
- **正方教务（课表 / 考试 / 成绩与绩点）**：内置融合门户托管引导，完成统一身份认证后自动展开「业务系统 → 教务系统」同步本学期课表（导入前可核对学期与变更对比）、考试时间地点及历年成绩绩点。
- **学工第二课堂（`xg.sit.edu.cn`）**：一键拉取学分汇总、认定明细与已报名活动，支持 2024 级 / 2019–2023 级及自定义毕业学分方案核算，单次活动可联动写入课表与会前提醒；切换账号时自动核验学号防串账。
- **电子校园卡与官网付款码**：自动同步校园卡余额、本月/上月流水及绑定宿舍余电（需从融合门户进入）；付款码快捷入口内置网页版官码页与亮屏保护。

### 3. 桌面小组件与系统级提醒
- **三套互补桌面小组件**：`4×2` 今日焦点（含快捷付款码角标）、`今日课程清单`（可滚动查看今日全天课程与考试）与 `本周课表网格`（智能 5/7 列，支持 45%–100% 背景透明度调节及 Android 12+ 动态取色）。
- **14 天预排与准时提醒**：支持课前与考前通知提醒、锁屏/强提醒闹钟通道及 14 天滚动续排（附省电白名单指引）。

### 4. 导出、备份与轻量检查更新
- **导出与分享**：支持周课表高清 PNG 长图导出（自动附带网格略去的多余详情）、标准 `.ics` 日历导出（可导入手机系统日历）及 CSV 导入导出。
- **学期归档与备份**：换学期时可将旧课表完整封存只读回看；支持整表 JSON 备份与预览式恢复。
- **轻量检查更新**：在「我的」页可手动检查 GitHub Releases 新版本（支持启动时每 24 小时静默检查与忽略指定版本，跳转浏览器下载，无后台轮询且不申请安装敏感权限）。

## 安装与使用

1. 前往本仓库 [Releases 页面](https://github.com/zeder11/Kejian/releases) 下载最新的 `KeJian-v1.0.0-release.apk`（支持 Android 8.0 及以上系统）。
2. 如果你手机上此前已安装过同签名的旧版正式 APK，可直接覆盖升级；Debug 与 Release 签名不同，切换前请先在「我的 → 数据与备份」导出 JSON 备份。
3. **校园网提示**：校内正方教务与学工系统受学校内网策略限制，离校使用时需先连接学校 **EasyConnect VPN**；统一身份认证或登录异常时，按引导提示点「查看网页」完成认证即可恢复同步。

## 本地编译（Android Studio / Gradle）

仓库内置完整 Gradle Wrapper 与 Room schema（`app/schemas/`），克隆后无需任何额外私有配置即可直接编译正式版或运行全部单测：

```bash
git clone https://github.com/zeder11/Kejian.git
cd Kejian

# 运行 JVM 单元测试（不依赖本地密钥）
./gradlew :app:testDebugUnitTest

# 编译 Debug 安装包
./gradlew :app:assembleDebug

# 编译 Release 安装包（无本地 keystore 时可自行配置签名）
./gradlew :app:assembleRelease
```

## 技术栈

- **语言与界面**：Kotlin 1.9 + Jetpack Compose (Material 3) + AndroidX Glance/AppWidget
- **本地存储**：Room (SQLite, schema v9 含完整迁移测试) + Preferences DataStore
- **网页托管同步**：Android WebView + `WebViewCompat.addWebMessageListener` + 原生 JS 桥接
- **工程质量**：`150+` 条 JVM 单元测试 + Compose / Room 仪器测试 + Release Lint

## 隐私与免责声明

- **纯个人业余开源项目**：本项目由个人业余时间开发并免费开源，**不是上海应用技术大学官方应用**，与学校教务处、信息中心等部门无任何隶属或合作关系，使用中遇到问题请通过 GitHub Issues 反馈，请勿打扰学校老师。
- **零后端服务器**：App 不设任何自建服务器或统计埋点，你的课表、成绩、二课记录、一卡通流水与（可选）本机登录态全部仅保存在手机本地，可随时通过备份导出或卸载清除。
- **合规使用**：校内网页同步功能仅在你主动打开对应官方页面时读取你本人可见的页面数据，不会绕过验证码或收集他人信息，请仅用于个人学习与日常课程管理，勿作他用。

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 协议开源。
