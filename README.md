# GitStars Android

用手机发现开源项目、筛选仓库并查看选型证据。客户端采用 Java 17、XML、ViewBinding、AndroidX Navigation 和 Material 3。最低系统为 Android 8.0（API 26）。

[分步实施与验收进度](docs/GitStars-Android-分步实施计划.md) · [产品需求](docs/GitStars-Android-PRD.md) · [技术设计](docs/GitStars-Android-Technical.md) · [服务端分支](https://github.com/xxh11432/GitStarts/tree/feature/android-app)

## 构建与验证

使用 Android Studio 打开根目录，安装 Android SDK 37 并设置 SDK 路径。Gradle Wrapper 9.6.0 使用 JDK 25 启动，Java 源码和字节码为 17。Windows 执行下列命令，macOS 或 Linux 将 `.\gradlew.bat` 换成 `./gradlew`。

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat connectedDebugAndroidTest
.\gradlew.bat installDebug
```

设备测试使用独立模拟器或测试设备。APK 位于 `app/build/outputs/apk/`。不要把本机路径、签名文件或凭据提交到版本库。

## 环境

| 构建类型 | 应用 ID | Gradle 属性或同名环境变量 |
| --- | --- | --- |
| debug | cn.gitstars.app.debug | GITSTARS_TEST_URL |
| staging | cn.gitstars.app.staging | GITSTARS_STAGING_URL |
| release | cn.gitstars.app | GITSTARS_RELEASE_URL |

基址只填网关根地址，应用使用同站的 `/api/` 和 `/ai/`。示例为本机隔离测试服务。

```powershell
.\gradlew.bat installDebug "-PGITSTARS_TEST_URL=http://10.0.2.2:8080/"
```

未设置基址时不会连接真实服务。可以在用户目录的 `.gradle/gradle.properties` 中注入非敏感地址。仅调试包允许 localhost、127.0.0.1 和 10.0.2.2 的 HTTP。其他主机与预发布、正式包均要求 HTTPS。staging 与 release 默认不签名，分发时由受控环境分别签名。所有 BuildConfig 字段均能从 APK 读取，严禁填入密钥。
