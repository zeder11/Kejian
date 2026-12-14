# 课间 · 项目说明与 Gemini 交接

`E:\ZAAP\1\小玩意\课程表` 是当前源码目录。版本为 **1.0.3（versionCode 45）**，应用 ID 为 `com.zeder11.kejian`。项目用 Kotlin、Jetpack Compose、Room 和 DataStore，最低支持 Android 8.0（minSdk 26），compileSdk 和 targetSdk 都是 34。版本和构建配置见 [app/build.gradle.kts](app/build.gradle.kts)。

课表、调休、课程待办、考试、成绩、第二课堂记录/活动与已保存的校园记录在本机使用。项目没有自建后端。正方教务、学工系统、一卡通和付款码由学校服务提供，能否访问取决于学校登录和当前网络。

## 安装包和目录

| 位置 | 用途 |
| --- | --- |
| [01-自用版安装包（含5G付款码-勿外传）/](<01-自用版安装包（含5G付款码-勿外传）/>) | **仅限个人安装**。[自用版 Release](<01-自用版安装包（含5G付款码-勿外传）/课间-1.0.3-自用版-Release.apk>) 与 [自用版 Debug](<01-自用版安装包（含5G付款码-勿外传）/课间-1.0.3-自用版-Debug.apk>)。构建需显式传入 `-PincludeSm4Key=true`。 |
| [02-分享版安装包（不含密钥-可发同学）/](<02-分享版安装包（不含密钥-可发同学）/>) | **公开发行正式版**。[课间-1.0.3-Release.apk](<02-分享版安装包（不含密钥-可发同学）/课间-1.0.3-Release.apk>) 已通过 `verifyShareReleaseApk` 字节校验。 |
| [03-构建脚本工具/](03-构建脚本工具/) | Windows 一键构建脚本（自动读取 `app/build.gradle.kts` 当前版本号）：[构建自用版Release包.bat](03-构建脚本工具/构建自用版Release包.bat)、[构建分享版Release包.bat](03-构建脚本工具/构建分享版Release包.bat)、[构建自用版Debug包.bat](03-构建脚本工具/构建自用版Debug包.bat)。 |
| [04-说明与交接文档/](04-说明与交接文档/) | [付款码直连说明](04-说明与交接文档/付款码直连说明.md)、[校园卡付款码调研与 Gemini 交接](<04-说明与交接文档/校园卡付款码调研与 Gemini 交接.md>)、验证截图与[历史交接](04-说明与交接文档/历史交接/交接给Gemini.md)。 |
| [05-历史与测试包归档/](05-历史与测试包归档/) | [1.0.2 旧正式版归档](05-历史与测试包归档/旧正式版归档/1.0.2/)、更早版本及各日期过程测试包。 |
| [06-GitHub开源发布包/](06-GitHub开源发布包/) | [开源源码](06-GitHub开源发布包/KeJian/)、[KeJian-v1.0.3-release.apk](06-GitHub开源发布包/KeJian-v1.0.3-release.apk) 与 [v1.0.3 发布文案及文件清单](06-GitHub开源发布包/GitHub-Release-v1.0.3-发布文案.md)。 |
| [app/](app/) | 应用源码、测试及 Room schema。 |
| `keystore/`、`local.properties` | 本机 Release 签名与 SM4 私密配置（均已被 `.gitignore` 忽略），交接/外发源码时务必排除。 |

从 Debug 切到 Release 或反向切换时，请先导出 JSON 备份，再卸载、安装并导入备份。「我的」页底部显示版本与构建类型，自用版另有「自用版」标识。

## 1.0.3 教务考试/成绩自动翻页与快捷一键同步 · 2026-12-14

