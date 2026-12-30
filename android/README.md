# 简章 · Android

用 Android Studio 打开本目录，或在本目录用 JDK 17/21、Android SDK 35 运行 `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest`。设备最低 API 26。普通 APK 不包含测试 CA、共享测试资源或服务器地址。只有本地开发调试签名，没有发布配置。

点海天书封进入模拟账户「海风」或「山岚」。模拟账户只使用进程内的合成数据，结束进程会重置。服务器模式需要主动输入 HTTPS 根地址，凭据和会话不写入应用存储。请用独立测试服务。个人导出通过系统文件选择器写入，生成历史与保存结果分开。照片保留原始字节，文字草稿不保存图片。结果不明的带图提交必须先核对，禁止只传文字重试。

## 工程边界

- 遵循根目录 [API.md](../API.md) 及 [共享样例](../contracts/)。不维护另一份接口文档。模型只用于本机界面、合成数据和网络映射。
- MainActivity 与 Journal 管理原生 Compose 导航、页内状态、账号隔离与写作。Reading、BookArt、PhotoReader 负责书册、相册与回望。Writing、Organize、PhotoImport 负责写作、照片选择和整理。JournalApi 使用 HTTPS 和每次登录独立的会话状态。
- 普通构建仅信任系统证书。Android CI 在一次性模拟器使用 adb reverse 和已有的 Java/H2 隔离服务。测试专用调试构建只对 localhost 信任临时 CA。测试从 app 的封面进入，另对服务层做三图原件、草稿、会话与 ZIP 检查。只提取离线合成界面的截图，不导出登录表单、Cookie 或测试 APK。
- 在干净的 CI 运行器从仓库根目录执行 Maven 打包后，由 `bash ios/ci/with-backend.sh bash android/ci/device.sh` 复用隔离夹具。只在一次性模拟器执行该脚本，勿指向个人设备或正式服务器。
