# GitStars Android

用手机发现开源项目、筛选仓库并查看选型证据。客户端采用 Java 17、XML、ViewBinding、AndroidX Navigation 和 Material 3。最低系统为 Android 8.0（API 26）。

[分步实施与验收进度](docs/GitStars-Android-分步实施计划.md) · [产品需求](docs/GitStars-Android-PRD.md) · [技术设计](docs/GitStars-Android-Technical.md) · [服务端分支](https://github.com/xxh11432/GitStarts/tree/feature/android-app)

## 当前交付范围

截至 2026-12-25，Android 已实现阶段 06 至 15 的客户端功能，**阶段 16 本地回归与发布准备完成，暂不放行**。仍需外部联调、正式签名、真机验收及服务端修复合并复测。登录流程已更新，当前接口见[服务端移动登录说明](https://github.com/xxh11432/GitStarts/blob/feature/android-app/deploy/mobile-auth.md)。历史验收文档保留当时的实现记录。

| 阶段 | 客户端交付 |
| --- | --- |
| [06](docs/GitStars-Android-分步实施计划.md#阶段-06-验收记录) | GitHub OAuth、邮箱验证码登录、注册确认、游客返回和账号隔离。 |
| [07](docs/阶段-07-验收.md) · [08](docs/阶段-08-验收.md) · [09](docs/阶段-09-验收.md) | 发现榜单与公开缓存、探索搜索筛选和分页、仓库详情、README 摘要与公开分享。 |
| [10](docs/阶段-10-验收.md) · [11](docs/阶段-11-验收.md) | 个人主页、额度、收藏与备注、想法和会话及对比历史、退出与账号删除确认。 |
| [12](docs/阶段-12-验收.md) · [13](docs/阶段-13-验收.md) | AI 流式聊天、停止和恢复、找项目、匹配条件与候选证据。 |
| [14](docs/阶段-14-验收.md) · [15](docs/阶段-15-验收.md) | 对比篮、流式对比矩阵、保存状态、历史详情、只读分享与撤销。 |
| [16](docs/阶段-16-发布准备与回归报告.md) | A01–A15 验收矩阵、构建与签名核查、安全审查、发布条件及回退步骤。 |

从“我的 → 历史与账号管理 → 对比”或已保存的对比结果打开详情。先预览内容，再确认创建链接。任何持有链接的人都能用浏览器匿名阅读。关闭系统分享面板不会撤销链接，需在详情中选择“撤销分享”。撤销无法收回已复制的内容。

从“库 → 登录 GitStars”进入。勾选协议后可在系统浏览器中使用 GitHub 授权，也可输入邮箱获取 6 位验证码。选择“稍后再说”或成功登录都会返回原页。未绑定身份须明确选择“创建新账号”才会注册。

已有网页账号请用同一个 GitHub 账号登录。若要改用邮箱，请先在网页“我的 → 账号设置”绑定邮箱。系统不会根据 GitHub 资料中的邮箱自动合并账号。仅使用旧登录方式的用户须在切换前完成身份迁移，否则退出后无法访问原账号。

退出或切换账号会立即清空本地会话。若服务端退出未确认，原会话可能仍在服务端有效。用户协议和隐私政策入口目前提供开发预览说明，正式文本与联系方式待发布前确认。

## 构建与验证

使用 Android Studio 打开根目录，安装 Android SDK 37 并设置 SDK 路径。Gradle Wrapper 9.6.0 使用 JDK 25 启动，Java 源码和字节码为 17。Windows 执行下列命令，macOS 或 Linux 将 `.\gradlew.bat` 换成 `./gradlew`。

```powershell
.\gradlew.bat assembleDebug lintDebug
.\gradlew.bat testDebugUnitTest assembleDebugAndroidTest "-PGITSTARS_TEST_URL="
.\gradlew.bat connectedDebugAndroidTest "-PGITSTARS_TEST_URL="
.\gradlew.bat assembleStaging assembleRelease
.\gradlew.bat installDebug
```

测试命令显式清空调试网关，让分享链接测试使用本机模拟服务。设备测试使用独立模拟器或测试设备。测试 Runner 隔离应用账号，登录测试连接本机 MockWebServer，GitHub 回调使用测试数据。测试参数运行时生成，无需真实网关或第三方凭据。APK 位于 `app/build/outputs/apk/`。不要把本机路径、签名文件或凭据提交到版本库。

历史回归结果见[发布准备与回归报告](docs/阶段-16-发布准备与回归报告.md)。

### 待验证与已知缺口

- 阶段 08 发现服务端 `listRepos` 缺少唯一键次排序。同分数据可能跨页重复或遗漏，客户端去重无法补回漏项。
- 阶段 11 发现删除账号只明确注销当前请求会话，其他设备旧会话可能仍有效。服务端需补齐全会话失效并进行手机、网页双端验证。
- 真实邮件送达、GitHub 授权与浏览器回调、预发布 HTTPS 网关、跨端收藏和历史同步、AI 弱网与额度账本、系统分享面板与无痕网页访问及撤销仍待验证。网页 Next.js 安全更新提示仍需复核。
- 上述两项服务端缺口正由独立分支修复。发布前还需补齐正式条款和反馈入口，在签名发布包上完成 30 次冷启动与 30 次搜索 P95 实测，复核 360 dp、150% 字号、深浅色与 TalkBack。

## 环境

| 构建类型 | 应用 ID | 网关根地址 | GitHub OAuth App 回调 |
| --- | --- | --- | --- |
| debug | cn.gitstars.app.debug | GITSTARS_TEST_URL | cn.gitstars.app.debug://oauth/github |
| staging | cn.gitstars.app.staging | GITSTARS_STAGING_URL | cn.gitstars.app.staging://oauth/github |
| release | cn.gitstars.app | GITSTARS_RELEASE_URL | cn.gitstars.app://oauth/github |

正式版默认访问 `https://www.gitstars.cn/`。可通过 Gradle 属性或同名环境变量覆盖，显式传入空值可禁用网关。若两者均未设置，debug 构建会从项目根目录的 `local.properties` 读取 `GITSTARS_TEST_URL`。该文件仅在本机生效，不提交到版本库。基址只填网关根地址，应用使用同站的 `/api/` 和 `/ai/`。示例为本机隔离测试服务。

```powershell
.\gradlew.bat installDebug "-PGITSTARS_TEST_URL=http://10.0.2.2:8080/"
```

未设置基址时不会连接真实服务。可以在用户目录的 `.gradle/gradle.properties` 中注入非敏感地址。仅调试包允许 localhost、127.0.0.1 和 10.0.2.2 的 HTTP。其他主机与预发布、正式包均要求 HTTPS。staging 与 release 默认不签名，分发时由受控环境分别签名。所有 BuildConfig 字段均能从 APK 读取，严禁填入密钥。

正式版和调试版可共用一个移动 GitHub OAuth App。按上表登记 release 和 debug 的完整回调地址，关闭通配符，服务端设置默认回调为 release 并启用 `MOBILE_GITHUB_ALLOW_DEBUG=true`。App 发起登录时按当前包名传入 `redirectUri`，并校验服务端返回的地址。预发布版单独配置。仅在服务端配置 MOBILE_GITHUB_CLIENT_ID、MOBILE_GITHUB_CLIENT_SECRET、MOBILE_GITHUB_REDIRECT_URI，以及 SMTP_HOST、SMTP_PORT（默认 587，STARTTLS）、SMTP_USERNAME、SMTP_PASSWORD、SMTP_FROM 和两把身份保护密钥。客户端使用系统浏览器和 PKCE，服务端负责兑换授权码。授权期间进程退出需要重新登录。

网关应转发 HTTPS 协议信息并开启安全 Cookie。服务端会话使用 `GS_SESSION`、HttpOnly、Secure、SameSite=Lax、Path=/。客户端限定同源，不跟随重定向，只将确认后的会话用 Android Keystore 和 AES-GCM 加密保存在禁止备份的目录。匿名会话、CSRF 和验证码等仅留在内存。登录后重取 CSRF 并经 `/api/auth/me` 核实用户。服务端的 403 无法区分权限和 CSRF 错误，应用不自动重放写请求，下次手动操作才刷新令牌。