- **正方教务考试与成绩自动翻页**：[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt) 新增共享 `fetchPagedJwxt` 统一接入一键同步教务与单查考试/成绩，解决正方考试接口按每页 15 条截断导致「部分同步（接口存在后续页）」的问题；内置单页预算超时保护（后续页挂起保首页并标部分同步）、跨页记录去重与乱序/重复页/错页码拦截，兼容 `items`/`data` 数组，并在明确登录失效时不再回退读取旧 DOM 表格。
- **分页判定与单查提示对齐**：[SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt) 抽离共用 `hasMoreZhengfangPages`（对比原始条目数、跳过 `0` 取正整数总数、识别 `kejianPartial` 与矛盾空列表），[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 单查考试/成绩与一键同步共用同一套部分同步提示。
- **周课表右上角「教务」直达一键同步**：[WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt) 与 [AppRoot.kt](app/src/main/java/com/zeder11/kejian/ui/AppRoot.kt) 将周课表右上角「教务」按钮直接接到 `GuidedPortalTask.JWXT_ALL`（课表、考试、成绩一次同步）。
- **第二课堂学号防误判加固**：[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt) 与 [SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt) 在弱匹配抬头中排除「班级、年级、活动编号、项目编号、创建时间」等字段前缀，并在出现多个不同弱候选时拒绝自动换号。
- **发版验证**：公开配置 `222` 条单测中 `221` 通过、`1` 条密钥样本按设计跳过；自用配置与开源独立目录均为 `222/222` 全部通过；Release Lint `0` 错误（`13` 警告），仪器测试编译通过。三份 APK 均为 `com.zeder11.kejian` · `versionCode 45` · `versionName 1.0.3`，两份 Release 沿用既有正式签名。

| 安装包 | 字节数 | SHA-256 |
| --- | ---: | --- |
| 公开 Release | 2,129,481 | `B99D2426665D60CE0F05B455FCFB5A59D4E73AB7741713D3129D223CD809650B` |
| 自用 Release | 2,129,481 | `2BEB04655FDB02AFF5632C9481D0DB6CC003C7CE1068F5001B980167C05C152F` |
| 自用 Debug | 18,845,396 | `2CD88F33812C45A0F33CF68B3D8D287FC9941DB403A1860DB72656AE9F149B6A` |

## 1.0.2 第二课堂同步修复与稳定性更新 · 2026-12-09

- **第二课堂学号识别与同步细节**：[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt) 与 [SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt) 兼容学工移动端「姓名＋学号」无前缀/无空格抬头（带年级/学院/专业/班级锚点校验及零宽字符清理），修复 `1.0.1` 升级后已绑定账号同步二课被拦的问题；同步修复「活动名称」换行双拼、已开详情弹窗干扰、分页误判与单页拒绝原因透传；[SecondClassLogic.kt](app/src/main/java/com/zeder11/kejian/logic/SecondClassLogic.kt) 校验手动编辑活动的日期与起止时间完整性。
- **教务与校园卡稳健性**：[CampusLogic.kt](app/src/main/java/com/zeder11/kejian/logic/CampusLogic.kt) 与 [ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 区分正常/补考/重修成绩防覆盖、支持二次同步更新考场与座位、手改/清空学号原子清账并退出旧会话、同账号换绑宿舍同步刷新电费看板抬头；[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 与 [GuidedPortalSync.kt](app/src/main/java/com/zeder11/kejian/ui/GuidedPortalSync.kt) 修正课表「追加」落库后再关窗与切「查看网页」回引导不卡住；[CredentialVaultCipher.kt](app/src/main/java/com/zeder11/kejian/data/CredentialVaultCipher.kt) 捕获 `ProviderException` 自动重建密钥。
- **桌面小组件支持单次二课活动**：[ScheduleLogic.kt](app/src/main/java/com/zeder11/kejian/logic/ScheduleLogic.kt)、[KeJianWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/KeJianWidgetProvider.kt)、[WeekGridWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/WeekGridWidgetProvider.kt) 与 [WeekGridWidgetRenderer.kt](app/src/main/java/com/zeder11/kejian/widget/WeekGridWidgetRenderer.kt) 接入单次校园活动展示及周末/晚间自动展开。
- **发版验证**：公开配置 `220` 条单测中 `219` 通过、`1` 条密钥样本按设计跳过；自用配置与开源独立目录均为 `220/220` 全部通过；Release Lint `0` 错误（`13` 警告），仪器测试编译通过。三份 APK 均为 `com.zeder11.kejian` · `versionCode 41` · `versionName 1.0.2`，两份 Release 沿用 `1.0.0`/`1.0.1` 正式签名。

| 安装包 | 字节数 | SHA-256 |
| --- | ---: | --- |
| 公开 Release | 2,113,097 | `C13A95320AC18BC799BAA35F84232064EE2C44CD052FEA2CB0F06D4499544369` |
| 自用 Release | 2,113,097 | `A73213D580D559B7E3595C3AD07838BD6655DB7702A3675678C3BF607875F8DC` |
| 自用 Debug | 18,845,396 | `9F30BBAA76ACA0C02D2B893D161A38BEFDC4081A5262480E4A791B2B6272FCC2` |

## 1.0.1 课程详情与稳定性更新 · 2026-12-03

- **课程详情** 支持查看课程代码和教学班。教务与 CSV 导入可填充字段，两项都为空时隐藏卡片。Room 升至 v10，备份继续使用 JSON v7 并兼容 v1–v7。
- **校园同步与数据** 修复二课估算学分重复计入、活动补齐时间后入课表、教务登录回跳、校园卡零元流水与负余电解析。校园卡余额、流水和余电的数据库更新在同一事务提交。
- **提醒与日常操作** 修正 HyperOS 课前倒计时、跨窗口并列提醒漏排、通知重复响铃、CSV 同名课程合并和新学期导入。改善背景图及周课表分享的内存使用。
- **检查更新** 公开版保留 GitHub Releases 检查入口。自用版版本区只显示版本和简介。
- **发版验证** 公开配置 203 条通过、1 条密钥样本按设计跳过。自用配置和开源独立目录均为 204 条通过。Release Lint 为 0 错误，仪器测试编译通过。三个 APK 的包名为 `com.zeder11.kejian`，版本码为 `38`，版本名为 `1.0.1`。两份 Release 沿用 `1.0.0` 正式签名。

| 安装包 | 字节数 | SHA-256 |
| --- | ---: | --- |
| 公开 Release | 2,113,097 | `093EA26FE1A1731B3571BF5E13219BFF6EC3E4D00A2597A337B7991A2EBA7C2E` |
| 自用 Release | 2,113,097 | `6728A26AC916E10C3BACE60643E3E509ED009CE7175C38DF9D1B94C414BF0C60` |
| 自用 Debug | 18,812,628 | `86502576FAC87F2A0AC5BCACCCD5706D83F74CCE4887AB98DD74453B6076C398` |

## 1.0.0 首个公开开源正式版（内置检查更新 + 完整校园链路）· 2026-11-27

- **轻量 GitHub Release 检查更新**：新增 [AppUpdateChecker.kt](app/src/main/java/com/zeder11/kejian/data/AppUpdateChecker.kt) 与 [AppUpdateDialog.kt](app/src/main/java/com/zeder11/kejian/ui/AppUpdateDialog.kt)，对接 `https://api.github.com/repos/zeder11/Kejian/releases/latest`（仅标准库 `HttpURLConnection` + `kotlinx.serialization`，不加后台轮询、不申请 `REQUEST_INSTALL_PACKAGES` 权限）；支持 [MyScreen.kt](app/src/main/java/com/zeder11/kejian/ui/MyScreen.kt) 手动检查、启动时每 24 小时静默检查（[SettingsStore.kt](app/src/main/java/com/zeder11/kejian/data/SettingsStore.kt)）、忽略版本与外跳系统浏览器下载；自用版弹出下载确认前会醒目提醒「覆盖安装公开正式版将失去 5G 付款码直连能力」。
- **版本命名精简与宣传物料刷新**：公开发行版正式去掉「分享版」后缀（文件名定为 `课间-1.0.0-Release.apk`，页面页脚显示 `课间 1.0.0 · Release`），自用版继续保留 `· 自用版` 标识以区分；4 张 `2160×2880` 推广展示图全部重绘为 `v1.0.0` 并补齐融合门户同步、二课看板、14 天闹钟与检查更新亮点。
- **验证结果**：
  - 公开正式配置（默认无密钥）：`152` 条 JVM 单元测试中 `151` 通过、`1` 跳过（`Sm4Test`，`0` 失败）；`:app:lintRelease` `0` 错误；`:app:verifyShareReleaseApk` 与独立字节扫描确认 `classes*.dex` / `resources.arsc` 零 SM4 密钥残留（`0` 命中）。
  - 自用配置（`-PincludeSm4Key=true`）：`152` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；`:app:lintRelease` `0` 错误（`12` 警告）；`:app:assembleDebugAndroidTest` 通过；`:app:verifySelfUseReleaseApk` 与独立字节扫描确认 SM4 密钥仅存在自用版（Release `1` 命中、Debug `2` 命中）。
  - `aapt2` 与 `apksigner` 校验三份产物均为 `com.zeder11.kejian` · `versionCode='35'` · `versionName='1.0.0'`，两份 Release 沿用既有正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。
- SHA-256 校验值（`1.0.0` · `versionCode 35`）：
  - 自用版 Release（`2,096,713` 字节）：`1B9BA081EB41EA2EB5E744D88D87CF16D9EA256F12AA3F54A4D9F56A1BB77726`
  - 自用版 Debug（`18,796,244` 字节）：`70B15A0CA289C1771A856866357B812EFE45C3435B3AA47665AADAFBEDB83689`
  - 公开正式版 Release（`2,096,713` 字节）：`43262C37B3DD4DE583FDB07B22E12BC972CA2B75D156CA10FB1341C737F9FC98`

## 0.7.4 正方教务融合门户自动跳转同步与全链路加固 · 2026-11-27

- **正方教务融合门户自动跳转同步**：[GuidedPortalSync.kt](app/src/main/java/com/zeder11/kejian/ui/GuidedPortalSync.kt)、[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt)、[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 与 [PortalSyncOrigin.kt](app/src/main/java/com/zeder11/kejian/sit/PortalSyncOrigin.kt) 将 `JWXT_SCHEDULE`、`JWXT_GRADES`、`JWXT_ALL` 统一接入与校园卡一致的融合门户（`https://my.sit.edu.cn`）自动展开「业务系统 → 教务系统」及单次自动恢复流程；抽离共享门户点击脚本并支持括号后缀（如「新版」）低优先级归一化、`target="_top"` 顶层接管、`2s/2.5s` 冷却与 6 秒停留转手动点击兜底。
- **WebView 恢复状态机与全链路边界加固**：[GuidedPortalSync.kt](app/src/main/java/com/zeder11/kejian/ui/GuidedPortalSync.kt) 新增 `PortalRecoveryGuardState` 与 `shouldIgnoreCallbackDuringLoginRecovery` 消除同一次登录跳转双回调与旧页残余异步回调误伤，`isPortalHop` 改为 `URI` 主机/协议/端口校验；[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 补齐 `JWXT_ALL` 三项全认证失败恢复拦截、单查成绩 `{"items":[]}` 空列表兼容、`PortalSyncBar` 正方登录页禁用与 `startSync` 同步早退收口、付款码/普通浏览门户 `ensurePortalWindowOpenPatched` 注入，并剥离 `JWXT_AUTH_EXPIRED:` 内部前缀；[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt) 收紧教务认证判定信号、先查 HTTP `401/403` 及 `5xx`/非 JSON 错误拦截；[PortalSyncOrigin.kt](app/src/main/java/com/zeder11/kejian/sit/PortalSyncOrigin.kt) 支持 `;jsessionid` 与尾斜杠规范化。
- **验证结果**：
  - 分享配置（默认无密钥）：`141` 条 JVM 单元测试中 `140` 通过、`1` 跳过（`Sm4Test`，`0` 失败）；`:app:lintRelease` `0` 错误；`:app:verifyShareReleaseApk` 与独立字节扫描确认 `classes*.dex` / `resources.arsc` 零 SM4 密钥残留（`0` 命中）。
  - 自用配置（`-PincludeSm4Key=true`）：`141` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；`:app:lintRelease` `0` 错误；`:app:verifySelfUseReleaseApk` 与独立字节扫描确认 SM4 密钥仅存在自用版（Release `1` 命中、Debug `2` 命中）。
  - 同源源码 `0.7.4-beta1` 已完成自用版真机实测确认。
  - `aapt2` 与 `apksigner` 校验三份产物均为 `com.zeder11.kejian` · `versionCode='34'` · `versionName='0.7.4'`，两份 Release 沿用既有正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。
- SHA-256 校验值（`0.7.4` · `versionCode 34`）：
  - 自用版 Release（`2,080,325` 字节）：`E7275EED8A1015700B807D9E08563447868EBDC626C3F791F94FB2274608461A`
  - 自用版 Debug（`18,763,476` 字节）：`0701BC00AFA7E492B08AF02B18D537B57233293CA1F90B426F1EC8A05B11A705`
  - 分享版 Release（`2,080,325` 字节）：`63D60F2CC6EB76D75CC5EE9493D6DF595A670229B56C05E42BAFCAC1C1687341`

## 0.7.3 校园卡融合门户自动跳转同步与边界加固 · 2026-11-27

- **校园卡「余额与流水」融合门户自动跳转**：[GuidedPortalSync.kt](app/src/main/java/com/zeder11/kejian/ui/GuidedPortalSync.kt)、[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt)、[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt)、[AppRoot.kt](app/src/main/java/com/zeder11/kejian/ui/AppRoot.kt) 与 [CampusScreen.kt](app/src/main/java/com/zeder11/kejian/ui/CampusScreen.kt) 将 `GuidedPortalTask.ECARD_SYNC` 起点与默认门户 URL 集合统一收口至 `SitPortalUrls.EPORTAL_HOME`（`https://my.sit.edu.cn`）；门户自动点击「业务系统 → 校园卡业务」与独立 `patchPortalWindowOpen`（`window.open` / `_blank` 顶层接管）在自动与手动查看网页模式下均生效，6 秒停留自动降级为手动点击。
- **边界与防死循环加固**：[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt) 补齐余额骨架屏数字校验、DOM/JSON 无权限（`401/403`）检测与 `ECARD_AUTH_EXPIRED:` 拦截、`autoNavigatePortalToEcard` 首拍命中防定时器泄漏与 `2.5s` 防连点冷却；[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 以单轮 `ecardAutoRecoveredInRun` 与 `tryAutoRecoverEcard` 统一收口四条恢复路径防止往返死循环，命中 `isEcardLogin` 立即 `stopLoading()`，并新增 `startSync` 提前退出回退与 `SYNCING` 兜底超时；[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `isPortalEcardOwnershipConfirmed` 持续阻断未确认账号归属且令牌不匹配的网页写入。
- **验证结果**：
  - 分享配置（默认无密钥）：`137` 条 JVM 单元测试中 `136` 通过、`1` 跳过（`Sm4Test`，`0` 失败）；`:app:lintRelease` `0` 错误；`:app:verifyShareReleaseApk` 与独立字节扫描确认零 SM4 密钥残留。
  - 自用配置（`-PincludeSm4Key=true`）：`137` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；`:app:lintRelease` `0` 错误；`:app:verifySelfUseReleaseApk` 与独立字节扫描确认 SM4 密钥仅存在自用版（Release/Debug）。
  - MuMu Android 15 设备测试（`0.7.2-beta2` 同源加固源码、`720x1280` 竖屏）：`:app:connectedDebugAndroidTest` `28/28` 全部通过（`0` 失败、`0` 跳过）。
  - `aapt2` 与 `apksigner` 校验三份产物均为 `com.zeder11.kejian` · `versionCode='32'` · `versionName='0.7.3'`，两份 Release 沿用既有正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。
- SHA-256 校验值（`0.7.3` · `versionCode 32`）：
  - 自用版 Release（`2,080,325` 字节）：`BB4621926305FE44CEC136912842BF33A4657226E40CB75AA4871B50DC471A72`
  - 自用版 Debug（`18,747,088` 字节）：`2A788BAE8712D26EF8BB8CA49A49B646A640E6296C9F3F3B5119455B09D5E7BA`
  - 分享版 Release（`2,080,325` 字节）：`2A769704F7B21CDC2DADC373F968CBD2A4ECB2E199091BEDBE199D8ED9A13939`

## 0.7.2 校园卡原生托管同步与安全收口 · 2026-11-26

- **「同步余额与流水」接入统一原生托管同步界面**：[GuidedPortalSync.kt](app/src/main/java/com/zeder11/kejian/ui/GuidedPortalSync.kt)、[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt)、[AppRoot.kt](app/src/main/java/com/zeder11/kejian/ui/AppRoot.kt) 与 [CampusScreen.kt](app/src/main/java/com/zeder11/kejian/ui/CampusScreen.kt) 新增 `GuidedPortalTask.ECARD_SYNC`，支持余额、本月流水、上月流水与宿舍余电 4 项原生结果卡、EasyConnect 网络恢复引导、以及未登录或接口 `401/403` 失效自动回跳融合门户恢复。
- **防串账与生命周期收口**：[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `isPortalEcardOwnershipConfirmed` 在本机已有归属学号时阻断身份未确认且令牌不匹配的网页校园卡写入；[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 限制同一时刻仅一个校园卡请求、`sessionEpoch` 变化时明确退出 `SYNCING` 进入可重试态，并让「查看网页 → 底部同步栏」复用受控托管尝试。
- **离线验证结果**：
  - 分享配置（默认无密钥）：`137` 条 JVM 单元测试中 `136` 通过、`1` 跳过（`Sm4Test`，`0` 失败）；`:app:verifyShareReleaseApk` 确认零 SM4 密钥字节。
  - 自用配置（`-PincludeSm4Key=true`）：`137` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；`:app:lintRelease` `0` 错误；`:app:verifySelfUseReleaseApk` 通过；Release、Debug 与 `AndroidTest` 构建通过。
  - `aapt2` 与 `apksigner` 校验三份产物均为 `com.zeder11.kejian` · `versionCode='29'` · `versionName='0.7.2'`，两份 Release 沿用既有正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。
- SHA-256 校验值（`0.7.2` · `versionCode 29`）：
  - 自用版 Release（`2,080,329` 字节）：`850090E8EC9322BC2415EDD529855C04189576B207A6BA59D41C0C437C208967`
  - 自用版 Debug（`18,747,096` 字节）：`5A927A870159BA16A129E9347F17933EE1FAB899FFD838E79853952509A31965`
  - 分享版 Release（`2,080,329` 字节）：`715ADD6B09241178BA4B1A93D7891C5A02B6236F24729E7C5AA8557AC59B1ADA`

## 0.7.1 原生托管同步、小米/HyperOS 提醒加固与功耗/内存优化 · 2026-11-25

- **统一原生托管门户同步（二课 + 正方教务课表/考试/成绩）**：[GuidedPortalSync.kt](app/src/main/java/com/zeder11/kejian/ui/GuidedPortalSync.kt) 与 [SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 统一接入 `SECOND_CLASS_ALL`、`JWXT_ALL`、`JWXT_SCHEDULE`、`JWXT_GRADES` 托管引导流程；统一管理每次尝试的请求、超时与写入协程生命周期（重试/导航回跳认证均取消旧任务并在写库前核对 `attemptId`）；教务一键同步先入库考试和成绩并提交结果卡后再弹课表预览，预览中并列展示教务查询学期与本地目标学期，取消后明确标为「课表未导入」。
- **二课多页同步与升级去重收口**：[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt)、[SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt) 与 [ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 为二课认定明细增加滚动/翻页采集、统一 `42s` 总预算、跨页学号一致性校验、纯表头空页保留 `PARTIAL`（不误报 `EMPTY`）、JS/Kotlin 一致的记录编号优先级（`schoolRecordId -> recordId -> id -> 记录编号 -> 活动编号 -> 编号`）、旧哈希记录升级原地复用主键、同批混合 ID 防主键覆盖，以及同账号跨次缺编号唯一候选复用；正方教务接口新增 HTTP 状态校验、分项异常隔离与分页未取全标记。
- **小米 / HyperOS 提醒加固与 14 天独立续排**：[ReminderScheduler.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderScheduler.kt) 与 [ReminderReceiver.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderReceiver.kt) 将预排窗口扩至 14 天并新增 11 天独立续排闹钟（避免 3 天节流下长期不开 App 漏掉远期考试），支持强提醒 `setAlarmClock` 通道（仅首次默认开启）、HyperOS 焦点通知 `param_v2` 透传与 10 秒后台送达测试；[AppRoot.kt](app/src/main/java/com/zeder11/kejian/ui/AppRoot.kt) 全局 `ON_RESUME` 补排过期窗口。
- **后台零空闲功耗与运行速度/内存优化**：[TodayScreen.kt](app/src/main/java/com/zeder11/kejian/ui/TodayScreen.kt)、[WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt) 与 [PaymentCodeDialog.kt](app/src/main/java/com/zeder11/kejian/ui/PaymentCodeDialog.kt) 定时刷新全部绑定 `repeatOnLifecycle(RESUMED)`；三套桌面小组件改用非唤醒 `AlarmManager.RTC` 与 6 小时兜底；冷启动提醒异步化、自定义背景改用 `RGB_565` 与 `400px` 预览缩略图、WebView 安全解绑销毁；[CampusScreen.kt](app/src/main/java/com/zeder11/kejian/ui/CampusScreen.kt) 成绩单支持整卡与按学期收起，[WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt) 精简顶栏，[MyScreen.kt](app/src/main/java/com/zeder11/kejian/ui/MyScreen.kt) 折叠卡片改用 `rememberSaveable` 防止滚动离屏合拢，桌面快捷方式仅保留「付款码」。
- **离线验证结果**：
  - 自用配置（`-PincludeSm4Key=true`）：`135` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；`:app:lintRelease` `0` 错误；`:app:verifySelfUseReleaseApk` 通过，Release、Debug 与 `AndroidTest` 构建通过。
  - 分享配置（默认无密钥）：`135` 条 JVM 单元测试中 `134` 通过、`1` 跳过（`Sm4Test`，`0` 失败）；`:app:verifyShareReleaseApk` 确认零 SM4 密钥字节，`:app:assembleRelease` 通过。
  - `aapt2` 与 `apksigner` 校验三份产物均为 `com.zeder11.kejian` · `versionCode='28'` · `versionName='0.7.1'`，两份 Release 沿用既有正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。
  - **待真机验证**：EasyConnect 重登、二课多页同步、HyperOS 锁屏提醒与最终源码全量仪器测试标为真机/模拟器待验项。
- SHA-256 校验值（`0.7.1` · `versionCode 28`）：
  - 自用版 Release（`2,063,941` 字节）：`A1CBCE8E0016BBA5CB1B3ECE619C149C59874FB9105B7D9CBF0EB2CD14E5BC16`
  - 自用版 Debug（`18,730,708` 字节）：`8A359A875FBD21B41E708E8AD14A08BFE421C5594D884F4C1DD491F03566A0D1`
  - 分享版 Release（`2,063,941` 字节）：`4515263E1B28E9C441D6292E71494DE32DB00D271F4182759A56A04649164C6C`

## 0.7.0 第二课堂与单次校园活动联动 · 2026-11-24

- **第二课堂学分看板与多版本方案（Room v9）**：[Models.kt](app/src/main/java/com/zeder11/kejian/data/Models.kt) 与 [Database.kt](app/src/main/java/com/zeder11/kejian/data/Database.kt) 新增 `second_class_config`、`second_class_records`、`campus_activities` 三张表及 `MIGRATION_8_9`（schema 见 `9.json`）；[SecondClassLogic.kt](app/src/main/java/com/zeder11/kejian/logic/SecondClassLogic.kt) 使用 `Int × 100` 定点整数核算学分、严格区分学校认定汇总与本地手动估算，支持「2024级方案（上应教〔2024〕11号）」「2019–2023级方案」与自定义规则模板及独立子项底线判定（三创/劳动等差额明确提示）。
- **学工系统（`xg.sit.edu.cn`）一键同步与发版前数据保护**：
  - [PortalSyncOrigin.kt](app/src/main/java/com/zeder11/kejian/sit/PortalSyncOrigin.kt)、[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt)、[SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt) 与 [SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 通过同源隐藏页依次抽取汇总、认定明细、报名活动列表及「查看」详情。
  - **换号防串与原子入库**：[Database.kt](app/src/main/java/com/zeder11/kejian/data/Database.kt) 新增 `@Transaction` 方法 `applySecondClassBatchSync`，[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `applySecondClassAllSync` 与 [AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 在入库前统一核对请求代次与三项归属学号（身份不明留在预览、批内学号冲突整批拒写、确认换号则在同一事务内清除旧账号 `xg` 数据）。
  - **同名活动防覆盖**：已知且不同的 `schoolEventId` 严格保留为两条独立活动，仅缺 ID 且唯一匹配时尝试关联；详情回填亦以索引优先。
  - **分项状态与超时保留**：`SectionSyncOutcome` 清晰区分完整、空列表、部分分页与失败状态，一键同步超时或部分分项失败时逐项明确展示，不以整体成功覆盖失败。
  - **待审核与跨日活动防误排**：待审核、状态不明及当前模型无法精确落入单日的跨日活动仅停留在待安排列表，时间与报名状态明确后再进课表。
- **单次校园活动全端日程联动与 v7 备份安全**：
  - [ScheduleLogic.kt](app/src/main/java/com/zeder11/kejian/logic/ScheduleLogic.kt) 为 [TodayScreen.kt](app/src/main/java/com/zeder11/kejian/ui/TodayScreen.kt)、[WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt)、[WeekScheduleImageExporter.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScheduleImageExporter.kt)、[TodayListWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/TodayListWidgetProvider.kt)、[ReminderScheduler.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderScheduler.kt)、[ReminderReceiver.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderReceiver.kt) 与 [IcsScheduleExporter.kt](app/src/main/java/com/zeder11/kejian/data/IcsScheduleExporter.kt)（`UID:kejian-activity-...`）统一接入调休感知的单次活动安排、冲突检测、会前/会后评价提醒与小组件边界刷新。
  - [ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 将整表备份升级为 `schemaVersion = 7`（恢复 `v1–v6` 默认保留本机二课，`v7` 支持预览选择）；`exportBackup` 将读取、编码（含超 `MAX_BACKUP_CHARS` 限制）与写入统一纳入异常捕获并在失败时删除残留空文件。
- **付款码弹窗与校园页 / 二课交互精简**：
  - [PaymentCodeDialog.kt](app/src/main/java/com/zeder11/kejian/ui/PaymentCodeDialog.kt) 改用居中标题、右上角关闭与底部独立全宽「刷新」，保留 `FLAG_SECURE`、亮屏退出恢复与码图一致性，失败时直接提供「用网页版付款码」。
  - [CampusScreen.kt](app/src/main/java/com/zeder11/kejian/ui/CampusScreen.kt) 与 [CampusDialogs.kt](app/src/main/java/com/zeder11/kejian/ui/CampusDialogs.kt) 将顶栏收拢为「一卡通 / 成绩 / 第二课堂」，设置齿轮与凭据管理收进对应分区及设置弹窗并保留分项同步时间；[SecondClassSection.kt](app/src/main/java/com/zeder11/kejian/ui/SecondClassSection.kt) 为学分记录编辑弹窗补上二次确认删除并精简列表行与弹窗文案。
- **离线验证结果**：
  - 自用配置（`-PincludeSm4Key=true`）：`117` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；`:app:lintRelease` `0` 错误、`12` 警告（`11` 条 `GradleDependency` + `1` 条 `KaptUsageInsteadOfKsp`）；`:app:verifySelfUseReleaseApk` 通过，Release 与 Debug 构建通过。
  - 分享配置（默认无密钥）：`117` 条 JVM 单元测试中 `116` 通过、`1` 跳过（`Sm4Test`，`0` 失败）；`:app:verifyShareReleaseApk` 确认零 SM4 密钥字节，`:app:assembleRelease` 与 `:app:assembleDebugAndroidTest` 通过。
  - `aapt2` 与 `apksigner` 校验三份产物均为 `com.zeder11.kejian` · `versionCode='22'` · `versionName='0.7.0'`，两份 Release 使用正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。
  - **待真机验证**：当前环境 `adb devices` 无在线设备，`connectedDebugAndroidTest`（含 [RepositoryInstrumentedTest.kt](app/src/androidTest/java/com/zeder11/kejian/RepositoryInstrumentedTest.kt) 换号防串与大备份空文件清理等回归用例）及真机覆盖升级（Room `v8→v9`）、真实校园会话 `xg.sit.edu.cn` 一键同步、新版付款码弹窗与分享版网页回退均标为待办。
- SHA-256 校验值（`0.7.0` · `versionCode 22`）：
  - 自用版 Release（`2,032,541` 字节）：`CD05F89251CCC9F305FB6E3D07932C8AEE6EF146AE19F53D97478CCCB0F25177`
  - 自用版 Debug（`18,650,239` 字节）：`F1DD568F0A5DD555D97B576D745859DE85ACECA49526C09294306272E70A2CCA`
  - 分享版 Release（`2,032,541` 字节）：`5EB739D5D74710B4CA34B3B01D3F790F188232F742C9306BADFA0A06A6E47D50`

## 0.6.2.1 稳定性与数据归属收尾版 · 2026-11-23

- **统一校园卡会话代次（`sessionEpoch`）与成功/失败回包校验**：[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 在发起网页同步（`ecard` / `ecard_auto`）前采集当前 `sessionEpoch`，成功写入与失败提示（含 `onPortalError`）均校验外部会话是否变更；[PaymentCodeDialog.kt](app/src/main/java/com/zeder11/kejian/ui/PaymentCodeDialog.kt) 在自动换票前捕获 `sessionEpoch`，防止过期换票回调覆写新账号；[AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 将直连失败处理（`AUTH_EXPIRED` 清票据与缓存、`FORBIDDEN` / 网络异常提示及 `IOException`）全部纳入 `isEcardSessionValid` 校验，迟到的旧账号失败回包不再清掉新票据或弹出误导提示；[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `isWriteSessionValid` 允许同会话内网页端切号，同时阻断外部切号或恢复备份后的迟到提交。
- **跨账号 / 未知归属备份恢复隔离与事务换号**：[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 在 `restoreBackup` / `replaceEverythingAtomically` 校验目标档案 `studentId` 是否与当前登录会话一致；若归属不同或备份归属不明，自动清除旧 `ecard_session` 与 `EcardPaymentCodeClient` 内存票据、递增 `sessionEpoch` 使在途请求失效，并置位 `autoSyncPaused`（[SettingsStore.kt](app/src/main/java/com/zeder11/kejian/data/SettingsStore.kt)）暂停自动同步及与新档案不匹配的 PayVault 自动续签，直到用户主动重新登录或手动同步；[Database.kt](app/src/main/java/com/zeder11/kejian/data/Database.kt) 新增 `@Transaction` 方法 `switchEcardAccountAndConfig` 将清账单/余电与更新配置收进单一 SQLite 事务。
- **独立宿舍归属、换寝隔离与秒级/编号流水去重**：[SettingsStore.kt](app/src/main/java/com/zeder11/kejian/data/SettingsStore.kt) 为宿舍绑定新增独立 `roomStudentId` 与 `roomEpoch`，`401` 票据过期清令牌时保留归属，仅确认同账号重登（即便未带回房间参数）继续保留原宿舍，换号或未知归属一律清空；同会话换宿舍会递增 `roomEpoch`，[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `isElectricityWriteValid` 仅提交匹配当前 `roomEpoch` 与绑定参数的余电读数；[SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt) 优先提取 `billno` / `tradeno` / `orderno` 等服务端交易编号（`ecard-tx-` 前缀），[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `ecardDedupeKey` 取消 `.take(16)` 分级截断改用完整秒级时间，同分钟同商户同金额多笔流水不再漏记。
- **旋转不丢导出状态、0 字节 SAF 清理、提醒隔离与备份容量对齐**：[WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt)、[SemesterDialogs.kt](app/src/main/java/com/zeder11/kejian/ui/SemesterDialogs.kt)、[WeekScheduleImageExporter.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScheduleImageExporter.kt) 与 [MyScreen.kt](app/src/main/java/com/zeder11/kejian/ui/MyScreen.kt) 将周课表分享弹窗、历史学期查看器、周末开关及待保存 PNG / 历史 `.ics` 目标改为 `rememberSaveable`，旋转或配置重建后不丢状态，历史 `.ics` 按持久化 `archiveId` 从 Room 重查并在写入/压缩失败或目标消失时自动清理 0 字节空文件；[KeJianWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/KeJianWidgetProvider.kt)、[KeJianApplication.kt](app/src/main/java/com/zeder11/kejian/KeJianApplication.kt)、[BootAndTimeReceiver.kt](app/src/main/java/com/zeder11/kejian/reminder/BootAndTimeReceiver.kt) 与 [ReminderReceiver.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderReceiver.kt) 为三套小组件与闹钟重排接入独立异常隔离；[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 导出与导入统一对齐 `MAX_BACKUP_CHARS = 4_000_000` 并清理超限空文件。
- **统一身份认证轻量登录页与恢复指引微调**：[SitLoginPage.kt](app/src/main/java/com/zeder11/kejian/sit/SitLoginPage.kt) 去除填表前对验证码的提前拦截，有验证码时照常填写空用户名与密码（不绕过验证码、不自动点提交、不覆盖已有系统密码填充、不强勾「记住我」）；[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt)、[SitLoginSettingsDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitLoginSettingsDialog.kt) 与 [AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 在统一认证页隐藏地址栏、书签与底部灰色同步栏，将「填表并登录 / 仅填入信息」收拢为可选「填入已保存账号」及顶部单行提示，并把校园卡恢复文案默认指向「业务系统 → 校园卡业务」（并记录认证 `service` 地址供后续真机核对直连可行性）。
- **仪器测试修复与端到端回归验证**：修复 [RepositoryInstrumentedTest.kt](app/src/androidTest/java/com/zeder11/kejian/RepositoryInstrumentedTest.kt) `roomMigration1To2` / `roomMigration2To3` 缺失 `MIGRATION_6_7` / `MIGRATION_7_8` 与 [AppUiTest.kt](app/src/androidTest/java/com/zeder11/kejian/AppUiTest.kt) 页脚滚动后点击「恢复示例课程」的定位问题，同步更新 [SitLoginPageTest.kt](app/src/test/java/com/zeder11/kejian/sit/SitLoginPageTest.kt) 与 [SitLoginTrialTest.kt](app/src/androidTest/java/com/zeder11/kejian/SitLoginTrialTest.kt) 对含验证码时账密填充、保留已有输入及不提交表单的断言：
  - 分享配置（默认无密钥）：`101` 条 JVM 单元测试中 `100` 通过、`1` 按预期跳过（`Sm4Test`，`0` 失败）；Release Lint `0` 错误、`11` 警告（另 `1` 条 `Information`）；`:app:verifyShareReleaseApk` 与跨条目原始字节扫描确认零 SM4 密钥残留，`Release` 与 `AndroidTest` 构建通过。
  - 自用配置（`-PincludeSm4Key=true`）：`101` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；Release Lint `0` 错误、`12` 警告（`11` 条 `GradleDependency` + `1` 条 `KaptUsageInsteadOfKsp`，另有 `1` 条 `Information` `AutoboxingStateCreation`）；`:app:verifySelfUseReleaseApk` 与字节扫描确认 SM4 密钥仅存在于自用版（Release / Debug），`Debug` / `Release` / `AndroidTest` 构建通过。
  - `aapt2` 与 `apksigner` 验证三份产物清单均为 `com.zeder11.kejian` · `versionCode='16'` · `versionName='0.6.2.1'`，两份 Release 沿用既有正式签名（`60b76b337847f560c4744c14a29e7e7ad41993bb8fd3f734f6c457ce80aac791`），Debug 使用调试签名（`e835ca50d7747ec36acc187b9f1514c599e0daeb5d5576bb97c3a4a38eb1c575`）。因本机 `adb devices` 两端（`127.0.0.1:16416` 与 `127.0.0.1:7555`）均处于 `offline`，`connectedDebugAndroidTest` 与真机桌面小组件/SAF/统一认证/纯 5G 实机验收标为待办。
- SHA-256 校验值（`0.6.2.1` · `versionCode 16`）：
  - 自用版 Release：`D064913DD1E591C90D3C35007DD88FF48E7A91BA30FAE8944D46A12F086B2671`
  - 自用版 Debug：`1EBFE63E3B4A21358B72F70947E1B0D6F9D241367B1674B78BB91545A7237391`
  - 分享版 Release（最新）：`3DF9AB021D3E8B8CBB5BE2A452BAB13BDD849AAC720D0607C7681A6F141D7520`

## 0.6.2 桌面小组件矩阵与周课表微打磨 · 2026-11-23

- **扩展 3 套互补桌面小组件（共用样式引擎）**：
  - **课间 · 今日焦点**（[KeJianWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/KeJianWidgetProvider.kt)）：保留既有 `4×2` 焦点课程 / 明日预告 / 考期提醒与角标快捷付款码，全面接入主题层。
  - **课间 · 今日课程清单**（[TodayListWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/TodayListWidgetProvider.kt) + [TodayListWidgetService.kt](app/src/main/java/com/zeder11/kejian/widget/TodayListWidgetService.kt)）：可滚动 `ListView` 一次看完今天全部课程、今日考试与「上课中 / 待上 / 已下课」状态；无课时自动展示放假停课原因或明日首节预告。
  - **课间 · 本周课表网格**（[WeekGridWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/WeekGridWidgetProvider.kt) + [WeekGridWidgetRenderer.kt](app/src/main/java/com/zeder11/kejian/widget/WeekGridWidgetRenderer.kt)）：`4×4` 自适应缩放 Canvas 网格（严格限制位图缓冲 `<= 780 KB` 防 Binder 溢出），按是否有周末排课或处于周六日智能切换 5/7 列，自动裁剪空闲晚课行以放大白天字号，支持今日列高亮及可选非本周淡色课程；点击直达周课表（`kejian://shortcut/week`）。
  - **小组件透明度与动态取色**：[WidgetAppearanceHelper.kt](app/src/main/java/com/zeder11/kejian/widget/WidgetAppearanceHelper.kt) 与「我的 → 外观与背景」新增「小组件背景不透明度（`45%–100%`）」滑块及 Android 12+（API 31+）「小组件跟随系统动态取色」开关；拖动透明度滑块时先本地实时预览百分比，松手后在 `onValueChangeFinished` 统一落盘并刷新 3 类小组件。
  - **小组件边界刷新与快捷直达**：[ReminderScheduler.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderScheduler.kt)（经由 `ScheduleLogic.nextWidgetRefreshAt` 与 [ReminderReceiver.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderReceiver.kt)）在检测到桌面存在任意小组件时自动按最近一次当日开课/下课、考试起止或次日 `00:00:01` 排程轻量刷新（不依赖通知权限与提醒开关、不使用状态栏闹钟通道）；[AppRoot.kt](app/src/main/java/com/zeder11/kejian/ui/AppRoot.kt) 与 [AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 为 `kejian://shortcut/week` 接入 `openCurrentWeekTab()`，从小组件返回课表时自动定位回当前周。
- **周课表视图与直连容错微打磨**：[WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt)、[TodayScreen.kt](app/src/main/java/com/zeder11/kejian/ui/TodayScreen.kt) 与 [ScheduleLogic.kt](app/src/main/java/com/zeder11/kejian/logic/ScheduleLogic.kt)（及 [TodayScreen.kt](app/src/main/java/com/zeder11/kejian/ui/TodayScreen.kt) 顶部周次同步展示 `第 X / Y 周`）：
  - **今日列强化视觉定位与时刻线**：周表表头给今日列加上圆角主色高亮卡片（「周X·今」），今日课表列内按当前作息进度绘制细小主色时刻线与圆点指示，并接入 30 秒定时刷新与 `ON_RESUME` 返回即刷新。
  - **课表显示设置弹窗（「我的 → 外观与背景」同步联动）**：周视图右上角新增 `调色 / 视图设置` 按钮，支持持久开关「显示周六、周日」「课块显示任课教师」和「淡色显示非本周课程」（[ScheduleLogic.nonCurrentWeekSessionsForDay](app/src/main/java/com/zeder11/kejian/logic/ScheduleLogic.kt) 仅渲染不与本周正常排课冲突的空档时段）。
  - **顶部微缩学期进度条**：显示学期进度百分比与剩余周数；滑动查看其余教学周时可点击右侧提示「点此回本周」一键返回当前周。
  - **一卡通分项续签合并、会话归属与临界区并发保护**：[SettingsStore.kt](app/src/main/java/com/zeder11/kejian/data/SettingsStore.kt) 的 `EcardSessionCache` 新增 `studentId` 与单调递增 `sessionEpoch`（替换为不同 `accessToken` 时仅在确认同 `studentId` 且开启保留时继承旧宿舍参数，未知归属或换号一律清空旧宿舍与归属；退登、清除过期票据或换号时同步递增 `sessionEpoch`）；[SitEcardDirectClient.kt](app/src/main/java/com/zeder11/kejian/sit/SitEcardDirectClient.kt) 仅在明确确认前后两轮属于同一账号时按 `account` / `billsCurrent` / `billsPrev` / `elecRoom` 分项合并有效结果并剔除已补齐诊断；[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 与 [AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 将直连同步结果的会话校验（期望的 `accessToken` 与 `sessionEpoch`）、换号清理及入库全部收进同一把 `writeMutex` 临界区，并发换号或退登途中返回的旧结果会抛出 `StaleEcardSessionException` 安全丢弃。
- **离线验证结果**：
  - 分享配置（默认无密钥）：`98` 条 JVM 单元测试中 `97` 通过、`1` 按预期跳过（`Sm4Test`，`0` 失败，含 [EcardFailureTest.kt](app/src/test/java/com/zeder11/kejian/sit/EcardFailureTest.kt) 同号分项合并 / 未知归属与换号隔离及 `isWriteSessionValid` 并发换号/退登拒写单测、[LegacyEcardSessionTest.kt](app/src/test/java/com/zeder11/kejian/data/LegacyEcardSessionTest.kt) 仅确认同号继承宿舍单测、[ScheduleLogicTest.kt](app/src/test/java/com/zeder11/kejian/logic/ScheduleLogicTest.kt) `nextWidgetRefreshAt` 边界刷新单测及 [WeekGridWidgetRendererTest.kt](app/src/test/java/com/zeder11/kejian/widget/WeekGridWidgetRendererTest.kt) 字节预算测试）；Release Lint `0` 错误、`12` 警告；`:app:verifyShareReleaseApk` 与解压条目字节扫描确认零 SM4 密钥残留，`Release` / `AndroidTest` 构建通过。
  - 自用配置（`-PincludeSm4Key=true`）：`98` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过）；Release Lint `0` 错误、`12` 警告；`:app:verifySelfUseReleaseApk` 与字节扫描确认 SM4 密钥仅存在自用版（Release/Debug）DEX，`Debug` / `Release` / `AndroidTest` 构建通过。
  - `aapt2` 验证三份产物清单均为 `com.zeder11.kejian` · `versionCode='15'` · `versionName='0.6.2'`，两份 Release 沿用既有正式签名（`60b76b33...aac791`）。[AppUiTest.kt](app/src/androidTest/java/com/zeder11/kejian/AppUiTest.kt) 与 [RepositoryInstrumentedTest.kt](app/src/androidTest/java/com/zeder11/kejian/RepositoryInstrumentedTest.kt) 已扩充三套小组件 `RemoteViews` 与渲染预算检验、`kejian://shortcut/week` 回本周跳转、`EcardSessionCache.studentId` 归属与未知票据宿舍清理、同临界区 `StaleEcardSessionException` 并发换号/退登拒写、外观设置持久化及周表显示设置交互测试（已随 `androidTest` 编译打包，因本地 `adb devices` 两端均处于 `offline`，`connectedDebugAndroidTest` 与真机桌面添加 3 类小组件交互验收标为待办）。
- SHA-256 校验值（`0.6.2` · `versionCode 15`）：
  - 自用版 Release：`E7E3C7FAEEB1F17E2FA9894CC4907E4C69166A73C256C66A9AA977BEFDABC2AC`
  - 自用版 Debug：`29BA56D1ECDF0D8216C91ADA551954CD2D661E41561DCAEA1CECC8440F4A39C1`
  - 分享版 Release（最新）：`3A456CF6062E921E7BAD61FB4F3B3EBE049A7803C56701A1C39A9B33596CB827`

## 0.6.1 体验简化与周课表分享图 · 2026-11-23

- **自用版一卡通 `accountinfo` `403` 条件续签、分项容错与空票据首轮重读**：结合纯 5G 真机复现记录（`accountinfo · HTTP403 · No message available · cookie=1`），[SitEcardDirectClient.kt](app/src/main/java/com/zeder11/kejian/sit/SitEcardDirectClient.kt) 在 `executeWithSingleRenewalRetry` 中允许对已有本地付款码凭据（自用版且 `hasPayVaultCredentials() == true`）的 `/miniprogram/accountinfo` `FORBIDDEN`（403）触发单次 SM4 换票并丢弃旧 Cookie 后重试，分享版、无凭据、非 `accountinfo` 接口或重试仍 403 时保留诊断且**不再提前跳过流水与宿舍余电拉取**（`fetchDirectWithExecutor` 仅在 `AUTH_EXPIRED` 时提前中止，`FORBIDDEN` 仍继续独立拉取 `getbilldata` 与 `queryroominfo`，由 `mergeEcardSyncProfile` 保留上次余额并展示「余额未更新」提示）；[AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 通过 `resolveAndExecuteDirectSync` 修复本地票据为空且 `tryMintTokenFromPayVault()` 切换学号清绑定时，首轮请求仍携带旧宿舍参数的回归隐患。
- **「我的课间」页面收拢（9 卡合并为 7 卡）**：[MyScreen.kt](app/src/main/java/com/zeder11/kejian/ui/MyScreen.kt) 合并「学期」与「作息时间」为「**学期与作息**」（主视图直接入口为开启新学期与已归档历史学期，日期预设/总周数/校区作息/每节时间编辑收进「调整当前日期与作息」）；「上课与考试提醒」保留核心开关，把课中进度通知、线上课每周提醒、社团活动提醒与强提醒闹钟通道收进「更多提醒选项」；去除独立的「重新开始」卡片，改为「**数据与备份**」（折叠「从 CSV 表格导入」，底部仅在 `BuildConfig.DEBUG` 下保留「恢复示例课程」并保留「清空全部课程」）。
- **正式版全新安装空课表引导**：[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 的 `ensureSampleData(allowSampleSeed = BuildConfig.DEBUG)` 在正式版（`!BuildConfig.DEBUG`）全新安装时不自动灌入示例课表；[AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt) 新增 `initializedFlow` 等待启动加载完成，[TodayScreen.kt](app/src/main/java/com/zeder11/kejian/ui/TodayScreen.kt) 与 [WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt) 在 `!state.loading && state.courses.isEmpty()` 时显示「从正方教务导入」与「手动添加」引导，已有课程用户的周末或空周继续保持原样「今天没有课」状态。
- **周课表高清晰度 PNG 分享图（当前周 + 历史归档共用）**：新增 [WeekScheduleImageExporter.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScheduleImageExporter.kt)、[file_paths.xml](app/src/main/res/xml/file_paths.xml) 及 [AndroidManifest.xml](app/src/main/AndroidManifest.xml) 受限 `FileProvider`（仅开放 `cache-path` 下的 `shared_schedules/`）。周课表右上角与 [SemesterDialogs.kt](app/src/main/java/com/zeder11/kejian/ui/SemesterDialogs.kt) 的「回看旧学期」均共用同一套离屏 `Canvas` + `StaticLayout` 两阶段渲染导出：默认沿用 5 天/7 天设置，预览状态与选项强绑定（切换周末立即置空旧图、锁定开关防止导出旧图或已回收位图异常），网格中被省略号截断的标题/教室及单节/重叠课略去的教师信息均于图底卡片追加「完整 · 周X 第X节」明细，系统分享缓存改为按 24 小时过期与最近 10 张上限清理以避免连续分享失效。
- **离线验证结果**：
  - 自用配置（`-PincludeSm4Key=true`）：`91` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过，含 [EcardFailureTest.kt](app/src/test/java/com/zeder11/kejian/sit/EcardFailureTest.kt) 的 `403` 单次续签、余额 `403`/流水与余电继续成功、空票据首轮重读，及 [WeekScheduleImageExporterTest.kt](app/src/test/java/com/zeder11/kejian/ui/WeekScheduleImageExporterTest.kt) 的网格快照与按年龄清理缓存测试）；Release Lint `0` 错误、`12` 警告；`:app:verifySelfUseReleaseApk` 与解压条目字节扫描确认 SM4 密钥存在自用版（Release/Debug）DEX，`Debug` / `Release` / `AndroidTest` 构建通过。
  - 分享配置（默认无密钥）：`91` 条 JVM 单元测试中 `90` 通过、`1` 跳过（`Sm4Test` 密钥依赖测试按预期跳过，`0` 失败）；Release Lint `0` 错误、`12` 警告；`:app:verifyShareReleaseApk` 与解压条目字节扫描确认零 SM4 密钥残留，`Release` / `AndroidTest` 构建通过。
  - `aapt2` 验证三份产物清单均为 `com.zeder11.kejian` · `versionCode='14'` · `versionName='0.6.1'`，两份 Release 沿用既有正式签名（`60b76b33...aac791`）。[AppUiTest.kt](app/src/androidTest/java/com/zeder11/kejian/AppUiTest.kt) 与 [RepositoryInstrumentedTest.kt](app/src/androidTest/java/com/zeder11/kejian/RepositoryInstrumentedTest.kt) 已更新并新增空课表引导、周末预览重算、图底补全扩展高度、连续分享双文件留存及 `FileProvider` 权限校验测试（已随 `androidTest` 编译打包，因本机 `adb devices` 中 `127.0.0.1:16416` / `127.0.0.1:7555` 均处于 `offline`，`connectedDebugAndroidTest` 与真机纯 5G 单点「同步」及分享实图目视验收标为待办）。
- SHA-256 校验值（`0.6.1` · `versionCode 14`）：
  - 自用版 Release：`89558F2988D9430D8F53D9CEC7C965522D9B523566759B4E80BAC730425D04D6`
  - 自用版 Debug：`D7DE6E1CD79123856DAEDF9265AC23BE6BDE3E4627001640491FABAA65AA103A`
  - 分享版 Release（最新）：`0AAFD81E876B00CF4867B83AD338CF6E793E3AD96F8392AC921C78F6D3D45928`

## 0.6.0.1 数据一致性与稳定性补丁 · 2026-11-23

- **同学期教务「先归档」不再丢本地记录**：[ScheduleRepository.replacePortalSchedule](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt) 在勾选「覆盖导入前先将当前课表归档到历史记录」后，改为在同一 Room 事务内保存旧快照并继续执行原有的 `portalImportImpact`、保留课程/时段、考试、待办和调休规则；[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) 同步提示改开学日期开启新学期走「我的 → 开启新学期」。
- **备份恢复前置预览与历史档案保护**：在「我的 → 恢复备份」先解码校验并弹出 [BackupImportPreviewDialog](app/src/main/java/com/zeder11/kejian/ui/SemesterDialogs.kt)，清晰列出恢复内容与对本机历史学期的影响；恢复 `v1–v5` 或无历史学期的备份时默认 `KEEP_LOCAL` 保留本机已有归档，恢复携带历史学期的 v6 备份时默认 `MERGE_BY_ID` 合并保留本机独有档案，仅用户显式确认替换时才覆盖。
- **Room v8 原子事务纳入 `SemesterSettings` 与 `CampusProfile`**：新增 `app_config` 单行配置表（Room `version = 8`、`MIGRATION_7_8` 与 `8.json`），首次升级从 DataStore 平滑迁入；换学期（`archiveAndSwitchSemester`）、教务导入与整表备份恢复全在同一 SQLite `@Transaction` 内提交，同时让 [ReminderScheduler.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderScheduler.kt)、[ReminderReceiver.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderReceiver.kt) 与 [KeJianWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/KeJianWidgetProvider.kt) 统一改读 Room 配置源，彻底消灭“新课表配旧校历”及恢复部分写入的半状态窗口。
- **`.ics` UTF-8 码点折行修复**：[IcsScheduleExporter.kt](app/src/main/java/com/zeder11/kejian/data/IcsScheduleExporter.kt) 改用 `codePointAt` + 完整码点 UTF-8 字节计数折行，解决边界处 `📚`、扩充区汉字被拆成孤立代理导致损坏或超过 75 字节的问题。
- **一卡通重试会话修正与 `403` 诊断**：抽离 `SitEcardDirectClient.executeWithSingleRenewalRetry` 修复换账号清宿舍绑定后重试仍沿用旧 `session` 宿舍参数的隐患（并跳过残留 WebView Cookie）；为 `403` 新增脱敏接口/状态/响应文本摘要，仅当服务端明确返回会话失效提示或 `retcode = 401` 时自动重换票，普通 `403` 保留紧凑诊断标签便于真机定性。
- **离线验证结果**：
  - 自用配置（`-PincludeSm4Key=true`）：`84` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过，含 emoji 边界折行、`403` 分类与换号重试、`8.json` 与 `MIGRATION_7_8` 校验）；Release Lint `0` 错误、`12` 警告；`:app:verifySelfUseReleaseApk` 与解压条目字节扫描确认 SM4 密钥仅存在自用版 DEX，`Debug` / `Release` / `AndroidTest` 构建通过。
  - 分享配置（默认无密钥）：`84` 条 JVM 单元测试中 `83` 通过、`1` 跳过（密钥依赖测试按预期跳过，`0` 失败）；Release Lint `0` 错误、`12` 警告；`:app:verifyShareReleaseApk` 与解压条目字节扫描确认零 SM4 密钥残留，`Release` / `AndroidTest` 构建通过。
  - `aapt2` 验证三份产物清单均为 `com.zeder11.kejian` · `versionCode='13'` · `versionName='0.6.0.1'`；[RepositoryInstrumentedTest.kt](app/src/androidTest/java/com/zeder11/kejian/RepositoryInstrumentedTest.kt) 已补充 `v6→v8` 迁移、同事务回滚、`archiveCurrentName`+保留本地记录与 v5/v6 档案保留测试（已随 `androidTest` 编译打包，待连接真机/模拟器运行）。
- SHA-256 校验值（`0.6.0.1` · `versionCode 13`）：
  - 自用版 Release：`C431D9BE3B8EF4EEF70F8D487C718BAF918CF1A84BA10641E542EDF43FB77CD9`
  - 自用版 Debug：`9464B1C852C5DF5C70E270B219FA0B12FA4155504317F51E79A0B9338E68B4C2`
  - 分享版 Release（最新）：`4B81038A800A3119F8F4749F0F35878EB9124313B649D87E1E24B770E7DD0DDE`

## 0.6.0 功能版（学期归档与换学期 · 标准 .ics 日历导出 · 快捷付款码入口）· 2026-11-23

- **学期归档与换学期（Room v7 · 原子事务切换）**：
  - 数据库升级至 Room v7（`MIGRATION_6_7` 与 `7.json` schema），新增 `archived_semesters` 表保存旧学期的版本化 JSON 快照（`ArchivedSemesterPayload`）。「我的」页提供两个清晰入口：**「回看旧学期」**（全屏只读浏览周课表网格及课程/考试/待办汇总，支持导出旧学期 `.ics` 与删除单条归档，不写入激活表/设置/提醒/小组件）与**「开启新学期」**（配置新学期日期/作息/空白或 CSV 预览 → 二次确认页展示旧学期处理与新学期生效项 → 通过 Room `archiveAndSwitchSemester` / `replaceSemesterSchedule` 单事务提交切换）。
  - 换学期仅替换课表相关表（`courses`、`sessions`、`day_overrides`、`session_exceptions`、`exams`、`course_todos`），**完整保留**已有的成绩/GPA、一卡通流水与余额、宿舍余电读数、校园档案与本机加密凭据。教务「覆盖导入」弹窗亦新增「覆盖导入前先将当前学期归档到历史记录」勾选项。
  - 多学期整表备份升级为 `schemaVersion = 6`，导出包含 `archivedSemesters` 并校验内嵌历史快照，兼容读取 `v1–v6` 历史备份（导入上限调整为 `4,000,000` 字符）。
- **标准 `.ics` 日历文件导出（RFC 5545）**：
  - 「我的 → 数据与备份」及「回看旧学期」新增**「导出日历文件」**，通过系统文件选择器导出 `Asia/Shanghai` 时区（含 `VTIMEZONE`、`\r\n` 行尾、75 字节 UTF-8 安全折行、稳定事件 `UID`）的标准 `.ics` 文件；课程基于 `ScheduleLogic.planForDate` 展开（覆盖教学周之外的调休补课及单节调室/停课），考试直接遍历 `exams` 表导出（覆盖教学周之外的期末/补考）。
- **今日页与桌面小组件快捷付款码入口**：
  - 今日页顶部新增**「付款码」**快捷按钮，桌面小组件右下角新增独立可点击的二维码图标（`PendingIntent` `requestCode = 101` 直达 `kejian://shortcut/qrcode`，点击小组件主体仍打开课表），复用原有自用直连与分享版 H5 回退逻辑。
- **暂缓至后续版本（`0.6.1+`）**：一键正方全同步（需先精确界定课表/考试/成绩 `xnm`/`xqm` 范围）、基于当次实得余额的低余额提醒、历史/周课表长图分享。
- **离线验证结果**：
  - 自用配置（`-PincludeSm4Key=true`）：`80` 条 JVM 单元测试全部通过（`0` 失败、`0` 跳过，含 `IcsScheduleExporterTest`、`RoomSchemaMigrationTest` 与 v6 `BackupCodecTest`）；Release Lint `0` 错误、`12` 警告；`:app:verifySelfUseReleaseApk` 与解压条目字节扫描确认 SM4 密钥仅存在自用版 DEX，`Debug` / `Release` / `AndroidTest` 构建均通过。
  - 分享配置（默认无密钥）：`80` 条 JVM 单元测试中 `79` 通过、`1` 跳过（密钥依赖测试按预期跳过，`0` 失败）；Release Lint `0` 错误、`12` 警告；`:app:verifyShareReleaseApk` 与解压条目字节扫描确认零 SM4 密钥残留，`Release` / `AndroidTest` 构建均通过。
  - `aapt2` 验证三份打包产物清单均为 `com.zeder11.kejian` · `versionCode='12'` · `versionName='0.6.0'`。
- **真机待测验收主线**：从 `0.5.3` Release 同签名覆盖升级至 `0.6.0`（触发 Room `6→7` 迁移） → 归档旧学期并切换新学期（核对成绩/流水/余电保留） → 只读回看旧学期 → 导出 `.ics` 用系统日历验证 → 导出并恢复 v6 多学期整表备份；以及今日页/桌面小组件付款码入口在自用版与分享版的真机体验。
- SHA-256 校验值（`0.6.0` · `versionCode 12`）：
  - 自用版 Release：`0BAA297761B2B9D95D7BE1BA3DB635915E619FE937C46C13A6C068F4A8C76732`
  - 自用版 Debug：`C6DEB6DEAC5E5E22BB5A13E3E7B5CCF996E78E56F58F942DE684D6492EE656AB`
  - 分享版 Release（最新）：`29DE73D34706142A653918ABE670ED91248E7269BDB5926DBE03DE7250137CC9`

## 0.5.3 稳定性补丁（默认分享防呆 · 会话/账单隔离 · 防截屏与分项时间）· 2026-11-22

- **构建默认无密钥防呆**：`app/build.gradle.kts` 改为默认构建无密钥分享版，仅显式传 `-PincludeSm4Key=true` 才注入密钥；新增 Gradle 自动校验任务 `verifyShareReleaseApk` / `verifySelfUseReleaseApk`；「我的」页底部明确区分 `自用版` / `分享版`。
- **凭据清除与换账号隔离**：清除付款码凭据时同步清除本地校园卡会话与旧绑定状态；更换学号重新认证时自动隔离旧账户流水与电费读数并重置宿舍绑定。
- **付款码防误刷与截屏保护**：到 60 秒刷新期限或锁屏超时回前台时立即隐藏旧二维码并显示「正在刷新付款码…」；亮码弹窗启用 `FLAG_SECURE` 系统防截屏保护。
- **分项同步时间与部分失败提示**：`CampusProfile` 拆分 `cardLastUpdated`、`billsLastUpdated`、`electricityLastUpdated` 与 `lastSyncIncompleteHint`，仅流水更新时不再误推余额同步时间，校园页直接标出未更新项目。
- **离线验证结果**：自用配置 76 条单元测试全部通过（`0` 失败、`0` 跳过），分享配置 75 条通过、1 条密钥依赖测试按预期跳过；两种配置 Release Lint 均为 `0` 错误、`12` 警告（11 条依赖版本提示 + 1 条 Kapt 提示）；`verifyShareReleaseApk` 与 `verifySelfUseReleaseApk` 与字节扫描均通过。
- SHA-256 校验值（`0.5.3` · `versionCode 11`）：
  - 自用版 Release：`F4B1C6628246EFEB055AD53BC919593457990BBE2C890474E43754C3BE4867A3`
  - 自用版 Debug：`582B35EEB8EA7F430CA8B52E80740CA0D695F851A99573E123B50000AC65C4D0`
  - 分享版 Release（最新）：`8655C11939E16E45003DECFC2BF181CBEEA6A2A286292A2E45990C36B6BD75F6`
  - `0.5.1` 原正式版归档（11-19）：`D77552071227CE877F16FD101A76D86C7DFDB0C2D24B627366D0EEBC3782E8E5`

## 付款码独立入口 · 2026-11-21

- 从「校园 → 出示动态付款码」（已还原回一卡通主卡片内、网页与充卡按钮上方）或桌面「付款码」快捷方式打开专用页面。专用页复用学校电子校园卡的 WebView 登录会话，打开和退出时都不触发余额、流水或余电同步。需要重登时可前往融合门户，从「校园卡 → 详情」恢复会话后返回付款码。
- 课间仍通过学校电子校园卡 H5 显示付款码。真机试用返回「无权限访问」，纯 5G 出码尚未实现。双开的小应在纯 5G 下先走统一认证，再输入一卡通密码后首次显示付款码。先前真机测试在出码期间已观察到小应直连学校卡站。移动端授权和取码的具体方式仍待确认。 [详细证据与 Gemini 提问](<04-说明与交接文档/校园卡付款码调研与 Gemini 交接.md>)
- 本轮已验证 65 条 JVM 单元测试全部通过，Release Lint 为 0 个错误、9 个警告（8 条依赖版本提醒 + 1 条 Kapt 提醒），`:app:assembleRelease` 与 `:app:assembleDebugAndroidTest` 构建通过（`AppUiTest.kt` 已补充滚动定位；最新 UI 仪器测试与真机重登恢复流程待复测）。
- 试用包 SHA-256 为 `C34180F33EAB911A55B4CA396FF71841940A69C80AEA4E3E5BC9C2BA50E385D1`。

## 一键登录试用进度 · 2026-11-21

试用包和正式包在「我的」页都显示 `0.5.1 · Release`。一键登录试用包的 SHA-256 为 `2785C727B8DBE4DEBD0D37E44DB4D440C4E8762916D78C9C59B6C84B3377C6B9`。

1. 校园卡提示需要登录时，点「恢复校园卡」或右上角「同步」，进入融合门户列表。真机已确认，列表上的教务、学工和校园卡入口会在需要时跳转统一认证。校园卡入口仍由用户在网页上点击「校园卡 → 详情」。
2. 校外由用户在 EasyConnect 连接。在恢复页面打开 EasyConnect 后切回课间，该页面会重试一次。随后在同一个内置浏览器复用校方已有会话，或者按学校页面要求登录。
3. 可在「校园 → 上应大 SIT 服务入口 → 统一认证设置」加密保存账号和密码。学校登录页上点「填表并登录」，触发一次填写和提交尝试，也可点「仅填入信息」后自己提交。填写限于可见的校方 HTTPS 登录主页面与同源登录表单。遇到验证字段或无法安全识别的提交按钮，改由用户在网页上操作。用户可以在原设置页删除凭据。密钥由 Android Keystore 管理，加密文件存放于应用的 `noBackupFilesDir`，凭据也与课表 JSON 导出分开。
4. 打开校园卡业务页后，课间尝试同步余额、流水和绑定宿舍的余电，显示各项结果。此前真机已确认手动同步一次可以更新余电。付款码使用学校电子校园卡网页，能否校外访问由学校入口和当前会话决定。

**这版已验证**。65 条 JVM 单元测试通过，Release Lint 为 0 错误、1 个 Kapt 警告。MuMu 模拟表单已验证仅填写、提交一次、重复点击拦停、验证码和滑块拦停，以及表单提交地址或方式异常时的处理。本机加密保存、读取与删除也通过测试。

在 MuMu 验证了从上一份 Release 覆盖安装、冷启动和打开校园卡付款码网页入口。全量仪器回归 18 项中有 2 项超时，分别等候付款码页控件和学期周数校验提示。一键登录专项测试通过。

**接手先看真机结果**。确认真实统一认证页上的「填表并登录」是否识别并提交表单，登录后能否自动刷新余额、流水和余电，以及隔夜后学校是否仍接受已有会话。记录提交后若仍留在统一认证页时，学校显示的提示类型。

## 构建和验证

本机用 JDK 17、Gradle 8.7 和 Android SDK，安装位置都在 `D:\AndroidBuild`。项目没有 Gradle Wrapper，SDK 路径由根目录 `local.properties` 指定。

- 双击构建自用版 Debug 脚本运行 JVM 单元测试，带 `-PincludeSm4Key=true` 编译后输出到 01 目录。 [构建自用版Debug包.bat](03-构建脚本工具/构建自用版Debug包.bat)
- 双击构建自用版 Release 脚本运行 JVM 单元测试，带 `-PincludeSm4Key=true` 编译并通过 `verifySelfUseReleaseApk` 后输出到 01 目录。 [构建自用版Release包.bat](03-构建脚本工具/构建自用版Release包.bat)
- 双击构建分享版 Release 脚本运行 JVM 单元测试，按无密钥配置编译并通过 `verifyShareReleaseApk` 后输出到 02 目录。Gradle 使用本机 `keystore/signing.properties` 配置 Release 签名。 [构建分享版Release包.bat](03-构建脚本工具/构建分享版Release包.bat)

在项目根目录也可以用 PowerShell 分别运行下面的任务。仪器测试需要先连接模拟器或测试机。

```powershell
$env:JAVA_HOME = 'D:\AndroidBuild\jdk-17.0.2'
$env:ANDROID_HOME = 'D:\AndroidBuild\sdk'
$gradle = 'D:\AndroidBuild\gradle-8.7\bin\gradle.bat'
& $gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
& $gradle :app:connectedDebugAndroidTest
& $gradle :app:lintRelease :app:assembleRelease
```

## 修改入口

| 要改的地方 | 先看这里 |
| --- | --- |
| 周课表布局、长课块、今日页 | [WeekScreen.kt](app/src/main/java/com/zeder11/kejian/ui/WeekScreen.kt)、[TodayScreen.kt](app/src/main/java/com/zeder11/kejian/ui/TodayScreen.kt)、[ScheduleLogic.kt](app/src/main/java/com/zeder11/kejian/logic/ScheduleLogic.kt) |
| 校历、作息、调休、课程和备份 | [Models.kt](app/src/main/java/com/zeder11/kejian/data/Models.kt)、[ScheduleRepository.kt](app/src/main/java/com/zeder11/kejian/data/ScheduleRepository.kt)、[Database.kt](app/src/main/java/com/zeder11/kejian/data/Database.kt)、[SettingsStore.kt](app/src/main/java/com/zeder11/kejian/data/SettingsStore.kt) |
| 正方/学工导入、覆盖预览、考试、成绩与二课 | [SitPortalParser.kt](app/src/main/java/com/zeder11/kejian/sit/SitPortalParser.kt)、[SitJsScripts.kt](app/src/main/java/com/zeder11/kejian/sit/SitJsScripts.kt)、[PortalSyncOrigin.kt](app/src/main/java/com/zeder11/kejian/sit/PortalSyncOrigin.kt)、[SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt) |
| 一卡通、第二课堂与校园服务入口 | [CampusScreen.kt](app/src/main/java/com/zeder11/kejian/ui/CampusScreen.kt)、[SecondClassSection.kt](app/src/main/java/com/zeder11/kejian/ui/SecondClassSection.kt)、[SecondClassLogic.kt](app/src/main/java/com/zeder11/kejian/logic/SecondClassLogic.kt)、[AppViewModel.kt](app/src/main/java/com/zeder11/kejian/ui/AppViewModel.kt)、[SitEcardDirectClient.kt](app/src/main/java/com/zeder11/kejian/sit/SitEcardDirectClient.kt)、[EcardSyncSections.kt](app/src/main/java/com/zeder11/kejian/sit/EcardSyncSections.kt) |
| 原生纯 5G 付款码直连 | [PaymentCodeDialog.kt](app/src/main/java/com/zeder11/kejian/ui/PaymentCodeDialog.kt)、[EcardPaymentCodeClient.kt](app/src/main/java/com/zeder11/kejian/sit/EcardPaymentCodeClient.kt)、[EcardPayVault.kt](app/src/main/java/com/zeder11/kejian/data/EcardPayVault.kt)、[Sm4.kt](app/src/main/java/com/zeder11/kejian/sit/Sm4.kt) |
| 校园卡恢复与统一认证填表 | [SitPortalDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitPortalDialog.kt)、[SitLoginSettingsDialog.kt](app/src/main/java/com/zeder11/kejian/ui/SitLoginSettingsDialog.kt)、[SitLoginPage.kt](app/src/main/java/com/zeder11/kejian/sit/SitLoginPage.kt)、[SitLoginVault.kt](app/src/main/java/com/zeder11/kejian/data/SitLoginVault.kt)、[SitLoginTrialTest.kt](app/src/androidTest/java/com/zeder11/kejian/SitLoginTrialTest.kt) |
| 课前、考试、活动、线上课提醒与桌面小组件 | [ReminderScheduler.kt](app/src/main/java/com/zeder11/kejian/reminder/ReminderScheduler.kt)、[KeJianWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/KeJianWidgetProvider.kt)、[TodayListWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/TodayListWidgetProvider.kt)、[WeekGridWidgetProvider.kt](app/src/main/java/com/zeder11/kejian/widget/WeekGridWidgetProvider.kt)、[WidgetAppearanceHelper.kt](app/src/main/java/com/zeder11/kejian/widget/WidgetAppearanceHelper.kt) |
| 测试 | [JVM 单元测试](app/src/test/)、[仪器测试](app/src/androidTest/)、[Room schema](app/schemas/) |

默认用奉贤 11 节作息，2026 年秋季第 1 周从 9 月 14 日开始。奉贤第 8 节为 15:45–16:30。「我的」可切换徐汇作息，调休弹窗可导入当学期放假调休预设。数据库当前为 Room v10，v9 → v10 为课程新增课程代码和教学班。JSON 备份默认写 `schemaVersion = 7`（含 `archivedSemesters` 与二课配置/记录/活动），可读 `v1–v7`。

## 0.5.1 正式版

- 门户按页面启用教务或一卡通同步按钮，页面加载、访问失败或需要切换入口时给出提示。网页消息沿用现有 HTTPS 来源及主框架校验。
- 导入预览同时显示定时课、线上或无固定时段课程、上课时段。勾选项决定参与对比的课程范围，实践备注只补充说明。
- 61 条 JVM 单元测试和 16 条 MuMu Android 15 仪器测试通过。Debug 和 Release 的 Lint 均为 0 错误、1 个 Kapt 警告。两个构建均从各自同签名的 0.5.0 覆盖安装并冷启动成功。
- 用户反馈 0.5.1 真机试用通过。正式包沿用本轮 Release 测试包的二进制和签名，SHA-256 为 `D77552071227CE877F16FD101A76D86C7DFDB0C2D24B627366D0EEBC3782E8E5`。

## 0.5.0 修复与验证

- 教务重导优先用教学班 ID 匹配，缺失时用教师、教室和节次辅助判断。覆盖预览会提示歧义和受影响的本地记录，默认保留对应课程或节次。
- WebView 同步消息校验各业务的 HTTPS 来源和主框架。一卡通会话移入不参与系统备份的目录，同时清理旧偏好里的令牌。
- 线上课摘要按时间选最近的提醒。余额、流水和余电分开记录结果，流水分页未取完时显示部分同步。多节连堂课的文字布局按卡片高度调整。[长课块模拟器截图](04-说明与交接文档/验证/2026-11-19-周课表长课块.png)
- **构建与静态检查**。61 条 JVM 单元测试通过，Debug 和 Release 的 Lint 各 0 个错误、1 个警告。
- **MuMu Android 15**。15 条仪器测试通过。两个修复包分别从同签名的旧 0.5.0 覆盖安装并冷启动。Debug 的 Room 5→6 迁移保留了样例库中的 5 门课和 7 个节次。
- **真机已验证教务课表预览**。11 月 19 日，内置浏览器在 `https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu` 上成功提取课表。预览识别到 26 门有固定时段的课、39 个上课时段，勾选 1 门线上课程后，27 门均与本地记录匹配，未显示新增或时段变动。本次只确认到预览，截图未记录 APK 构建类型或具体联网方式。
- **0.5.0 的真机记录覆盖范围**。上述截图只记录教务预览。WebVPN 代理页同步、实际写入、校园卡服务、系统备份恢复及通知送达在这一轮未单独记录。

本机文件入口见 [从这里开始.html](从这里开始.html)。
