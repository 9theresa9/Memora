# 简章 iPhone 客户端

用 Xcode 打开 `Jianzhang.xcodeproj`，选择 Jianzhang 和已安装的 iOS 16+ iPhone 模拟器。默认使用「海风」和「山岚」两套合成数据，重启后重置。连接真实服务必须显式选择登录并输入可信 HTTPS 根地址。仓库不包含生产站点、账号、照片、签名或密钥。

## 维护边界

- 以根目录 [API.md](../API.md)、Java 接口和迁移为准。契约变更先在公共基线上核对，再同步到客户端分支。Wire、Mapping 负责协议编码与映射，Pages 是阅读和编辑用的本地状态。无需维护另一份 API 规范或服务端模型。
- JournalAPI 为每次登录建立临时 Cookie 会话，按服务端要求处理 CSRF 和账号头。Connected 负责数据同步和未知结果核对。NativeMedia 按需读取图片，使用系统相册、钥匙串及分享面板。个人 ZIP 生成记录不等于设备保存成功。
- 在仓库根目录运行 `bash ios/ci/xcode.sh <模拟器UDID> build-for-testing`，然后运行 `bash ios/ci/xcode.sh <模拟器UDID> test-without-building -only-testing:JianzhangUITests/BookTests`。GitHub Actions 仅在 ios 分支的相关推送运行，使用系统 Xcode 和临时模拟器，禁用签名。
- Verification 中为 v2 云预览历史测试，独立于 Xcode 的原生验收。云预览仅使用 Jianzhang 源码目录，不能验证 Apple 系统能力。请勿将测试服务指向生产环境。
